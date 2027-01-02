(ns uniform.reader.conditionals.grammar-benchmark
  "Hosted reader measurements. Run the same driver against both compiler trees."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [uniform.bootstrap :as b]
            [uniform.bootstrap.collection-order :as order]
            [uniform.compiler.application :as application]
            [uniform.digest :as digest]
            [uniform.reader.conditionals :as reader]
            [uniform.reader.conditionals.measure :as measure]
            [uniform.source-input :as input]
            [uniform.tooling.reader-conditionals :as tooling])
  (:import [java.lang.management ManagementFactory]
           [java.lang.ref WeakReference]
           [java.nio.file Files CopyOption StandardCopyOption]
           [java.nio.file.attribute FileAttribute]
           [com.sun.management ThreadMXBean]))

(def ^:private ^ThreadMXBean counters (ManagementFactory/getThreadMXBean))

(defn- check! [ok fact]
  (when-not ok (throw (ex-info "Reader benchmark precondition failed" {:fact fact}))))

(defn- interval [f]
  (let [bytes (.getCurrentThreadAllocatedBytes counters)
        cpu (.getCurrentThreadCpuTime counters)
        wall (System/nanoTime)]
    (f (fn [] [(- (.getCurrentThreadCpuTime counters) cpu)
               (- (System/nanoTime) wall)
               (- (.getCurrentThreadAllocatedBytes counters) bytes)]))))

(defn- timed [f]
  (interval (fn [stop] [(f) (stop)])))

(defn- report! [key samples evidence]
  (prn {:case key :samples samples :evidence evidence})
  (flush))

(defn- fixture [filename] (str "examples/reader-conditionals/" filename))
(defn- contents [file] (slurp (fixture file) :encoding "UTF-8"))
(defn- fingerprint [data]
  (binding [*print-length* nil *print-level* nil *print-meta* true]
    (digest/sha256-hex (pr-str data))))

(defn- portable! []
  (let [file (.getCanonicalPath (java.io.File. (fixture "portable.uform")))
        matrix (edn/read-string (contents "portable-matrix.edn"))
        rotate (fn [xs] (conj (subvec xs 1) (first xs)))
        run (fn [key ds]
              (let [[product sample]
                    (timed #(application/with-destinations
                             file ds (fn [] (b/p15-s23-current-source-to-verified-mir file))))
                    {:keys [configurations public-api-signatures status] :as api}
                    (:portable-api product)]
                (check! (and (= :passed status)
                             (= (first ds) (get-in product [:reader-selection :descriptor]))
                             (= ds (mapv :descriptor configurations))
                             (= #{(get-in product [:source :content-hash])}
                                (set (map :source-hash configurations)))
                             (= 3 (count (set (map :application-id configurations))))
                             (= [['score 3]] (mapv (juxt :name :arity) public-api-signatures))
                             (every? product [:core-verification :mir-verification :artifact-id]))
                        key)
                (report! key [sample]
                         [(:artifact-id product)
                          (fingerprint (select-keys product [:core-verification :mir-verification
                                                             :reader-selection :portable-api]))])
                api))
        first-api (run :node-first matrix)
        second-api (run :jvm-first (rotate matrix))]
    (check! (= (update first-api :configurations rotate) second-api) :rotated-apis)))

(defn- ordered [n xs] (if (even? n) (vec (reverse xs)) xs))

(def ^:private jvm22 (edn/read-string (contents "jvm.edn")))
(defn- jvm [version] (assoc-in jvm22 [:platforms :jvm] version))

(defn- inputs [kind versions]
  (let [conditional (contents "version.uform")
        manual (contents "manual/version.uform")]
    (mapv (fn [v]
            (let [literal (if (= v "22") "exact" "modern")]
              [(if (= kind :r2) conditional (str/replace manual "exact" literal))
               (jvm v) (str literal "\n")]))
          versions)))

(defn- with-plans [f]
  (input/with-context #(b/with-stage0-plan-cache f)))

(defn- check-plan! [kind [source d out] plan]
  (check! (and (= out (b/execute-stage0-compiled-plan plan))
               (= (when (= kind :r2) d) (get-in plan [:reader-selection :descriptor]))
               (or (= kind :manual)
                   (= (str "sha256:" (digest/sha256-hex source))
                      (get-in plan [:reader-selection :source-hash]))))
          :plan))

(defn- build [[text d]] (#'measure/build text d))

(defn- warm! [scenario kind versions]
  (let [cases (inputs kind versions)
        events (atom [])]
    (binding [order/*cache-event* #(swap! events conj (:status %))]
      (with-plans
        (fn []
          (let [plans (mapv build cases)
                same? (apply = (if (= :manual kind) (map first cases) cases))]
            (check! (= [:miss (if same? :hit :miss)] @events) :prime)
            (check! (= same? (apply identical? plans)) :identity)
            (doseq [[args plan] (map vector cases plans)]
              (check-plan! kind args plan)
              (check! (identical? plan (build args)) :revisit))
            (reset! events [])
            (let [samples (mapv (fn [i]
                                  (let [k (mod i 2)
                                        [p sample] (timed #(build (cases k)))]
                                    (check! (identical? p (plans k)) :warm-hit)
                                    sample))
                                (range 12))]
              (check! (= (repeat 12 :hit) @events) :all-hits)
              (report! [:warm scenario kind] samples (fingerprint plans))
              (mapv :functions plans))))))))

(defn- cold! [kind]
  (let [args (first (inputs kind ["22"]))
        events (atom [])
        [p sample] (binding [order/*cache-event* #(swap! events conj (:status %))]
                     (timed #(with-plans (fn [] (build args)))))]
    (check! (= [:miss] @events) :cold-miss)
    (check-plan! kind args p)
    [p sample]))

(defn- cold-plans! [kinds]
  (let [runs (mapv (fn [i]
                     (let [ps (into {} (for [k (ordered i kinds)] [k (cold! k)]))]
                       (check! (apply = (map (comp :functions first) (vals ps))) :cold-functions)
                       ps))
                   (range 12))]
    (doseq [k kinds]
      (let [results (map k runs)]
        (check! (apply = (map first results)) :cold-determinism)
        (report! [:cold k] (mapv second results) (fingerprint (ffirst results)))))))

(defn- prime! [n]
  ;; Cold means fresh invocation caches after warming the JVM and the
  ;; Uniform selector owners. No plan or source cache spans two blocks.
  (let [args (first (inputs :r2 ["22"]))
        [plan sample] (timed #(with-plans (fn [] (build args))))]
    (check-plan! :r2 args plan)
    (report! :first-build [sample] (fingerprint plan)))
  (dotimes [_ 2]
    (doseq [kind (ordered n [:manual :r2])]
      (with-plans #(mapv build (inputs kind ["22" "23"]))))))

(defn- warm-plans! [n scenario]
  (let [versions (case scenario
                   :different ["22" "23"]
                   :equal ["21" "23"]
                   :fixed ["22" "22"])
        order (if (= :equal scenario) (inc n) n)
        run #(warm! scenario % (ordered n versions))]
    (check! (apply = (mapv run (ordered order [:manual :r2]))) :same-functions)))

(defn- manual-codec [provider jvm?]
  (str "(ns reader.example.codec (:profile :hosted) (:targets #{:jvm :js-ts})"
       " (:requires [" provider " :as impl])"
       (when jvm? " (:imports [example.jdk :as system :profile :hosted :boundary :interop])")
       " (:effects #{}) (:capabilities #{}) (:exports [encode]) (:safety :safe))\n"
       "(defn encode [^I64 value] (impl/encode value))"))

(defn- provider-read [path text d expected]
  (interval
   (fn [stop]
     (reader/with-build path [d] :reproducible
       (fn []
         (let [records (b/read-source-form-records path text)
               sample (stop)
               receipt (reader/receipt-for path text)]
           (when expected
             (let [view (b/module-source-artifact-from-records path text records)]
               (check! (= expected (mapv :module (get-in view [:module-dependency-graph :dependencies])))
                       :dependencies)))
           [[records receipt] sample]))))))

(defn- provider! [n]
  (let [path (fixture "codec.uform")
        source (contents "codec.uform")
        js [(first (edn/read-string (contents "node.edn"))) 'example.codec.portable]
        cases (ordered n (into [] (mapcat (fn [[v p]] [[(jvm v) p] js]))
                               [["11" 'example.codec.jvm] ["17" 'example.codec.jvm17]
                                ["20" 'example.codec.jvm17] ["21" 'example.codec.jvm21]
                                ["22" 'example.codec.jvm22] ["23" 'example.codec.jvm21]]))
        kinds [:manual :r2]
        pair (fn [i [d provider]]
               (let [jvm? (= :jvm (:target d))
                     manual (manual-codec provider jvm?)
                     read-at (fn [kind]
                               (if (= :manual kind)
                                 (provider-read path manual d nil)
                                 (provider-read path source d (cond-> [provider] jvm? (conj 'example.jdk)))))
                     result (into {} (for [kind (ordered (+ n i) kinds)] [kind (read-at kind)]))
                     [[records receipt]] (:r2 result)
                     [[hand plain]] (:manual result)]
                 (check! (and (nil? plain) (= d (:descriptor receipt))
                              (= (mapv :form records) (mapv :form hand))) :selection)
                 result))]
    (input/with-context
     (fn []
       (dorun (map-indexed pair cases))
       (let [runs (vec (map-indexed pair (concat cases cases)))]
         (doseq [k kinds]
           (let [values (mapv (comp first k) runs)]
             (check! (= (subvec values 0 12) (subvec values 12)) :repeated-read)
             (report! [:provider k] (mapv (comp second k) runs)
                      (fingerprint (subvec values 0 12))))))))))

(defn- tools! [n]
  (let [p (fixture "codec.uform")
        rejected (fixture "refusal-unknown.uform")
        large "language/compiler/src/uniform/compiler/reader_projection.uform"
        inspect #(reader/with-build % [jvm22] :reproducible
                   (fn [] (tooling/inspect-file! %)))]
    (doseq [[k f] (ordered n [[:format #(tooling/format-file p)]
                              [:module #(tooling/format-file large)]
                              [:accepted #(inspect p)]
                              [:rejected #(inspect rejected)]])]
      (let [expected (f)]
        (check! (case k
                  (:format :module) (and (string? expected) (not (str/blank? expected)))
                  :accepted (and (= :accepted (:status expected)) (seq (:inactive-form-ids expected)))
                  :rejected (and (= :rejected (:status expected))
                                 (= "RC-UNKNOWN" (get-in expected [:diagnostics 0 :id]))
                                 (seq (:all-form-tree expected)) (nil? (:reader-selection expected))))
                k)
        (f)
        (report! [:tools k] (mapv (fn [_]
                                    (let [[value sample] (timed f)]
                                      (check! (= expected value) k)
                                      sample)) (range 12))
                 (fingerprint expected))))))

;; The original compiler supplied the standalone table function directly.
(def ^:private hosted-port (ns-resolve 'uniform.bootstrap 'compatibility-reader-table))
(def ^:private table (if hosted-port @hosted-port b/stage1-reader-table))

(defn- count-tables! []
  ;; Record accesses in a separate process. Instrumenting extraction itself
  ;; would interpose on the owner and disable the optimization.
  (let [counts (atom {:lookups 0 :hits 0})
        slot (when hosted-port @(ns-resolve 'uniform.reader.grammar 'current))
        counted (fn []
                  (let [prior (when slot (:table (.get ^ThreadLocal slot)))
                        t (table)]
                    (swap! counts update :lookups inc)
                    (when (identical? prior t) (swap! counts update :hits inc))
                    t))
        emit (fn [k _ evidence]
               (prn (assoc @counts :case k :evidence evidence))
               (flush)
               (reset! counts {:lookups 0 :hits 0}))]
    (with-redefs-fn {(or hosted-port #'b/stage1-reader-table) counted
                     #'report! emit} portable!)))

(defn- load-result []
  (try (table)
       (catch clojure.lang.ExceptionInfo e
         {:error (ex-data e) :message (ex-message e)})))

(defn- loader! []
  (let [dir (.toFile (Files/createTempDirectory "uniform-owner-" (make-array FileAttribute 0)))
        path b/stage1-reader-source-path
        source (slurp (b/stage1-reader-owned-source-file path))
        changed (str/replace-first source ":line-comment \";\"" ":line-comment \"!\"")
        invalid (str/replace-first source ":uniform-reader-table-v1" ":uniform-reader-table-v0")
        root (io/file dir "a")
        other (io/file dir "b")
        selected (atom root)
        file (io/file root path)
        replacement (io/file dir "replacement")
        replace! (fn []
                   (let [time (.lastModified file)]
                     (spit replacement changed)
                     (Files/move (.toPath replacement) (.toPath file)
                                 (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
                     (check! (and (.setLastModified file time) (= time (.lastModified file))) :mtime)))
        cases [[:first nil] [:hit nil] [:replaced replace!] [:changed #(spit file source)]
               [:outside #(spit file (str source "\n; edit\n"))]
               [:unreadable #(spit file "(def stage1-reader-table ")]
               [:invalid #(spit file invalid)] [:still-invalid nil]
               [:missing #(Files/delete (.toPath file))] [:still-missing nil]
               [:restored #(spit file source)] [:redirected #(reset! selected other)]]]
    (try
      (doseq [f [file (io/file other path)]]
        (io/make-parents f)
        (spit f source))
      (with-redefs [b/stage1-reader-classpath-project-root (fn [] @selected)]
        (let [trial
              (fn []
                (reset! selected root)
                (input/with-context
                 (fn []
                   (into {}
                         (for [[k edit] cases]
                           (do
                             (when edit (edit))
                             (let [[result sample] (timed load-result)]
                               (check! (case k
                                         :replaced (= "!" (:line-comment result))
                                         :unreadable (some? (:error result))
                                         (:invalid :still-invalid :missing :still-missing)
                                         (= "STAGE1READER006" (get-in result [:error :id]))
                                         (= ";" (:line-comment result))) k)
                               [k [(fingerprint result) sample]])))))))
              expected (trial)
              runs (vec (repeatedly 12 trial))]
          (doseq [[k _] cases]
            (let [hash (first (expected k))]
              (check! (every? #(= hash (first (k %))) runs) :loader-evidence)
              (report! [:loader k] (mapv (comp second k) runs) hash)))))
      (finally
        (doseq [f (reverse (file-seq dir))] (Files/deleteIfExists (.toPath f)))))))

(defn- used-heap []
  ;; A second collection also removes the weakly reachable objects
  ;; discovered during the first. Run this probe apart from CPU timings.
  (System/gc)
  (System/gc)
  (.getUsed (.getHeapMemoryUsage (ManagementFactory/getMemoryMXBean))))

(defn- references []
  (let [t (table)
        entry (when hosted-port
                (.get ^ThreadLocal @(ns-resolve 'uniform.reader.grammar 'current)))
        bytes (:bytes entry)]
    (when hosted-port (check! (and (identical? t (:table entry)) bytes) :retained-entry))
    [(cond-> [(WeakReference. t)] bytes (conj (WeakReference. bytes)))
     (if bytes (alength ^bytes bytes) 0)]))

(defn- alive [refs] (count (keep #(.get ^WeakReference %) refs)))

(defn- retention-sample []
  (let [before (used-heap)
        [refs size live during]
        (input/with-context
         (fn []
           (let [[refs size] (references)]
             [refs size (- (used-heap) before) (alive refs)])))
        after (- (used-heap) before)
        remaining (alive refs)]
    (check! (and (= (if hosted-port 2 0) during) (zero? remaining)) :released)
    [live after size during remaining]))

(defn- retention! []
  (dotimes [_ 4] (retention-sample))
  (report! :retention (vec (repeatedly 12 retention-sample)) :collected))

(defn- measure! [task trial]
  (check! (and (.isThreadAllocatedMemoryEnabled counters)
               (.isCurrentThreadCpuTimeSupported counters)
               (.isThreadCpuTimeEnabled counters)) :counters)
  (case task
    :prime (prime! trial)
    (:different :equal :fixed) (warm-plans! trial task)
    :cold (cold-plans! (ordered trial [:manual :r2]))
    :provider (provider! trial)
    :tools (tools! trial)
    :loader (loader!)
    :retention (retention!)
    :counts (count-tables!)
    :portable (portable!)))

(defn run-block
  "Classloader boundary for grammar-pairs. Only EDN strings cross it."
  [request]
  (let [[side task trial] (edn/read-string request)]
    (check! (= (= side :candidate) (some? hosted-port)) :compiler-classpath)
    (with-out-str (measure! task trial))))

(defn -main [& [task trial]]
  (let [n (parse-long (or trial "1"))]
    (if (= "plans" task)
      (doseq [k [:prime :different :equal :fixed :cold]] (measure! k n))
      (measure! (keyword task) n))))
