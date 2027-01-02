(require '[clojure.edn :as edn]
         '[uniform.cli.destination :as destination]
         '[clojure.java.io :as io]
         '[uniform.digest :as digest]
         '[uniform.bootstrap :as bootstrap]
         '[uniform.reader.conditionals :as reader-conditionals]
         '[uniform.reader.selectors :as reader-selectors]
         '[uniform.reader.conditionals.matrix-bridge :as matrix-bridge]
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

(def ^:private implementation-modules
  ["Receipt" "Grammar" "ReplacementSound" "ApiIndex" "MatrixReceipt"
   "VersionRefinement" "VersionReceipt" "Implementation"])

(defn- replay-kernel! [^java.io.File build-root kernel]
  (when kernel
    ;; Lean 4.37.1 replays the transitive environment of a single module
    ;; in an empty kernel. Audit.lean requires every implementation import.
    (print (run-process! [kernel "--fresh" "--verbose" "Implementation"]
                         (.getCanonicalPath build-root) "."))))

(defn- build-lean-checker! [formal-root lean-bin]
  (let [formal-root (.getCanonicalPath (io/file formal-root))
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "uniform-reader-lean-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        module-dir (io/file root "Uniform/ReaderConditionals")
        modules ["Model" "Isolation" "Authority" "Admission" "SelectedEquality"
                 "ProjectionCorrespondence" "RawProjectionCorrespondence" "AdmissionLaws"
                 "Portability" "PortabilityLaws"]
        proof-root (io/file formal-root "reader-conditionals/proofs")
        module-root (io/file proof-root "Uniform/ReaderConditionals")
        lean-path (.getCanonicalPath root)]
    (try
      (.mkdirs module-dir)
      (doseq [module modules]
        (run-process! [lean-bin "-DwarningAsError=true" "-o"
                       (.getCanonicalPath (io/file module-dir (str module ".olean")))
                       (.getCanonicalPath (io/file module-root (str module ".lean")))]
                      lean-path (.getCanonicalPath proof-root)))
      (doseq [module implementation-modules]
        (run-process! [lean-bin "-DwarningAsError=true" "-o"
                       (.getCanonicalPath (io/file root (str module ".olean")))
                       (str module ".lean")]
                      lean-path "proofs/reader-conditionals"))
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

(defn- check-application-selection! [application-selection replayed]
  ;; Both calls used the same canonical path. Compare the full active C2
  ;; receipt, including the original spans omitted by the seed comparison.
  (when-not (and (map? replayed)
                 (every? #(get replayed %) [:reader-revision :registry-revision :identity
                                            :source-artifact-id :selected-projection-id])
                 (seq (:decisions replayed))
                 (every? #(map? (:span %)) (:decisions replayed))
                 (= application-selection replayed))
    (throw (ex-info "The checked application and its reader replay disagree"
                    {:descriptor (:descriptor replayed) :reason :application-selection}))))

(defn- check-application-binding! [selection replayed]
  (check-application-selection! selection replayed)
  (doseq [[field changed] [[:projection (dissoc selection :selected-projection-id)]
                           [:span (update-in selection [:decisions 0] dissoc :span)]
                           [:branch (update-in selection [:decisions 0] dissoc :branch-id)]]]
    (let [reason (try (check-application-selection! changed replayed) nil
                      (catch clojure.lang.ExceptionInfo error (:reason (ex-data error))))]
      (when-not (= :application-selection reason)
        (throw (ex-info "The reader replay accepted an altered application receipt"
                        {:field field :reason reason}))))))

(defn- hosted-observation [path text]
  (reader-conditionals/with-fresh-receipts
    (fn []
      (let [result (try
                     {:selected (reader-conditionals/read-views! path text)}
                     (catch clojure.lang.ExceptionInfo e
                       {:diagnostic (ex-data e) :message (ex-message e)
                        :raw (reader-conditionals/read-lossless-views! path text)}))]
        (assoc result :seed-selection-receipt (reader-conditionals/receipt-for path text))))))

(defn- check-grammar-replay! [path text]
  ;; Compare the pre-optimization table port, first read and actual reuse.
  ;; Keep the ordinary and authenticated receipt indexes independent.
  (let [port #'bootstrap/compatibility-reader-table
        normal @port
        observe #(hosted-observation path text)
        direct (with-redefs-fn {port bootstrap/stage1-reader-table} observe)
        tables (atom [])
        recording (fn [] (let [t (normal)] (swap! tables conj t) t))
        [cold warm] (with-redefs-fn {port recording} #(vector (observe) (observe)))]
    (when-not (and (<= 2 (count @tables))
                   (every? #(identical? (first @tables) %) (rest @tables))
                   (= direct cold warm)
                   ;; Clojure equality ignores metadata on forms.
                   (binding [*print-meta* true *print-length* nil *print-level* nil]
                     (apply = (map pr-str [direct cold warm]))))
      (throw (ex-info "Hosted grammar replay diverged or missed reuse"
                      {:path path :table-reads (count @tables)})))
    warm))

(defn- run-check-on-build!
  [source-path descriptor-path backend mode lean-bin build-root expected & [application-selection]]
  (let [input-path (.toFile (java.nio.file.Files/createTempFile
                             "uniform-reader-receipt-" ".json"
                             (make-array java.nio.file.attribute.FileAttribute 0)))
        runner-path (io/file "proofs/reader-conditionals/Run.lean")
        lean-path (.getCanonicalPath (io/file build-root))]
    (try
      (let [source-path (.getCanonicalPath (io/file source-path))
            source-text (slurp source-path :encoding "UTF-8")
            descriptors (if (vector? descriptor-path)
                          descriptor-path
                          (destination/read-descriptors! descriptor-path))
            backend (keyword backend)
            mode (keyword mode)
            source-digest (str "sha256:" (digest/sha256-hex source-text))
            owners (reader-selectors/identities)
            result
            (reader-conditionals/with-build
              source-path descriptors mode
              (fn []
                (let [normalized (reader-conditionals/destination)
                      seed-result (check-grammar-replay! source-path source-text)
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
            _application-join
            (when application-selection
              (check-application-binding! application-selection (:active-selection-receipt result)))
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
                    original (:raw result)]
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
   ["implicit-jvm" "jvm" "jvm" :accepted]
   ["implicit-jvm" "scalar" "js-ts" "RC-TARGET"]
   ["scalar" "scalar" "js-ts" :accepted]
   ["codec" "jvm" "jvm" :accepted]
   ["codec" "node" "js-ts" :accepted]
   ["quoted" "jvm" "jvm" :accepted]
   ["syntax-quote" "jvm" "jvm" :accepted]
   ["refusal-template-binding" "jvm" "jvm" "RC-BINDING"]
   ["refusal-template-splice" "jvm" "jvm" "RC-POSITION"]
   ["refusal-template-abbreviation" "jvm" "jvm" "RC-POSITION"]
   ["refusal-template-map" "jvm" "jvm" "RC-MAP"]
   ["refusal-template-arity" "jvm" "jvm" "RC-POSITION"]
   ["refusal-quote-arity" "jvm" "jvm" "RC-POSITION"]
   ["quoted-occurrences" "jvm" "jvm" :accepted]
   ["quoted-occurrences" "node" "js-ts" :accepted]
   ["metadata" "jvm" "jvm" :accepted]
   ["nested-bindings" "jvm" "jvm" :accepted]
   ["quoted-namespace" "jvm" "jvm" :accepted]
   ["annotated-bindings" "jvm" "jvm" :accepted]
   ["destructured-bindings" "jvm" "jvm" :accepted]
   ["refusal-odd-let-before-body" "jvm" "jvm" "RC-BINDING"]
   ["refusal-selected-loop-vector" "jvm" "jvm" "RC-BINDING"]
   ["refusal-binding-before-sibling" "jvm" "jvm" "RC-BINDING"]
   ["refusal-spliced-pattern" "jvm" "jvm" "RC-BINDING"]
   ["refusal-selected-pattern" "jvm" "jvm" "RC-BINDING"]
   ["refusal-selected-nonvector" "jvm" "jvm" "RC-BINDING"]
   ["refusal-selected-let-operator" "jvm" "jvm" "RC-BINDING"]
   ["refusal-annotated-loop-vector" "jvm" "jvm" "RC-BINDING"]
   ["refusal-annotated-pattern" "jvm" "jvm" "RC-BINDING"]
   ["refusal-absent-vector" "jvm" "jvm" "RC-BINDING"]
   ["refusal-pairs-before-nonliteral" "jvm" "jvm" "RC-PAIRS"]
   ["refusal-pairs-before-payload" "jvm" "jvm" "RC-PAIRS"]
   ["repeated-operands" "jvm" "jvm" :accepted]
   ["parameter-prefix" "jvm" "jvm" :accepted]
   ["refusal-match-scrutinee" "jvm" "jvm" "RC-POSITION"]
   ["refusal-catch-name" "jvm" "jvm" "RC-POSITION"]
   ["refusal-selected-name-parameters" "jvm" "jvm" "RC-POSITION"]
   ["refusal-selected-defn-attributes" "jvm" "jvm" "RC-POSITION"]
   ["refusal-attributed-defmacro-parameters" "jvm" "jvm" "RC-POSITION"]
   ["refusal-qualified-when" "jvm" "jvm" "RC-POSITION"]
   ["refusal-thread-initial" "jvm" "jvm" "RC-POSITION"]
   ["refusal-default-before-unknown" "jvm" "jvm" "RC-DEFAULT"]
   ["refusal-repeated-default" "jvm" "jvm" "RC-DEFAULT"]
   ["refusal-duplicate-before-unknown" "jvm" "jvm" "RC-DUPLICATE"]
   ["refusal-compound-missing-version" "jvm-unversioned" "jvm" "RC-MISSING-VERSION"]
   ["refusal-version-component" "jvm" "jvm" "RC-VERSION"]
   ["refusal-wildcard-component" "jvm" "jvm" "RC-VERSION"]
   ["refusal-version-prefix" "jvm" "jvm" "RC-SELECTOR"]
   ["refusal-nested-default" "jvm" "jvm" "RC-SELECTOR"]
   ["refusal-duplicate-compound" "jvm" "jvm" "RC-DUPLICATE"]
   ["refusal-unknown-compound" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-unknown-before-nested-default" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-unknown-before-conjunct-support" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-unknown-before-alternative-support" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-version-before-alternative-support" "jvm" "jvm" "RC-VERSION"]
   ["refusal-unsupported-unvisited-alternative" "jvm" "jvm" "RC-UNSUPPORTED"]
   ["refusal-unmatched" "jvm" "jvm" "RC-NO-MATCH"]
   ["refusal-version" "jvm-unversioned" "jvm" "RC-MISSING-VERSION"]
   ["refusal-duplicate" "jvm" "jvm" "RC-DUPLICATE"]
   ["refusal-map" "jvm" "jvm" "RC-MAP"]
   ["refusal-operator" "jvm" "jvm" "RC-POSITION"]
   ["refusal-splice" "jvm" "jvm" "RC-SPLICE"]
   ["refusal-unknown" "jvm" "jvm" "RC-UNKNOWN"]
   ["refusal-authority" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-nonliteral-before-identity" "jvm" "jvm" "RC-SELECTOR"]
   ["refusal-splice-before-nonliteral" "jvm" "jvm" "RC-SPLICE"]
   ["refusal-nonliteral-before-splice" "jvm" "jvm" "RC-SELECTOR"]
   ["refusal-identity-before-grammar" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-identity-before-lookup" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-profiles" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-header-namespace" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-header-operator" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-empty-targets" "jvm" "jvm" "RC-TARGET"]
   ["refusal-authority-splice" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-authority-header" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-authority-nested" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-authority-clause" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-authority-identity" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-authority-field" "jvm" "jvm" "RC-AUTHORITY"]
   ["refusal-target-before-body" "jvm" "jvm" "RC-TARGET"]
   ["refusal-target-before-field" "jvm" "jvm" "RC-TARGET"]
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

(defn- check-versions! [^java.io.File build-root lean-bin]
  ;; Exercise each shared spelling on both sides, including refusals.
  ;; Inputs and compiler results travel together. Lean derives the answer.
  (let [fixtures (edn/read-string
                  (slurp "contracts/reader-conditionals-cases.edn" :encoding "UTF-8"))
        spellings (distinct
                   (mapcat (fn [{:keys [input left right]}]
                             (if input [input] [left right]))
                           (:version-cases fixtures)))
        rows (for [left spellings right spellings]
               {:left left :right right
                :result (reader-selectors/invoke! 'rc-version-compare [left right :decimal])})
        input (io/file build-root "versions.json")]
    (when-not (.createNewFile input)
      (throw (ex-info "The private version input file must be fresh" {})))
    (proof-bridge/write-selection-input! input rows)
    (print (run-process! [lean-bin "--run" "RunVersions.lean" (.getCanonicalPath input)]
                         (.getCanonicalPath build-root) "proofs/reader-conditionals"))
    (flush)))

(defn- run-suite! [formal-root lean-bin kernel]
  (let [build-root (build-lean-checker! formal-root lean-bin)
        examples "examples/reader-conditionals/"
        failures (atom [])]
    (try
      (check-versions! build-root lean-bin)
      (doseq [[source descriptor backend expected] suite-cases]
        (println "#" source backend)
        (try
          (println (run-check-on-build! (str examples source ".uform")
                                        (str examples descriptor ".edn")
                                        backend "reproducible" lean-bin build-root expected))
          (catch Exception failure
            (println "FAILED" source backend (.getMessage failure))
            (when-let [output (:output (ex-data failure))]
              (println output))
            (swap! failures conj {:source source :descriptor descriptor
                                  :backend backend :message (.getMessage failure)
                                  :diagnostic (ex-data failure)})))
        (flush))
      (when (seq @failures)
        (throw (ex-info "Reader receipt comparisons failed" {:failures @failures})))
      (replay-kernel! build-root kernel)
      (finally (delete-tree! build-root)))))

(defn- run-matrix! [source-path descriptor-path formal-root lean-bin kernel]
  (let [build-root (build-lean-checker! formal-root lean-bin)
        input-path (io/file build-root "checked-matrix.json")]
    (try
      ;; Generate the observations only from the compiler invoked here. The
      ;; CLI accepts no receipt file, saved application or checked artifact.
      (let [verify-selection!
            (fn [path matrix selection]
              (when-not selection
                (throw (ex-info "The portable application has no R2 selection" {:path path})))
              (println "# Application reader replay" (:descriptor selection))
              (println (run-check-on-build! path matrix (:target (first matrix)) :reproducible
                                            lean-bin build-root :accepted selection))
              (flush))
            input (matrix-bridge/checked-input! source-path descriptor-path verify-selection!)]
        (when-not (.createNewFile input-path)
          (throw (ex-info "The private matrix input file must be fresh" {})))
        (proof-bridge/write-selection-input! input-path input)
        (print (run-process! [lean-bin "--run" "RunMatrix.lean"
                              (.getCanonicalPath input-path)]
                             (.getCanonicalPath ^java.io.File build-root)
                             "proofs/reader-conditionals"))
        (replay-kernel! build-root kernel))
      (finally (delete-tree! build-root)))))

(defn -main [& args]
  (cond
    (and (#{5 6} (count args)) (= "--matrix" (first args)))
    (run-matrix! (second args) (nth args 2) (nth args 3) (nth args 4) (nth args 5 nil))
    (and (= 6 (count args)) (not (#{"--suite" "--matrix"} (first args))))
    (print (apply run-check! args))
    (and (#{3 4} (count args)) (= "--suite" (first args)))
    (run-suite! (second args) (nth args 2) (nth args 3 nil))
    :else
    (throw (ex-info
            (str "usage: clojure proofs/reader-conditionals/verify.clj "
                 "SOURCE.uform DESTINATION.edn BACKEND MODE FORMAL-SPECS-ROOT LEAN-BINARY\n"
                 "   or: clojure proofs/reader-conditionals/verify.clj --suite "
                 "FORMAL-SPECS-ROOT LEAN-BINARY [LEANCHECKER-BINARY]\n"
                 "   or: clojure proofs/reader-conditionals/verify.clj --matrix "
                 "SOURCE.uform DESTINATIONS.edn FORMAL-SPECS-ROOT LEAN-BINARY [LEANCHECKER-BINARY]")
            {:argument-count (count args)}))))

(apply -main *command-line-args*)
