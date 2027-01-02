(ns uniform.reader.hosted-build-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as string]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as b]
            [uniform.bootstrap.collection-order :as order]
            [uniform.compiler.reader-application :as application]
            [uniform.reader :as reader]
            [uniform.reader.conditionals :as rc]
            [uniform.reader.grammar :as grammar]
            [uniform.source-input :as input])
  (:import [java.nio.file Files CopyOption StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(def root "examples/reader-conditionals/")
(def jvm-path (str root "version.uform"))
(defn- destination [name]
  (edn/read-string (slurp (str root name ".edn"))))
(defn- jvm [version]
  (assoc-in (destination "jvm") [:platforms :jvm] version))

(defn- plan [source descriptor]
  (rc/with-build jvm-path [descriptor] :reproducible
    #(let [expanded (b/macro-source-artifact jvm-path source)
           module (assoc (:module expanded) :forms (:expanded-forms expanded))]
       (b/stage0-compiled-core-plan jvm-path source module))))

(defn- diagnostic [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo failure (:id (ex-data failure)))))

(deftest invocation-local-cache-binds-active-destination
  (let [source (slurp jvm-path)
        events (atom [])
        results
        (binding [order/*cache-event* #(swap! events conj %)]
          (input/with-context
            (fn []
              (b/with-stage0-plan-cache
                #(mapv (fn [v] (plan source (jvm v)))
                       ["21" "21.0" "22" "23" "21"])))))
        [cold warm exact same-arm again] results]
    (is (= [:miss :hit :miss :miss :hit] (mapv :status @events)))
    (is (identical? cold warm))
    (is (identical? warm again))
    (is (= ["modern\n" "modern\n" "exact\n" "modern\n" "modern\n"]
           (mapv b/execute-stage0-compiled-plan results)))
    (is (= (jvm "22") (get-in exact [:reader-selection :descriptor])))
    (is (= 3 (count (set (map :request-id results)))))
    (is (not= (:plan-id cold) (:plan-id same-arm)))
    (is (= (:functions cold) (:functions same-arm)))
    (is (not (string/includes? (pr-str (:functions cold)) "legacy")))))

(deftest hosted-c-cross-selection-stops-at-source
  (let [path (str root "hosted-c.uform")
        source (slurp path)
        c (destination "c")
        cross (assoc c :platforms {:c nil :linux nil :arm64 nil})
        build (fn [descriptor]
                (rc/with-build path [descriptor] :reproducible
                  #(b/c-backend-source-artifact path source {:target :c})))
        manual-source (str (subs source 0 (.indexOf source "#?")) "\"hosted-c\"))\n")
        manual (rc/with-build path [c] :reproducible
                 #(b/c-backend-source-artifact path manual-source {:target :c}))
        other (build cross)
        primary (build c)
        host (:platforms (rc/local-destination :jvm))
        unavailable (if (contains? host :linux) :macos :linux)
        incompatible (assoc-in c [:platforms unavailable] nil)]
    (is (= c (get-in primary [:manifest :reader-selection :descriptor])))
    (is (= (:c-source manual) (:c-source primary)))
    (is (nil? (get-in manual [:manifest :reader-selection])))
    (is (= cross (get-in other [:provenance :reader-selection :descriptor])))
    (is (not= (:artifact-id primary) (:artifact-id other)))
    (is (string/includes? (:c-source primary) "hosted-c"))
    (is (not (string/includes? (:c-source primary) "linux-arm64")))
    (is (string/includes? (:c-source other) "linux-arm64"))
    (is (not (re-find #"unavailable|#\?|:default|:arm64" (:c-source other))))
    (is (= "B1-TARGET-UNSUPPORTED"
           (diagnostic #(b/parse-module path (b/read-forms path manual-source)))))
    ;; The linker constraint applies to explicit destinations even when an
    ;; equivalent hand-selected source has no reader receipt.
    (doseq [program [source manual-source]]
      (is (= "RC-UNSUPPORTED"
             (diagnostic (fn []
                           (rc/with-build path [incompatible] :reproducible
                             #(b/c-backend-source-artifact path program
                                                          {:target :c :compile? true})))))))))

;; Observe the actual hosted table port. The standalone owner is always fresh.
(defn- hosted-table [] (#'b/compatibility-reader-table))
(defn- entry [] (.get ^ThreadLocal @#'grammar/current))

(deftest grammar-lifetime-is-one-synchronous-invocation
  (let [[table escaped]
        (input/with-context
         (fn []
           (let [a (hosted-table)]
             (is (= a (b/stage1-reader-table)))
             (is (= #{:owner :canonical :path :bytes :table} (set (keys (entry)))))
             (is (identical? a (b/with-stage0-plan-cache hosted-table)))
             (is (identical? a (rc/with-build jvm-path [(jvm "22")] :reproducible hosted-table)))
             (is (identical? a (rc/with-fresh-receipts hosted-table)))
             (is (nil? @(future (entry))))
             (is (not (identical? a @(future (grammar/with-scope hosted-table)))))
             [a (bound-fn [] (hosted-table))])))]
    (is (nil? (entry)))
    (is (not (identical? table (escaped))))
    (is (not (identical? table (input/with-context hosted-table))))
    (is (not (identical? (hosted-table) (hosted-table))))
    (is (= "exit" (diagnostic #(input/with-context
                                (fn [] (hosted-table) (throw (ex-info "exit" {:id "exit"})))))))
    (is (nil? (entry)))))

(defn- owner-error [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e [(ex-message e) (ex-data e)])))

(deftest current-grammar-bytes-and-owner-are-mandatory
  (let [dir (.toFile (Files/createTempDirectory "uniform-grammar-" (make-array FileAttribute 0)))
        path b/stage1-reader-source-path
        source (slurp (b/stage1-reader-owned-source-file path))
        project (atom (io/file dir "first"))
        other (io/file dir "second")
        file (io/file @project path)
        replacement (io/file dir "replacement.uform")
        changed (string/replace-first source ":line-comment \";\"" ":line-comment \"!\"")]
    (try
      (doseq [target [file (io/file other path)]]
        (io/make-parents target)
        (spit target source))
      (with-redefs [b/stage1-reader-classpath-project-root (fn [] @project)]
        (input/with-context
         (fn []
           (let [a (hosted-table)
                 time (.lastModified file)
                 size (.length file)]
             (is (identical? a (hosted-table)))
             (spit replacement changed)
             (Files/move (.toPath replacement) (.toPath file)
                         (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
             (is (.setLastModified file time))
             (is (= [time size] [(.lastModified file) (.length file)]))
             (is (= "!" (:line-comment (hosted-table))))
             (is (= (b/stage1-reader-table) (hosted-table)))
             (spit file source)
             (is (not (identical? a (hosted-table)))))
           (let [before (hosted-table)]
             (spit file (str source "\n; outside the definition\n"))
             (is (= before (hosted-table)))
             (is (not (identical? before (hosted-table)))))
           ;; These two invalid UTF-8 bytes decode to the same replacement
           ;; character in a comment. The exact file snapshots still differ.
           (let [write-byte! (fn [b]
                               (spit file (str source "\n; "))
                               (with-open [out (io/output-stream file :append true)]
                                 (.write out (int b))
                                 (.write out 10)))]
             (write-byte! 254)
             (let [first-text (slurp file)
                   first-table (hosted-table)]
               (is (identical? first-table (hosted-table)))
               (write-byte! 255)
               (is (= first-text (slurp file)))
               (is (= first-table (hosted-table)))
               (is (not (identical? first-table (hosted-table))))))
           (doseq [bad [nil "(def stage1-reader-table" "(def unrelated {})"
                        (string/replace-first source ":uniform-reader-table-v1" ":uniform-reader-table-v2")
                        (string/replace-first source ":dispatch " ":absent ")
                        (string/replace-first source ":conditional-pairs " ":missing ")
                        (str source "\n(")]]
             (let [before (hosted-table)]
               (if bad (spit file bad) (Files/delete (.toPath file)))
               (let [error (owner-error b/stage1-reader-table)]
                 (is (some? error))
                 (is (= error (owner-error hosted-table) (owner-error hosted-table)))
                 (is (nil? (:table (entry)))))
               (spit file source)
               (is (= before (hosted-table)))
               (is (not (identical? before (hosted-table))))))
           (let [a (hosted-table)]
             (reset! project other)
             (let [b (hosted-table)]
               (is (= a b))
               (is (not (identical? a b)))
               (with-redefs [b/stage1-reader-source-path (str "./" path)]
                 (is (= b (hosted-table)))
                 (is (not (identical? b (hosted-table)))))))
           (doseq [suffix ["\n::local" "\n#(identity %)" "\n#inst \"2001-01-01\""]]
             (spit (io/file other path) (str source suffix "\n"))
             (is (= (b/stage1-reader-table) (hosted-table)))
             (is (not (identical? (hosted-table) (hosted-table)))))
           (let [calls (atom [])]
             (spit (io/file other path) (str source "\n#example/owner 7\n"))
             (binding [*data-readers* {'example/owner #(swap! calls conj %)}]
               (hosted-table)
               (hosted-table)
               (is (= [7 7] @calls)))))))
      (finally
        (doseq [f (reverse (file-seq dir))] (Files/deleteIfExists (.toPath f)))))))

(deftest interposed-or-authenticated-readers-cannot-borrow-a-table
  (input/with-context
   (fn []
     (doseq [v [#'b/stage1-reader-table #'b/stage1-reader-table-form
                #'b/stage1-reader-owned-source-file #'b/stage1-reader-validate-table!
                #'b/read-source-form-records-host-oracle #'b/line-start-indices
                #'slurp #'io/reader #'io/copy]]
       (testing (str v)
         (let [before (hosted-table)
               calls (atom 0)
               original @v]
           (with-redefs-fn {v (fn [& args] (swap! calls inc) (apply original args))}
             #(is (not (identical? (hosted-table) (hosted-table)))))
           (is (= 2 @calls))
           (is (not (identical? before (hosted-table)))))))
     (let [refusal (ex-info "injected policy" {:id "policy"})]
       (with-redefs [b/stage1-reader-validate-table! (fn [& _] (throw refusal))]
         (is (identical? refusal (try (hosted-table) (catch Exception e e)))))
       (is (nil? (:table (entry)))))
     (let [outer? (atom true)
           original b/stage1-reader-classpath-project-root]
       (with-redefs [b/stage1-reader-classpath-project-root
                     (fn []
                       (if (compare-and-set! outer? true false)
                         (do (hosted-table) (throw (ex-info "owner changed" {:id "owner"})))
                         (original)))]
         (is (= "owner" (diagnostic hosted-table)))
         (is (nil? (:table (entry))))))
     (doseq [bindings [{#'b/*authenticated-source-form-records* {}}
                       {#'b/*h6-seed-data-input* [jvm-path ""]}]]
       (let [before (hosted-table)]
         (with-bindings bindings
           (is (not (identical? before (hosted-table))))
           (is (nil? (:table (entry)))))
         (is (not (identical? before (hosted-table))))))
     (with-redefs [reader/compatibility-reader-products
                   (fn [_ _ _ _ ports] (:reader-table-var ports))]
       (is (identical? #'b/stage1-reader-table
                       (b/c2-reader-products-lossless-clojure-oracle jvm-path "(x)" {} {}))))
     (input/with-module-analysis-interposition
       #(is (not (identical? (hosted-table) (hosted-table)))))
     (let [calls (atom []) stream b/stage1-reader-token-stream]
       (hosted-table)
       (with-redefs [b/stage1-reader-token-stream
                     (fn [path text table options]
                       (swap! calls conj table)
                       (stream path text table options))]
         (dotimes [_ 2] (rc/read-lossless-views! jvm-path "(x)"))
         (is (= 2 (count @calls)))
         (is (not (apply identical? @calls))))))))

(deftest a-grammar-hit-never-lends-occurrences-or-authority
  (let [path (str root "codec.uform")
        text (slurp path)
        edited (string/replace text "example.codec.jvm17" "example.codec.other")
        read-at (fn [d s]
                  (rc/with-build path [d] :reproducible
                    #(do (is (nil? (rc/receipt-for path s))) (rc/read-views! path s))))]
    (input/with-context
     (fn []
       (let [a (read-at (jvm "22") text)
             grammar (hosted-table)
             node (read-at (first (destination "node")) text)
             again (read-at (jvm "022.0") text)
             inactive (read-at (jvm "22") edited)
             receipt (:reader-selection a)]
         (is (identical? grammar (hosted-table)))
         (is (= a again))
         (is (not (identical? a again)))
         (is (= (:unselected-products a) (:unselected-products node)))
         (is (not= (:parsed-values a) (:parsed-values node)))
         (is (= (:parsed-values a) (:parsed-values inactive)))
         (is (not= (:source-hash receipt) (get-in inactive [:reader-selection :source-hash])))
         (is (not= (get-in a [:form-tree 0 :span :file]) (get-in inactive [:form-tree 0 :span :file])))
         (is (nil? (application/recheck-owners! path receipt)))
         (doseq [key [:registry-id :selectors-id :projection-id]]
           (let [current (rc/identities)]
             (with-redefs [rc/identities (constantly (assoc current key "changed"))]
               (is (= "RC-DESCRIPTOR" (diagnostic #(application/recheck-owners! path receipt)))))))
         (is (= "RC-TARGET"
                (diagnostic #(application/check-selection! path receipt (:reader-selection node) :jvm))))
         (is (= "RC-UNKNOWN"
                (diagnostic #(read-at (jvm "22") (string/replace text "[:jvm/v17 _]" ":unknown")))))
         (is (= a (read-at (jvm "22") text))))))))
