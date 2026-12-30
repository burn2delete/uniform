(require '[uniform.cli.destination :as destination]
         '[clojure.java.io :as io]
         '[uniform.digest :as digest]
         '[uniform.bootstrap :as bootstrap]
         '[uniform.reader.conditionals :as reader-conditionals]
         '[uniform.reader.selectors :as reader-selectors]
         '[uniform.reader.conditionals.proof-bridge :as proof-bridge])

(defn- delete-tree! [^java.io.File file]
  (when (.exists file)
    (when (.isDirectory file)
      (doseq [child (.listFiles file)] (delete-tree! child)))
    (.delete file)))

(defn- run-process! [command lean-path working-directory]
  (let [builder (ProcessBuilder. ^java.util.List command)]
    (.redirectErrorStream builder true)
    (.directory builder (io/file working-directory))
    (when lean-path (.put (.environment builder) "LEAN_PATH" lean-path))
    (let [process (.start builder)
          output (slurp (.getInputStream process) :encoding "UTF-8")
          exit-code (.waitFor process)]
      (when-not (zero? exit-code)
        (throw (ex-info "Lean reader correspondence check failed"
                        {:command command :exit-code exit-code :output output})))
      output)))

(defn- build-lean-checker! [formal-root lean-bin]
  (let [formal-root (.getCanonicalPath (io/file formal-root))
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "uniform-reader-lean-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        module-dir (io/file root "Uniform/ReaderConditionals")
        receipt-path (io/file "proofs/reader-conditionals/Receipt.lean")
        modules ["Model" "Isolation" "Authority" "Admission" "SelectedEquality"
                 "ProjectionCorrespondence" "RawProjectionCorrespondence" "AdmissionLaws"]
        proof-root (io/file formal-root "reader-conditionals/proofs")
        module-root (io/file proof-root "Uniform/ReaderConditionals")
        lean-path (.getCanonicalPath root)]
    (try
      (.mkdirs module-dir)
      (doseq [module modules]
        (run-process! [lean-bin "-o"
                       (.getCanonicalPath (io/file module-dir (str module ".olean")))
                       (.getCanonicalPath (io/file module-root (str module ".lean")))]
                      lean-path (.getCanonicalPath proof-root)))
      (run-process! [lean-bin "-DwarningAsError=true" "-o"
                     (.getCanonicalPath (io/file root "Receipt.olean"))
                     (.getCanonicalPath receipt-path)] lean-path "proofs/reader-conditionals")
      (print (run-process! [lean-bin "-DwarningAsError=true" "Audit.lean"]
                           lean-path "proofs/reader-conditionals"))
      root
      (catch Throwable error
        (delete-tree! root)
        (throw error)))))

(defn- assert-lock-mutation-rejected! [selection-request]
  ;; Keep the observed selected product fixed and change only the supplied
  ;; request lock. The bridge must reject this descriptor substitution before
  ;; treating the unchanged selection as evidence for a different request.
  (let [descriptor (:descriptor selection-request)
        current-lock (if (contains? descriptor :locked?)
                       (:locked? descriptor)
                       (:locked descriptor))
        altered (assoc descriptor :locked? (not (boolean current-lock)))
        rejected? (try
                    (proof-bridge/selection-input
                     (assoc selection-request :descriptor altered))
                    false
                    (catch clojure.lang.ExceptionInfo error
                      (= :descriptor-mismatch (:reason (ex-data error)))))]
    (when-not rejected?
      (throw (ex-info "selection bridge accepted a request with an altered lock bit"
                      {:descriptor descriptor :altered-descriptor altered}))))
  true)

(defn- assert-annotation-mutation-rejected! [request]
  (when-let [idx (first (keep-indexed (fn [idx node]
                                        (when (= :metadata-wrapper (:kind node)) idx))
                                      (get-in request [:selected :form-tree])))]
    (let [altered (update-in request [:selected :form-tree idx :value]
                             vary-meta assoc ::forged true)
          reason (try (proof-bridge/selection-input altered) nil
                      (catch clojure.lang.ExceptionInfo error (:reason (ex-data error))))]
      (when-not (= :selected-annotation-mismatch reason)
        (throw (ex-info "The selection bridge did not identify a changed annotation"
                        {:position idx :reason reason}))))))

(defn- reader-diagnostic? [diagnostic]
  (let [id (:id diagnostic)]
    (and (string? id) (or (= "C2-METADATA" id) (.startsWith ^String id "RC-")))))

(defn- run-check-on-build! [source-path descriptor-path backend mode lean-bin build-root expected]
  (let [input-path (.toFile (java.nio.file.Files/createTempFile
                             "uniform-reader-receipt-" ".json"
                             (make-array java.nio.file.attribute.FileAttribute 0)))
        runner-path (io/file "proofs/reader-conditionals/Run.lean")
        lean-path (.getCanonicalPath (io/file build-root))]
    (try
      (let [source-path (.getCanonicalPath (io/file source-path))
            source-text (slurp source-path :encoding "UTF-8")
            descriptors (destination/read-descriptors! descriptor-path)
            backend (keyword backend)
            mode (keyword mode)
            source-digest (str "sha256:" (digest/sha256-hex source-text))
            owners (reader-selectors/identities)
            result
            (reader-conditionals/with-build
             source-path descriptors mode
             (fn []
               (let [normalized (reader-conditionals/destination)
                    seed-result
                    (reader-conditionals/with-fresh-receipts
                     (fn []
                       (try
                         {:selected (reader-conditionals/read-views! source-path source-text)
                          :seed-selection-receipt
                          (reader-conditionals/receipt-for source-path source-text)}
                         (catch clojure.lang.ExceptionInfo exception
                           {:diagnostic (ex-data exception)
                            :seed-selection-receipt
                            (reader-conditionals/receipt-for source-path source-text)}))))
                    active-result
                    (reader-conditionals/with-fresh-receipts
                     (fn []
                       (try
                         {:authenticated-active
                          (bootstrap/compiler-c2-reader-file-artifact-current source-path)
                          :active-selection-receipt
                          (reader-conditionals/receipt-for source-path source-text)}
                         (catch clojure.lang.ExceptionInfo exception
                           {:active-diagnostic (ex-data exception)
                            :active-selection-receipt
                            (reader-conditionals/receipt-for source-path source-text)}))))]
                 (merge {:descriptor normalized} seed-result active-result))))
            observed (if (:selected result) :accepted (get-in result [:diagnostic :id]))
            _ (when (and expected (not= expected observed))
                (throw (ex-info "Fixture has the wrong reader outcome"
                                {:path source-path :expected expected :observed observed})))
            _refusal-receipt-check
            (when (and (nil? (:selected result))
                       (or (some? (:seed-selection-receipt result))
                           (some? (:active-selection-receipt result))))
              (throw (ex-info "a refused reader invocation left a selection receipt"
                              {:path source-path
                               :seed-receipt? (some? (:seed-selection-receipt result))
                               :active-receipt? (some? (:active-selection-receipt result))})))
            registry (reader-selectors/registry)
            seed-input
            (if-let [selected (:selected result)]
              (do
                (when-not (and (:authenticated-active result) (nil? (:active-diagnostic result)))
                  (throw (ex-info "seed selection accepted without an authenticated SH03 C2 result"
                                  {:diagnostic (:active-diagnostic result)})))
                (let [selection-request
                      {:original (:unselected-products selected)
                       :selected selected
                       :registry registry
                       :backend backend
                       :mode mode
                       :source-text source-text
                       :source-digest source-digest
                       :descriptor (:descriptor result)}
                      input (proof-bridge/selection-input selection-request)]
                  (assert-lock-mutation-rejected! selection-request)
                  (assert-annotation-mutation-rejected! selection-request)
                  input))
              (let [diagnostic (:diagnostic result)
                    active-diagnostic (:active-diagnostic result)
                    original
                    (reader-conditionals/with-build
                     source-path descriptors mode
                     #(reader-conditionals/read-lossless-views! source-path source-text))]
                (when-not (reader-diagnostic? diagnostic)
                  (throw (ex-info "production read failed outside the reader selection contract"
                                  {:diagnostic diagnostic})))
                (when-not (reader-diagnostic? active-diagnostic)
                  (throw (ex-info "authenticated SH03 C2 did not return an independent reader refusal"
                                  {:seed-diagnostic diagnostic
                                   :active-c2-diagnostic active-diagnostic})))
                (when (:authenticated-active result)
                  (throw (ex-info "seed selection refused but authenticated SH03 C2 returned a selected product"
                                  {:seed-diagnostic diagnostic})))
                (proof-bridge/rejection-input
                 {:original original
                  :registry registry
                  :backend backend
                  :mode mode
                  :source-text source-text
                  :source-digest source-digest
                  :descriptor (:descriptor result)
                  :implementation-identities (reader-selectors/identities)
                  :diagnostic diagnostic
                  :active-c2-diagnostic active-diagnostic})))
            authenticated-active (:authenticated-active result)
            active-input
            (when authenticated-active
              (proof-bridge/selection-input
               {:original (:full-c2-artifact authenticated-active)
                :selected authenticated-active
                :registry registry
                :backend backend
                :mode mode
                :source-text source-text
                :source-digest source-digest
                :descriptor (:descriptor result)}))]
        (when-not (and (= backend (get-in result [:descriptor :target]))
                       (= owners (reader-selectors/identities) (:implementationIdentities seed-input))
                       (= source-text (slurp source-path :encoding "UTF-8")))
          (throw (ex-info "Source, backend or reader owners differ from the checked invocation"
                          {:path source-path :backend backend})))
        (when active-input
          (when-not (and (nil? (:activeC2Receipt seed-input))
                         (some? (:activeC2Receipt active-input))
                         (= seed-input (assoc active-input :activeC2Receipt nil)))
            (throw (ex-info "Seed and authenticated SH03 products disagree"
                            {:path source-path
                             :fields (filterv #(not= (get seed-input %) (get active-input %))
                                              (keys (dissoc seed-input :activeC2Receipt)))}))))
        (proof-bridge/write-selection-input! input-path seed-input)
        (let [seed-output
              (run-process! [lean-bin "--run" (.getCanonicalPath runner-path)
                             (.getCanonicalPath input-path)] lean-path ".")
              active-output
              (when active-input
                (proof-bridge/write-selection-input! input-path active-input)
                (run-process! [lean-bin "--run" (.getCanonicalPath runner-path)
                               (.getCanonicalPath input-path)] lean-path "."))]
          (str seed-output (when active-output (str "\n" active-output)))))
      (finally
        (delete-tree! input-path)))))

(defn- run-check! [source-path descriptor-path backend mode formal-root lean-bin]
  (let [build-root (build-lean-checker! formal-root lean-bin)]
    (try
      (run-check-on-build! source-path descriptor-path backend mode lean-bin build-root nil)
      (finally (delete-tree! build-root)))))

(def ^:private suite-cases
  [["portable" "jvm" "jvm" :accepted]
   ["portable" "node" "js-ts" :accepted]
   ["version" "jvm" "jvm" :accepted]
   ["scalar" "scalar" "js-ts" :accepted]
   ["codec" "jvm" "jvm" :accepted]
   ["codec" "node" "js-ts" :accepted]
   ["quoted" "jvm" "jvm" :accepted]
   ["metadata" "jvm" "jvm" :accepted]
   ["nested-bindings" "jvm" "jvm" :accepted]
   ["refusal-unmatched" "jvm" "jvm" "RC-NO-MATCH"]
   ["refusal-version" "jvm-unversioned" "jvm" "RC-MISSING-VERSION"]
   ["refusal-duplicate" "jvm" "jvm" "RC-DUPLICATE"]
   ["refusal-map" "jvm" "jvm" "RC-MAP"]
   ["refusal-operator" "jvm" "jvm" "RC-POSITION"]
   ["refusal-splice" "jvm" "jvm" "RC-SPLICE"]
   ["refusal-unknown" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-authority" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-position" "jvm" "jvm" "RC-POSITION"]
   ["refusal-unmatched-position" "jvm" "jvm" "RC-POSITION"]
   ["refusal-unversioned-position" "jvm-unversioned" "jvm" "RC-POSITION"]
   ["refusal-earlier-match" "jvm" "jvm" "RC-NO-MATCH"]
   ["refusal-earlier-binding" "jvm" "jvm" "RC-BINDING"]
   ["refusal-earlier-map" "jvm" "jvm" "RC-MAP"]
   ["refusal-single-payload" "jvm" "jvm" "RC-POSITION"]
   ["refusal-metadata" "jvm" "jvm" "C2-METADATA"]
   ["refusal-metadata-key" "jvm" "jvm" "C2-METADATA"]
   ["refusal-metadata-target" "jvm" "jvm" "C2-METADATA"]
   ["refusal-unknown-target" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-unsupported-target" "jvm" "jvm" "RC-UNSUPPORTED"]
   ["refusal-binding" "jvm" "jvm" "RC-BINDING"]
   ["refusal-target" "jvm" "jvm" "RC-TARGET"]])

(defn- run-suite! [formal-root lean-bin kernel]
  (let [build-root (build-lean-checker! formal-root lean-bin)
        examples "examples/reader-conditionals/"
        failures (atom [])]
    (try
      (doseq [[source descriptor backend expected] suite-cases]
        (println "#" source backend)
        (try
          (println (run-check-on-build! (str examples source ".uform")
                                        (str examples descriptor ".edn")
                                        backend "reproducible" lean-bin build-root expected))
          (catch Exception failure
            (println "FAILED" source backend (.getMessage failure))
            (swap! failures conj {:source source :descriptor descriptor
                                  :backend backend :message (.getMessage failure)
                                  :diagnostic (ex-data failure)})))
        (flush))
      (when (seq @failures)
        (throw (ex-info "Reader receipt comparisons failed" {:failures @failures})))
      (when kernel
        (print (run-process! [kernel "--fresh" "--verbose" "Receipt"]
                             (.getCanonicalPath ^java.io.File build-root) ".")))
      (finally (delete-tree! build-root)))))

(defn -main [& args]
  (cond
    (= 6 (count args)) (print (apply run-check! args))
    (and (#{3 4} (count args)) (= "--suite" (first args)))
    (run-suite! (second args) (nth args 2) (nth args 3 nil))
    :else
    (throw (ex-info
            (str "usage: clojure proofs/reader-conditionals/verify.clj "
                 "SOURCE.uform DESTINATION.edn BACKEND MODE FORMAL-SPECS-ROOT LEAN-BINARY\n"
                 "   or: clojure proofs/reader-conditionals/verify.clj --suite "
                 "FORMAL-SPECS-ROOT LEAN-BINARY [LEANCHECKER-BINARY]")
            {:argument-count (count args)}))))

(apply -main *command-line-args*)
