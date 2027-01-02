(ns uniform.reader.conditionals.grammar-comparison
  "Run in a private, single-threaded measurement JVM. The baseline is
   a trusted clean checkout of the unmodified compiler. See
   docs/reader-grammar-reuse.md for commands and measurement boundaries."
  (:require [clojure.java.io :as io]
            [uniform.reader.conditionals :as rc]
            [uniform.reader.conditionals.grammar-benchmark :as bench]
            [uniform.reader.conditionals.grammar-pairs :as pairs]
            [uniform.source-input :as input]
            [uniform.tooling.reader-conditionals :as tooling])
  (:import [java.lang.management ManagementFactory MemoryMXBean]))

;; Independent-process comparison. Each JVM runs its own unmodified
;; compiler with no class loader manipulation or temporary definitions.
(defn- whole! [side n]
  (let [candidate? (some? (ns-resolve 'uniform.bootstrap 'compatibility-reader-table))
        run #(#'bench/measure! % n)]
    (assert (= side (if candidate? "candidate" "base")))
    (run :prime)
    (dotimes [i 6]
      (let [tasks [:different :equal]]
        (doseq [task (if (even? (+ n i)) (reverse tasks) tasks)]
          (run task)))
      (when (#{1 4} i) (run :cold)))
    (dotimes [_ 2] (run :provider))))

;; The direct comparison uses one copy of the unchanged runtime. Swap
;; the definitions outside measured intervals. Restore every original
;; binding and its metadata after loading the baseline files.
(defn- slot []
  (.get ^ThreadLocal @(ns-resolve 'uniform.reader.grammar 'current)))

(def ^:private sources
  '[[uniform.bootstrap "bootstrap_impl/components/bootstrap-p15/00363-stage1-reader-table-form.clj"
     [stage1-reader-table-form]]
    [uniform.bootstrap "bootstrap_impl/components/compiler/00819-c2-reader-products-clojure-oracle.clj"
     [c2-reader-products-lossless-clojure-oracle]]
    [uniform.source-input "source_input.clj" [with-context]]
    [uniform.bootstrap.collection-order "bootstrap/collection_order.clj" [with-stage0-plan-cache]]
    [uniform.reader.conditionals "reader/conditionals.clj"
     [with-request with-build with-destination with-receipts with-fresh-receipts]]
    [uniform.tooling.reader-conditionals "tooling/reader_conditionals.clj"
     [format-file inspect-file!]]])

(defn- roots [vars]
  (into {} (for [^clojure.lang.Var v vars] [v (.getRawRoot v)])))

(defn- load-before [base [space file names]]
  (binding [*ns* (the-ns space)]
    (let [interns (ns-interns space)
          vs (mapv interns names)
          before (roots (vals interns))
          props (into {} (map (juxt identity meta) (keys before)))
          path (.getCanonicalPath (io/file base "bootstrap/clojure/src/uniform" file))]
      (try
        (with-redefs-fn before
          #(do (load-file path)
               (let [loaded (roots vs)]
                 (assert (every? (fn [[k v]] (not (identical? v (before k)))) loaded))
                 loaded)))
        (finally
          (doseq [[v m] props :when (not (identical? m (meta v)))] (reset-meta! v m))
          (assert (= before (roots (vals (ns-interns space))))))))))

(defn- check-port! [vars expected]
  (assert (nil? (slot)))
  (with-redefs-fn vars
    (fn []
      (input/with-context
        (fn []
          (let [read-sample #(rc/read-lossless-views! "src/fixture.uform" "(def x 5)")
                first-read (read-sample)
                table (:table (slot))
                second-read (read-sample)]
            (assert (= first-read second-read))
            (assert (= expected (some? table)))
            (when table (assert (identical? table (:table (slot))))))))))
  (assert (nil? (slot))))

(defn- direct! [group baseline candidate n]
  (let [order (if (odd? n) [:base :candidate] [:candidate :base])
        tasks (case group
                "plans" [:different :equal :fixed :cold]
                "provider" [:provider]
                "control" [:equal]
                "tools" [:tools])
        tasks (if (odd? n) tasks (reverse tasks))
        second-arm (if (= group "control") baseline candidate)
        arms (into {} (for [[k vars] [[:base baseline] [:candidate second-arm]]]
                        [k (fn [[_ task trial]]
                             (with-redefs-fn vars #(with-out-str (#'bench/measure! task trial))))]))]
    (when (#{"plans" "control"} group) (#'pairs/pair! arms :prime n 0 order))
    (doseq [block (range (case group "plans" 12 "tools" 1 4))
            [i task] (map-indexed vector tasks)
            :when (or (< block 4) (#{:different :equal} task))]
      (let [forward? (= (odd? i) (contains? #{1 2} (mod block 4)))
            reverse-group? (<= 4 block 7)]
        (#'pairs/pair! arms task n block
                       (if (not= forward? reverse-group?) order (reverse order)))))))

(defn- alternating! [baseline candidate]
  (let [codec "examples/reader-conditionals/codec.uform"
        operations [[:module #(tooling/format-file "language/compiler/src/uniform/compiler/reader_projection.uform")]
                    [:inspect #(rc/with-build codec [@#'bench/jvm22] :reproducible
                                 (fn [] (tooling/inspect-file! codec)))]]
        pair! (fn [i op]
                (let [order (if (#{0 3} (mod i 4)) [:base :candidate] [:candidate :base])
                      results (into {} (for [k order]
                                         [k (with-redefs-fn (if (= k :candidate) candidate baseline)
                                              (fn [] (#'bench/timed op)))]))]
                  (assert (= (first (:base results)) (first (:candidate results))))
                  (assert (= (#'bench/fingerprint (first (:base results)))
                             (#'bench/fingerprint (first (:candidate results)))))
                  (assert (nil? (slot)))
                  (update-vals results second)))]
    (doseq [[k op] operations]
      (dotimes [i 8] (pair! i op))
      (doseq [block (range 6)]
        (let [runs (mapv #(pair! % op) (range 12))]
          (prn {:case [:alternate k] :evidence :matched :trial 1 :block block
                :base (mapv :base runs) :candidate (mapv :candidate runs)})
          (flush))))))

;; A weak reachability check and repeated heap readings complement the
;; ordinary timing counters. Exercise both short and long call sequences.
(defn- reading []
  (System/gc)
  (System/gc)
  (let [rt (Runtime/getRuntime)
        ^MemoryMXBean mem (ManagementFactory/getMemoryMXBean)]
    [(- (.totalMemory rt) (.freeMemory rt)) (.getUsed (.getHeapMemoryUsage mem))]))

(defn- readings [] (vec (repeatedly 4 reading)))

(defn- minimum [rs] (apply mapv min rs))

(defn- alive [xs] (#'bench/alive xs))

(defn- check-scope [candidate? calls]
  (let [before (readings)
        [refs size live kept]
        (input/with-context
          (fn []
            (dotimes [_ (dec calls)] (#'bench/table))
            (let [[refs size] (#'bench/references)
                  live (readings)]
              [refs size live (alive refs)])))
        after (readings)
        remaining (alive refs)
        delta #(mapv - (minimum %) (minimum before))]
    (assert (= (if candidate? 2 0) kept))
    (assert (zero? remaining))
    {:calls calls :retained kept :remaining remaining :size size
     :live-delta (delta live) :after-delta (delta after)
     :before before :live live :after after}))

(defn- batch [n]
  (let [start (minimum (readings))
        refs (vec (repeatedly n #(input/with-context @#'bench/references)))
        _ (readings)
        left (reduce + (map (comp alive first) refs))]
    (assert (zero? left))
    [start left]))

(defn- independent [n]
  (let [[start left] (batch n)]
    {:invocations n :remaining left :delta (mapv - (minimum (readings)) start)}))

(defn- memory! []
  (let [candidate? (some? (ns-resolve 'uniform.bootstrap 'compatibility-reader-table))]
    (dotimes [_ 4] (check-scope candidate? 2))
    (independent 4)
    (doseq [i (range 4) n (if (odd? i) [16 1] [1 16])]
      (prn (check-scope candidate? n)) (flush))
    (doseq [n [1 16 128 128 16 1]]
      (prn (independent n)) (flush))))

(defn -main [group & [subject trial]]
  (case group
    "whole" (whole! subject (parse-long trial))
    "memory" (memory!)
    ("plans" "provider" "control" "tools" "alternate")
    (let [baseline (into {} (mapcat (partial load-before subject) sources))
          candidate (roots (keys baseline))]
      (assert (= 11 (count baseline)))
      (check-port! baseline false)
      (check-port! candidate true)
      (if (= group "alternate")
        (alternating! baseline candidate)
        (direct! group baseline candidate (parse-long trial))))))
