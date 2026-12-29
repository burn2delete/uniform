(ns uniform.reader.conditionals.measure
  "Development measurement for the existing invocation-local hosted plan cache.
   Run with clojure -J-Xmx2g -M -m uniform.reader.conditionals.measure.
   Add --c2 to measure the on-disk SH03 pass cache separately."
  (:require [clojure.edn :as edn]
            [uniform.bootstrap :as compiler]
            [uniform.bootstrap.collection-order :as order]
            [uniform.pass-cache.canonical-encode :as codec]
            [uniform.reader.conditionals :as reader]
            [uniform.source-input :as input])
  (:import [java.lang.management ManagementFactory]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private path "examples/reader-conditionals/version.uform")
(def ^:private manual
  (str "(ns reader.example.version\n"
       "  (:profile :hosted)\n  (:target :jvm)\n  (:exports [main])\n"
       "  (:effects #{:io/write})\n  (:capabilities #{:io/stdout})\n  (:safety :safe))\n\n"
       "(defn main []\n  (let [version \"exact\"]\n    (println version)))\n"))

(defn- build [source descriptor]
  (let [compile! (fn []
                   (let [expanded (compiler/macro-source-artifact path source)
                         module (assoc (:module expanded) :forms (:expanded-forms expanded))]
                     (compiler/stage0-compiled-core-plan path source module)))]
    (if descriptor
      (reader/with-build path [descriptor] :reproducible compile!)
      (compile!))))

(defn- ensure! [condition fact]
  (when-not condition
    (throw (ex-info "Qualification precondition failed." {:fact fact}))))

(defn- timed [f]
  (let [bean (ManagementFactory/getThreadMXBean)
        _ (ensure! (and (.isCurrentThreadCpuTimeSupported bean)
                        (.isThreadCpuTimeEnabled bean)) :thread-cpu-time)
        cpu (.getCurrentThreadCpuTime bean)
        wall (System/nanoTime)
        plan (f)]
    {:wall-ns (- (System/nanoTime) wall)
     :thread-cpu-ns (- (.getCurrentThreadCpuTime bean) cpu)
     :plan plan}))

(defn- cache-sizes [plan]
  ;; Read only the completed entry in this invocation. Compare reproducible
  ;; canonical plan bytes and actual preimage length, never a JVM heap estimate.
  (let [cache (deref #'order/*plan-cache*)
        stored (get @cache (:request-id plan))
        length #(alength ^bytes (#'order/canonical codec/canonical-bytes %))]
    (ensure! (and (= 1 (count @cache)) (identical? plan (:plan stored))) :one-cache-entry)
    {:cache-preimage-bytes (alength ^bytes (:preimage stored))
     :canonical-plan-bytes (length plan)
     :instruction-table-bytes (length (:functions plan))
     :selection-bytes (if-let [receipt (:reader-selection plan)] (length receipt) 0)}))

(defn- median [xs]
  (nth (vec (sort xs)) (quot (count xs) 2)))

(defn- metrics [samples]
  (into {} (map (fn [k] [k (median (map k samples))]) [:wall-ns :thread-cpu-ns])))

(defn- sample [source descriptor]
  (let [events (atom [])
        run #(timed (fn [] (build source descriptor)))]
    (binding [order/*cache-event* #(swap! events conj (:status %))]
      (input/with-context
        (fn []
          (compiler/with-stage0-plan-cache
            (fn []
              (let [cold (run)
                    warm (run)
                    plan (:plan cold)]
                (ensure! (= [:miss :hit] @events) :miss-then-hit)
                (ensure! (identical? plan (:plan warm)) :same-plan)
                (ensure! (= "exact\n" (compiler/execute-stage0-compiled-plan plan)) :stdout)
                {:cold (dissoc cold :plan)
                 :warm (dissoc warm :plan)
                 :functions (:functions plan)
                 :sizes (assoc (cache-sizes plan)
                               :source-bytes (alength (.getBytes ^String source
                                                                 StandardCharsets/UTF_8)))}))))))))

(defn- report [samples]
  (ensure! (apply = (map :sizes samples)) :stable-sizes)
  {:samples (count samples)
   :bytes (:sizes (first samples))
   :cold-plan-cache (metrics (map :cold samples))
   :warm-plan-cache (metrics (map :warm samples))})

(defn- plan-report []
  (let [source (slurp path :encoding "UTF-8")
        descriptor (edn/read-string (slurp "examples/reader-conditionals/jvm.edn"))
        reference #(sample manual descriptor)
        conditional #(sample source descriptor)
        ;; Load the Stage2 owners before measuring per-build deltas. Every
        ;; pair below starts in a new source context and empty plan cache.
        _ (dotimes [_ 2] (reference) (conditional))
        pairs (mapv (fn [i]
                      (if (even? i)
                        [(reference) (conditional)]
                        (let [r2 (conditional)] [(reference) r2])))
                    (range 11))]
    (ensure! (apply = (map :functions (mapcat identity pairs))) :same-instructions)
    {:descriptor descriptor :statistics :medians
     :manual (report (map first pairs))
     :conditional (report (map second pairs))
     :same-instructions true :stdout "exact\n"}))

(defn- disk-usage [cache]
  (let [files (filter #(.isFile ^java.io.File %) (file-seq cache))]
    {:regular-files (count files)
     :regular-file-bytes (reduce + (map #(.length ^java.io.File %) files))}))

(defn- c2-sample [source-path cache descriptor]
  (let [result (timed #(reader/with-build source-path [descriptor] :reproducible
                         (fn []
                           (compiler/compiler-c2-reader-file-artifact-current-cached
                            source-path (.getCanonicalPath ^java.io.File cache)))))
        {:keys [cache-evidence c2-reader-artifact raw-c2-reader-artifact]} (:plan result)]
    {:measurement (merge (dissoc result :plan) (disk-usage cache)
                         (select-keys cache-evidence [:status]))
     :key (:semantic-key-id cache-evidence)
     :raw-id (:artifact-id raw-c2-reader-artifact)
     :active-id (:artifact-id c2-reader-artifact)
     :forms (:parsed-semantic-values c2-reader-artifact)}))

(defn- c2-report []
  (let [root (.toFile (Files/createTempDirectory "uniform-r2-" (make-array FileAttribute 0)))
        file (java.io.File. root "version.uform")
        subject (.getCanonicalPath file)
        descriptor (edn/read-string (slurp "examples/reader-conditionals/jvm.edn"))
        source (slurp path :encoding "UTF-8")
        build (fn [text bucket]
                (spit file text :encoding "UTF-8")
                (let [cache (java.io.File. root ^String bucket)
                      _ (ensure! (.mkdir cache) :new-cache-root)
                      cold (c2-sample subject cache descriptor)
                      warm (c2-sample subject cache descriptor)]
                  (ensure! (= [:stored :hit] (mapv #(get-in % [:measurement :status]) [cold warm]))
                           :raw-cache-reuse)
                  (ensure! (= (dissoc cold :measurement) (dissoc warm :measurement)) :fresh-replay)
                  [cold warm cache]))]
    (try
      ;; Warm the current Uniform reader before either disk cache exists.
      (spit file source :encoding "UTF-8")
      (reader/with-build subject [descriptor] :reproducible
        #(compiler/compiler-c2-reader-file-artifact-current subject))
      (let [[baseline hit] (build manual "one")
            [selected replay cache] (build source "two")
            other (c2-sample subject cache (assoc-in descriptor [:platforms :jvm] "21"))]
        (ensure! (and (:key selected) (:raw-id selected) (:active-id selected)
                      (= :hit (get-in other [:measurement :status]))
                      (= (:key other) (:key selected))
                      (= (:raw-id other) (:raw-id selected))
                      (not= (:key baseline) (:key selected))
                      (not= (:active-id other) (:active-id selected))) :target-isolation)
        (ensure! (and (seq (:forms baseline))
                      (= (:forms baseline) (:forms selected))
                      (not= (:forms selected) (:forms other))) :selected-forms)
        {:descriptor descriptor :statistics :single-paired-sample
         :manual (mapv :measurement [baseline hit])
         :conditional (mapv :measurement [selected replay])
         :same-raw-cache-on-jvm-21 (:measurement other)
         :same-selected-forms true :distinct-active-identities true})
      (finally
        (doseq [entry (reverse (file-seq root))]
          (Files/deleteIfExists (.toPath ^java.io.File entry)))))))

(defn -main [& args]
  (let [report (case (vec args)
                 [] (plan-report)
                 ["--c2"] (c2-report)
                 (throw (ex-info "Expected no arguments or --c2." {})))]
    (prn (assoc report :host {:jdk (System/getProperty "java.runtime.version")
                              :os (System/getProperty "os.name")
                              :arch (System/getProperty "os.arch")}))))
