(ns ci.run
  "CI orchestration only. Receipts are observations, never compiler authority."
  (:refer-clojure :exclude [run! descendants])
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [uniform.process-supervision :as process-supervision]))

(def output "target/ci")
(def ^:private log-preview-max-chars 4096)
(def runtime-deps "{:deps {org.clojure/clojure {:mvn/version \"1.12.5\"}}}")
(def semantic-modes #{"static" "contracts" "bootstrap" "macro" "resolution"
                      "resolution-pipeline" "resolution-unmetered"
                      "resolution-invocation-selection" "checked-core-runtime"})
(def always-pr-modes #{"static" "contracts"})
(def stage-order ["bootstrap" "macro" "resolution" "checked-core-runtime"])
(def leaf-modes #{"leaves-portable" "leaves-darwin"})
(def resolution-modes #{"resolution" "resolution-pipeline" "resolution-unmetered"
                        "resolution-invocation-selection"})

;; Keep the existing full Resolution pipeline namespace in two fresh JVM
;; processes.  The final verifier performs its own current-product replay and
;; can consume the whole child watchdog; the other vars remain one ordinary
;; cohort.  The runner's --regex/--exact selectors are the only partition
;; mechanism so each child retains the normal namespace loading and fixtures.
(def resolution-pipeline-final-test
  "verifier-requires-fresh-replay-current-products-and-public-proof")
(def resolution-pipeline-cohort-regex
  "^(?!.*verifier-requires-fresh-replay-current-products-and-public-proof$).+")

(def macro-receipt-test-vars
  ["public-receipt-reuse-requires-current-stage-and-seed-operations"
   "source-backed-operation-interpositions-stay-live"
   "identical-value-thread-binding-disables-receipt-reuse"
   "artifact-forgeries-and-physical-provenance-drift-fail-verification"])
(def macro-pipeline-cohort-regex
  (str "^(?!.*(?:" (str/join "|" (map #(java.util.regex.Pattern/quote %) macro-receipt-test-vars)) ")$).+"))

(def c7-source-path
  "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")

(def b6-source-path
  "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform")

(def ^:private b6-guard-test-paths
  #{"bootstrap/clojure/test/uniform/backend/js_checked_guard_test.clj"
    "bootstrap/clojure/test/uniform/backend/js_guard_reader.clj"
    "bootstrap/clojure/test/uniform/backend/js_guard_seed.clj"})

(def ^:private checked-reader-paths
  #{"bootstrap/clojure/src/uniform/reader.clj"
    "bootstrap/clojure/src/uniform/reader/conditionals.clj"
    "bootstrap/clojure/src/uniform/reader/selectors.clj"
    "bootstrap/clojure/src/uniform/compiler/application.clj"
    "bootstrap/clojure/src/uniform/compiler/reader_application.clj"
    "bootstrap/clojure/src/uniform/compiler/portability.clj"
    "bootstrap/clojure/src/uniform/backend/js_checked_mir.clj"
    "bootstrap/clojure/src/uniform/cli/destination.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00666-stage2-runtime-derived-packet-owner.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00668-p15-s23-closed-runtime-packet-authentic-owner.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00757-p15-s23-closed-runtime-target-record.clj"
    "bootstrap/clojure/test/uniform/reader/checked_build_test.clj"
    "bootstrap/clojure/test/uniform/reader/runtime_artifacts_test.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-packet.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-manifest.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-provenance.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/semantic_late/141626-js-ts-backend-artifact.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00769-js-ts-backend-validate-manifest.clj"
    "bootstrap/clojure/test/uniform/reader/runtime_js_test.clj"
    "contracts/reader-platforms.edn"
    "language/compiler/src/uniform/compiler/reader_conditionals.uform"
    "language/compiler/src/uniform/compiler/reader_projection.uform"
    "bootstrap/uniform/src/uniform/bootstrap/reader.uform"})

(def ^:private selector-export-paths
  #{"examples/checked-core/choose.uform"
    "bootstrap/clojure/src/uniform/c2_pass_cache/source_snapshot.clj"
    "language/compiler/src/uniform/compiler/scalar_select_checked_core.uform"
    "bootstrap/clojure/src/uniform/reader_namespace.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/load_order.edn"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/foundation/00010-assert-namespace-effect-and-capability.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00716-p15-s23-c6c10-normalize-deferred-ratios-in-plan.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/bootstrap-p15/00744a-selector-checked-core-export.clj"
    "bootstrap/clojure/src/uniform/compiler/application.clj"
    "bootstrap/clojure/src/uniform/compiler/checked_targets.clj"
    "bootstrap/clojure/src/uniform/compiler/silicon_target.clj"
    "bootstrap/clojure/src/uniform/compiler/checked_core_binding_report.clj"
    "bootstrap/clojure/src/uniform/compiler/checked_core_export.clj"
    "bootstrap/clojure/src/uniform/compiler/checked_core_identity.clj"
    "bootstrap/clojure/src/uniform/compiler/scalar_source.clj"
    "bootstrap/clojure/src/uniform/compiler/selector_evidence.clj"
    "bootstrap/clojure/src/uniform/compiler/uc01.clj"
    "bootstrap/clojure/test/uniform/compiler/checked_core_application_test.clj"
    "bootstrap/clojure/test/uniform/compiler/checked_targets_test.clj"
    "bootstrap/clojure/test/uniform/compiler/checked_core_binding_report_test.clj"
    "bootstrap/clojure/test/uniform/compiler/checked_core_export_test.clj"
    "bootstrap/clojure/test/uniform/compiler/checked_core_identity_test.clj"
    "bootstrap/clojure/test/uniform/compiler/scalar_source_test.clj"})

(def ^:private public-js-smoke-paths
  #{"bin/uniform"
    "bootstrap/clojure/src/uniform/cli/launcher.clj"
    "bootstrap/clojure/src/uniform/cli/entrypoint.clj"
    "bootstrap/clojure/src/uniform/cli/dispatch.clj"
    "bootstrap/clojure/src/uniform/cli/compile_request.clj"
    "bootstrap/clojure/src/uniform/cli/compile_command.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/release-p18/00916-p18-t04-parse-compile-request.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/release-p18/00927-p18-t04-compile-js-ts-target-file.clj"
    "bootstrap/clojure/src/uniform/compiler/application.clj"
    "bootstrap/clojure/src/uniform/backend/js_checked_mir.clj"
    "bootstrap/clojure/test/uniform/compiler/public_js_acceptance.clj"
    "bootstrap/clojure/test/uniform/compiler/public_js_smoke_test.clj"
    "examples/checked-js/acceptance.uform"})

(def leaf-stage-consumer-paths
  "Exact paths whose consumer runs in checked-core-runtime and is outside the leaf catalog."
  #{c7-source-path b6-source-path})

;; The current SH-03 plan reads its Uniform source through the seed form
;; reader and reports tampering through the C2 reader diagnostics.
(def ^:private reader-plan-hash-path-prefixes
  ["bootstrap/uniform/src/uniform/bootstrap/reader.uform"
   "bootstrap/clojure/src/uniform/reader_primitives.clj"
   "bootstrap/clojure/src/uniform/reader_cursor.clj"
   "bootstrap/clojure/src/uniform/reader_host_oracle.clj"
   "bootstrap/clojure/src/uniform/reader_namespace.clj"
   "bootstrap/clojure/src/uniform/c2_reader_diagnostics"
   "bootstrap/clojure/test/uniform/self_hosting/sh03_reader_adapter_test.clj"])

;; These are the existing owner boundaries exposed by the CI matrix.  Keep
;; this table deliberately small: an unlisted path is cross-cutting and must
;; retain the full matrix rather than being guessed into one stage.
(def stage-path-prefixes
  {"bootstrap" (into reader-plan-hash-path-prefixes
                     ["bootstrap/uniform/src/uniform/reader.uform"
                      "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"
                      "bootstrap/uniform/src/uniform/compiler/l1_c2_surface_syntax_reader.uform"
                      "bootstrap/uniform/src/uniform/compiler/c3_syntax_object_model.uform"
                      "bootstrap/clojure/src/uniform/reader.clj"
                      "bootstrap/clojure/src/uniform/reader_diagnostic_policy.clj"
                      "bootstrap/clojure/src/uniform/c2_reader_product_projection"
                      "bootstrap/clojure/src/uniform/c3_literal_projection"
                      "bootstrap/clojure/src/uniform/c3_reader_expansions.clj"
                      "bootstrap/clojure/src/uniform/c3_reader_integrity"
                      "bootstrap/clojure/src/uniform/c3_reader_integrity.clj"
                      "bootstrap/clojure/src/uniform/c3_syntax_construction"
                      "bootstrap/clojure/src/uniform/c3_syntax_construction.clj"
                      "bootstrap/clojure/src/uniform/c3_syntax_diagnostics"
                      "bootstrap/clojure/src/uniform/c3_syntax_diagnostics.clj"
                      "bootstrap/clojure/src/uniform/c3_syntax_evidence.clj"
                      "bootstrap/clojure/src/uniform/c3_syntax_verification"
                      "bootstrap/clojure/src/uniform/c3_syntax_verification.clj"
                      "bootstrap/clojure/src/uniform/c3_artifact_identity.clj"
                      "bootstrap/clojure/src/uniform/syntax.clj"
                      "bootstrap/clojure/src/uniform/syntax_object_stream.clj"
                      "bootstrap/clojure/src/uniform/syntax_origin.clj"
                      "bootstrap/clojure/test/uniform/reader"
                      "bootstrap/clojure/test/uniform/reader_"
                      "bootstrap/clojure/test/uniform/c2_reader_"
                      "bootstrap/clojure/test/uniform/c3_"
                      "bootstrap/clojure/test/uniform/syntax"
                      "bootstrap/clojure/test/uniform/syntax_"
                      "bootstrap/clojure/test/uniform/bootstrap_compatibility/c3_test.clj"
                      "bootstrap/clojure/test/uniform/self_hosting/sh03_"
                      "bootstrap/clojure/test/uniform/self_hosting/sh04_"
                      "bootstrap/clojure/fixtures/self-hosting/sh-03"
                      "bootstrap/clojure/fixtures/self-hosting/sh-04"])
   "macro" ["language/compiler/src/uniform/macro.uform"
            "language/compiler/src/uniform/compiler/c4_macro_expansion_engine.uform"
            "bootstrap/clojure/src/uniform/macro.clj"
            "bootstrap/clojure/src/uniform/macro_run_storage.clj"
            "bootstrap/clojure/src/uniform/macro_expansion"
            "bootstrap/clojure/src/uniform/c4_macro_evidence.clj"
            "bootstrap/clojure/test/uniform/macro"
            "bootstrap/clojure/test/uniform/macro_"
            "bootstrap/clojure/test/uniform/c4_"
            "bootstrap/clojure/test/uniform/bootstrap_compatibility/c4_test.clj"
            "bootstrap/clojure/test/uniform/self_hosting/sh05_"
            "bootstrap/clojure/test/uniform/self_hosting/macro_run_storage_test.clj"
            "bootstrap/clojure/fixtures/self-hosting/sh-05"]
   "resolution" ["language/compiler/src/uniform/resolution.uform"
                 "language/compiler/src/uniform/compiler/c5_name_resolution_namespace_analyzer.uform"
                 "bootstrap/clojure/src/uniform/resolution.clj"
                 "bootstrap/clojure/src/uniform/c5_name_resolution"
                 "bootstrap/clojure/src/uniform/c5_name_resolution.clj"
                 "bootstrap/clojure/test/uniform/resolution"
                 "bootstrap/clojure/test/uniform/resolution_"
                 "bootstrap/clojure/test/uniform/c5_"
                 "bootstrap/clojure/test/uniform/bootstrap_compatibility/c5_test.clj"
                 "bootstrap/clojure/test/uniform/self_hosting/sh06_"
                 "bootstrap/clojure/test/uniform/self_hosting/resolution_"
                 "bootstrap/clojure/fixtures/self-hosting/sh-06"]
   "checked-core-runtime" (into ["language/compiler/src/uniform/checked_core.uform"
                                 "language/compiler/src/uniform/compiler/c6_c10_checked_core_pipeline.uform"
                                 "language/compiler/src/uniform/compiler/c6_call_arity_legality.uform"
                                 "language/compiler/src/uniform/compiler/c6_core_lowering_engine.uform"
                                 "bootstrap/clojure/src/uniform/checked_core.clj"
                                 "bootstrap/clojure/src/uniform/checked_core"
                                 "bootstrap/clojure/src/uniform/c6_core_lowering"
                                 "bootstrap/clojure/src/uniform/c6_core_lowering.clj"
                                 "bootstrap/clojure/test/uniform/checked_core"
                                 "bootstrap/clojure/test/uniform/c6_"
                                 "bootstrap/clojure/test/uniform/self_hosting/sh07_var_reference_test.clj"
                                 "bootstrap/clojure/test/uniform/self_hosting/sh07_mutation_test.clj"
                                 "bootstrap/clojure/fixtures/self-hosting/sh-07"
                                 c7-source-path
                                 b6-source-path]
                                b6-guard-test-paths)})

(defn command [heap & args]
  (into ["clojure" (str "-J-Xmx" heap) "-Srepro" "-Sdeps" runtime-deps] args))

(defn descendants [^Process process]
  (let [{:keys [handles error]}
        (process-supervision/handle-descendants (.toHandle process))]
    (if error (throw error) handles)))

(defn- tracked-cleanup?
  [cleanup]
  (and (true? (:tracked-complete? cleanup))
       (false? (:root-alive? cleanup))
       (zero? (long (or (:descendants-alive cleanup) 0)))
       (empty? (or (:survivor-pids cleanup) []))))

(defn stop!
  ([^Process process children]
   (stop! process children (process-supervision/retain-owned-process! process)))
  ([^Process _process children owned]
   (swap! (:handles owned) #(vec (distinct (concat % children))))
   (let [cleanup (process-supervision/finalize-owned-process!
                  owned {:grace-ms 0 :timeout-ms 5000})]
     (when (or (:cleanup-error cleanup) (:discovery-error cleanup))
       (throw (ex-info "Owned process cleanup failed"
                       {:cleanup cleanup})))
     cleanup)))

(defn await! [^Process process seconds]
  (let [owned (process-supervision/retain-owned-process! process)
        cleanup-attempted? (atom false)]
    (try
      (let [waited (process-supervision/wait-for-process!
                    process (long (* seconds 1000)) owned)
            cleanup (do
                      (reset! cleanup-attempted? true)
                      (stop! process [] owned))
            completed? (:completed? waited)
            error? (some? (:error waited))
            exit-code (cond
                        error? 1
                        completed? (try (.exitValue process)
                                        (catch Throwable _ 1))
                        :else 124)
            cleanup-ok? (tracked-cleanup? cleanup)]
        {:status (cond (not cleanup-ok?) :failed
                       error? :failed
                       (not completed?) :timeout
                       (zero? exit-code) :passed
                       :else :failed)
         :exit-code (if cleanup-ok? exit-code 1)
         :pid (.pid process)
         :descendant-pids (:descendant-pids cleanup)})
      (catch Throwable original
        (when-not @cleanup-attempted?
          (try
            (reset! cleanup-attempted? true)
            (stop! process [] owned)
            (catch Throwable cleanup-error
              (when-not (identical? original cleanup-error)
                (.addSuppressed ^Throwable original cleanup-error)))))
        (throw original)))))

(defn- read-log-preview
  "Read at most one character past the preview limit without reading the log in full."
  [reader log-path]
  (let [buffer (char-array (inc log-preview-max-chars))]
    (loop [offset 0]
      (if (= offset (alength buffer))
        (str (String. buffer 0 log-preview-max-chars)
             "\n[log preview truncated; full log: " log-path "]")
        (let [count (.read reader buffer offset (- (alength buffer) offset))]
          (cond
            (= -1 count)
            (when (pos? offset)
              (String. buffer 0 offset))

            (pos? count)
            (recur (+ offset count))

            :else
            (let [character (.read reader)]
              (if (= -1 character)
                (when (pos? offset)
                  (String. buffer 0 offset))
                (do
                  (aset-char buffer offset (char character))
                  (recur (inc offset)))))))))))

(defn- log-preview
  "Read a bounded diagnostic preview while retaining the complete log on disk."
  [^java.io.File log]
  (when (.isFile log)
    (with-open [reader (io/reader log)]
      (read-log-preview reader (.getPath log)))))

(defn execute!
  ([id seconds argv] (execute! id seconds argv nil))
  ([id seconds argv stdin-path]
   (.mkdirs (io/file output))
   (let [started (System/currentTimeMillis)
         log (io/file output (str id ".log"))
         receipt (io/file output (str id ".edn"))
         initial {:id id :argv argv :timeout-seconds seconds
                  :started-ms started :status :running
                  :commit (System/getenv "GITHUB_SHA")
                  :run-id (System/getenv "GITHUB_RUN_ID")
                  :run-attempt (System/getenv "GITHUB_RUN_ATTEMPT")
                  :stdin-path stdin-path}]
     (spit receipt (pr-str initial))
     (println "CI command" id "started")
     (let [result
           (try
             (let [process (process-supervision/start-process
                            argv {:redirect-error-stream true
                                  :redirect-output log
                                  :redirect-input (when stdin-path
                                                    (io/file stdin-path))})]
               (await! process seconds))
             (catch Exception error
               (spit log (str error) :append true)
               {:status :launch-error :exit-code 125}))
           result (merge initial result {:finished-ms (System/currentTimeMillis)})]
       (spit receipt (str (pr-str result) "\n"))
       (println "CI command" id "finished" (:status result)
                "exit" (:exit-code result))
       (when-not (= :passed (:status result))
         (when-let [preview (log-preview log)]
           (println "CI log preview:" preview)))
       (flush)
       result))))

(defn script [id path & args]
  [id 90 (apply command "512m" "-M" path args)])

(defn base-ref [base]
  (if (and base (re-matches #"[0-9a-f]{40}" base)
           (not= base (apply str (repeat 40 "0")))) base "HEAD^"))

(defn comparison-base [event before pr-head parents]
  (if (= event "pull_request")
    (do
      (when-not (and (= 2 (count parents))
                     (re-matches #"[0-9a-f]{40}" (or pr-head ""))
                     (= pr-head (second parents)))
        (throw (ex-info "PR checkout must be the tested merge of the event head"
                        {:pr-head pr-head :parents parents})))
      (first parents))
    (base-ref before)))

(defn checkout-base []
  (let [result (execute! "checkout-parents" 30
                         ["git" "show" "-s" "--format=%P" "HEAD"])]
    (when-not (= :passed (:status result))
      (throw (ex-info "Cannot verify checkout parents" result)))
    (comparison-base (System/getenv "GITHUB_EVENT_NAME")
                     (System/getenv "CI_BASE_SHA")
                     (System/getenv "CI_PR_HEAD_SHA")
                     (str/split (str/trim (slurp (io/file output "checkout-parents.log"))) #"\s+"))))

(defn parse-raw-diff [raw]
  (if (str/blank? raw)
    []
    (let [tokens (str/split raw #"\u0000")]
      (when (odd? (count tokens))
        (throw (ex-info "Malformed raw Git diff output" {:token-count (count tokens)})))
      (mapv (fn [[header path]]
              (let [[_ old-mode new-mode _old-object _new-object status]
                    (or (re-matches #":(\d{6}) (\d{6}) ([0-9a-f]+) ([0-9a-f]+) ([A-Z])" header)
                        (throw (ex-info "Malformed raw Git diff header" {:header header :path path})))]
                {:old-mode old-mode
                 :new-mode new-mode
                 :status status
                 :path path}))
            (partition 2 tokens)))))

(defn changed-file-records [base]
  (let [result (execute! "changed-path-discovery" 30
                         ["git" "diff" "--raw" "--no-renames" "-z" base "HEAD"])]
    (when-not (= :passed (:status result))
      (throw (ex-info "Cannot determine changed files; selection failed closed" result)))
    (parse-raw-diff (slurp (io/file output "changed-path-discovery.log")))))

(defn changed-paths [base]
  (mapv :path (changed-file-records base)))

(defn changed-clojure-paths [base]
  (->> (changed-file-records base)
       (filter #(and (contains? #{"A" "M"} (:status %))
                     (or (str/ends-with? (:path %) ".clj")
                         (str/ends-with? (:path %) ".edn"))))
       (mapv :path)))

(def ^:private explanatory-doc-paths
  ;; Markdown can also be a design contract, test fixture, or pinned evidence.
  #{"README.md"
    "README-reference-archive.md"
    "docs/README.md"
    "docs/ci.md"
    "docs/compiler-checked-js-modules.md"
    "docs/compiler-compositional-scalar-mir.md"
    "docs/compiler-current-source-mir.md"
    "docs/current-roadmap.md"
    "docs/development-verification-reference.md"
    "docs/development-verification-workflow.md"})

(defn docs-only-path? [path]
  (contains? explanatory-doc-paths path))

(defn cross-cutting-path? [path]
  (and (string? path)
       (or (str/starts-with? path ".github/")
           (str/starts-with? path "tools/")
           (str/starts-with? path "bin/")
           (contains? #{"deps.edn" "deps-lock.edn" "project.clj" "build.boot"
                        "bb.edn" "shadow-cljs.edn"} path))))

;; Advance's status surface is a deliberately exact exception to the generic
;; tools/** rule.  It is eligible only for a nonempty set of regular modified
;; records; every other status, mode, path, or mixed input remains full CI.
(def advance-status-paths
  #{"tools/advance/README.md"
    "tools/advance/src/advance/main.clj"
    "tools/advance/test/advance/main_test.clj"})

(defn advance-status-only? [changes]
  (let [changes (vec changes)
        paths (mapv :path changes)]
    (and (seq changes)
         (= (count paths) (count (set paths)))
         (every? (fn [{:keys [old-mode new-mode status path]}]
                   (and (= "M" status)
                        (= "100644" old-mode)
                        (= "100644" new-mode)
                        (contains? advance-status-paths path)))
                 changes))))

;; These files are the reviewed static-lint implementation and its direct
;; configuration/control surface.  They do not own a compiler stage, but a
;; change here must still retain the static job so the affected controls and
;; changed-file lint execute.  Keep this allowlist exact: selector, workflow,
;; progress, snapshot and other tooling changes remain cross-cutting.
(def lint-tooling-paths
  #{".clj-kondo/config.edn"
    "tools/ci/lint.clj"
    "tools/ci/lint_context.clj"
    "tools/ci/lint_facade_test.clj"
    "tools/ci/lint_macro_test.clj"
    "tools/ci/lint_macros.clj"
    "tools/ci/kondo/config.edn"
    "tools/ci/kondo/hooks/c2.clj"
    "tools/ci/kondo/hooks/module_analysis.clj"})

(defn lint-tooling-path? [path]
  (contains? lint-tooling-paths path))

(defn lint-tooling-only? [paths]
  (and (seq paths) (every? lint-tooling-path? paths)))

(defn prefix-path? [path prefix]
  (and (string? path)
       (or (= path prefix)
           (and (str/ends-with? prefix "/")
                (str/starts-with? path prefix))
           (and (str/ends-with? prefix "_")
                (str/starts-with? path prefix))
           (and (not (re-find #"\.(?:clj|cljc|cljs|edn|uniform)$" prefix))
                (or (str/starts-with? path (str prefix "/"))
                    (str/starts-with? path (str prefix ".")))))))

(defn stage-owner [path]
  (some (fn [stage]
          (when (some #(prefix-path? path %) (get stage-path-prefixes stage)) stage))
        stage-order))

(defn- selection-paths [selection]
  (when (and (map? selection) (contains? #{:full :selected} (:kind selection)))
    (let [paths (or (:paths selection)
                    (some->> (:changes selection) (map :path) vec))]
      (when (and (sequential? paths)
                 (every? string? paths))
        (vec paths)))))

(defn- c7-source-change? [selection]
  (some #{c7-source-path} (selection-paths selection)))

(defn- b6-source-change? [selection]
  (some #{b6-source-path} (selection-paths selection)))

(defn- reader-plan-hash-required? [selection]
  (or (nil? selection)
      (= :full (:kind selection))
      (some (fn [path]
              (some #(prefix-path? path %) reader-plan-hash-path-prefixes))
            (selection-paths selection))))

(defn- checked-reader-required? [selection]
  (let [paths (selection-paths selection)]
    (or (nil? selection)
        (= :full (:kind selection))
        (some checked-reader-paths paths)
        (some #(str/starts-with? % "examples/reader-conditionals/") paths))))

(defn- checked-js-owner-required? [selection]
  (boolean (or (nil? selection)
               (= :full (:kind selection))
               (checked-reader-required? selection)
               (b6-source-change? selection)
               (some selector-export-paths (selection-paths selection))
               (some b6-guard-test-paths (selection-paths selection)))))

(defn- public-js-smoke-required? [selection]
  (let [paths (selection-paths selection)]
    (or (nil? selection)
        (and (= :full (:kind selection)) (empty? paths))
        (some public-js-smoke-paths paths))))

;; The historical bootstrap-input check consumes an immutable source snapshot.
;; Ordinary stage source edits cannot affect that snapshot, but the current
;; boundary code, its declaration/fixtures, or the code that launches and
;; authenticates it can.  Keep this list explicit; paths outside the known
;; stage map fail closed through `bootstrap-input-controls-required?`.
(def bootstrap-input-control-path-prefixes
  ["contracts/bootstrap-inputs.edn"
   "deps.edn"
   ".github/"
   "tools/ci/run.clj"
   "tools/ci/run_test.clj"
   "bootstrap/clojure/src/uniform/bootstrap/rebuild/"
   "bootstrap/clojure/test/uniform/bootstrap/rebuild/"
   "bootstrap/clojure/fixtures/accepted/hello.uform"
   "bootstrap/clojure/fixtures/jvm-toolchain/rejected.uform"
   "bootstrap/clojure/fixtures/accepted/profile-accepted-meta.uform"
   "bootstrap/clojure/fixtures/rejected/core-unknown-form.uform"
   "bootstrap/clojure/src/uniform/digest.clj"
   "bootstrap/clojure/src/uniform/process_supervision.clj"
   "bootstrap/clojure/test/uniform/development_test_runner.clj"])

(defn bootstrap-input-control-path? [path]
  (boolean (some #(prefix-path? path %) bootstrap-input-control-path-prefixes)))

(defn bootstrap-input-controls-required? [selection]
  (cond
    ;; Direct command construction and non-PR runs must retain the complete
    ;; bootstrap cohort, including scheduled/push/integration invocations.
    (nil? selection) true
    (= :full (:kind selection)) true
    (= :docs-only (:kind selection)) false
    (= :selected (:kind selection))
    (let [paths (or (:paths selection)
                    (:clojure-paths selection)
                    (mapv :path (:changes selection)))]
      ;; A selected result with no trustworthy paths is not evidence that the
      ;; historical boundary is unaffected.  Unknown paths likewise retain
      ;; the control instead of being silently skipped.
      (or (empty? paths)
          (some bootstrap-input-control-path? paths)
          (some #(nil? (stage-owner %)) paths)))
    ;; New selection kinds are conservative until their path contract is
    ;; explicitly understood.
    :else true))

(defn stage-closure [stage]
  (let [index (.indexOf ^java.util.List stage-order stage)]
    (if (neg? index)
      []
      (subvec (vec stage-order) index))))

(defn regular-added-or-modified? [{:keys [old-mode new-mode status]}]
  (and (contains? #{"A" "M"} status)
       (= "100644" new-mode)
       (or (and (= "M" status) (= "100644" old-mode))
           (and (= "A" status) (= "000000" old-mode)))))

(defn docs-only-record? [{:keys [path] :as change}]
  (and (docs-only-path? path) (regular-added-or-modified? change)))

(def ^:private jvm-backend-paths
  #{"bootstrap/clojure/src/uniform/backend/jvm.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00773-jvm-backend-value-source.clj"
    "bootstrap/clojure/src/uniform/bootstrap_impl/components/backends/00774-jvm-backend-stored-jar-entry.clj"
    "bootstrap/clojure/test/uniform/backend/jvm/pipeline_test.clj"})

(defn- jvm-backend-only? [changes]
  (let [paths (mapv :path changes)]
    (and (seq paths)
         (apply distinct? paths)
         (every? jvm-backend-paths paths)
         (every? regular-added-or-modified? changes))))

(defn contract-or-spec-path? [path]
  (and (string? path)
       (or (str/starts-with? path "contracts/")
           (str/starts-with? path "specs/"))))

(defn selected-modes [stages]
  (into always-pr-modes (mapcat stage-closure stages)))

;; The Seedless harness is a dedicated deterministic test workflow. Only its
;; enumerated test namespaces and input fixtures can select that workflow plus
;; ordinary static and contract checks; Seedless implementation, dependency,
;; probe, and workflow files remain cross-cutting.
(def seedless-test-paths
  #{"tools/seedless/test/fixtures/compiler-envelope-map-keys.edn"
    "tools/seedless/test/fixtures/compiler-envelope-multiple-self.edn"
    "tools/seedless/test/fixtures/compiler-envelope-mutual.edn"
    "tools/seedless/test/seedless/compiler_diagnosis_test.clj"
    "tools/seedless/test/seedless/compiler_observation_test.clj"
    "tools/seedless/test/seedless/controller_invariants_test.clj"
    "tools/seedless/test/seedless/diagnosis_recovery_test.clj"
    "tools/seedless/test/seedless/diagnosis_workflow_test.clj"
    "tools/seedless/test/seedless/main_invariants_test.clj"
    "tools/seedless/test/seedless/project_identity_test.clj"
    "tools/seedless/test/seedless/test_runner.clj"
    "tools/seedless/test/seedless/workflow_test.clj"})

(defn seedless-tests-only? [changes]
  (let [changes (vec changes)
        paths (mapv :path changes)]
    (and (seq changes)
         (= (count paths) (count (set paths)))
         (every? regular-added-or-modified? changes)
         (every? seedless-test-paths paths))))

(def ^:private stage2-module-test-order
  ["stage2-module-lexical-call"
   "stage2-module-loop-call"
   "stage2-module-transitive-call"
   "stage2-module-vector-call"
   "stage2-module-map-order"
   "stage2-module-map-call"
   "stage2-module-literal-map-key"])

;; Each consumer requires fixtures or helpers from its predecessor. Apply the
;; edges in this order to include transitive consumers of an edited namespace.
(def ^:private stage2-module-test-consumers
  [["stage2-module-map-order" "stage2-module-map-call"]
   ["stage2-module-map-call" "stage2-module-literal-map-key"]])

(def ^:private stage2-module-test-contract
  "contracts/stage0-incremental-test-dependencies.edn")

(defn- valid-stage2-module-test? [{:keys [test-id path namespace jvm-group]}]
  (and (= test-id jvm-group)
       (= namespace (symbol (str "uniform.self-hosting." test-id "-test")))
       (= path (str "bootstrap/clojure/test/uniform/self_hosting/"
                    (str/replace test-id "-" "_") "_test.clj"))))

(defn- load-stage2-module-tests []
  (try
    (with-open [reader (java.io.PushbackReader. (io/reader stage2-module-test-contract :encoding "UTF-8"))]
      (let [eof (Object.)
            catalog (edn/read {:eof eof} reader)
            ids (set stage2-module-test-order)
            entries (filterv #(contains? ids (:test-id %)) (:standalone-tests catalog))]
        (when (and (identical? eof (edn/read {:eof eof} reader))
                   (= :uniform/stage0-incremental-test-dependencies-v2 (:schema catalog))
                   (vector? (:standalone-tests catalog))
                   (= (count ids) (count entries))
                   (= ids (set (map :test-id entries)))
                   (every? valid-stage2-module-test? entries))
          (mapv (into {} (map (juxt :test-id identity)) entries) stage2-module-test-order))))
    (catch Exception _ nil)))

(defn- stage2-module-test-selection [changes]
  (when-let [catalog (load-stage2-module-tests)]
    (let [paths (into #{} (comp (filter regular-added-or-modified?) (map :path)) changes)
          changed (into #{} (comp (filter #(contains? paths (:path %))) (map :test-id)) catalog)
          affected (reduce (fn [ids [dependency consumer]]
                             (cond-> ids (contains? ids dependency) (conj consumer)))
                           changed stage2-module-test-consumers)]
      {:test-only? (and (seq changed) (= (count changes) (count changed)))
       :entries (filterv #(contains? affected (:test-id %)) catalog)})))

(defn stage-selection [changes]
  (let [changes (vec changes)
        paths (mapv :path changes)
        stage2 (stage2-module-test-selection changes)
        stages (keep stage-owner paths)
        unknown-path? (some (fn [path]
                              (and (not (docs-only-path? path))
                                   (or (nil? (stage-owner path))
                                       (str/ends-with? path ".md"))))
                            paths)
        full (fn [reason]
               (cond-> {:kind :full :reason reason :paths paths}
                 (seq (:entries stage2)) (assoc :stage2-module-tests (:entries stage2))
                 (nil? stage2) (assoc :stage2-module-test-catalog-invalid? true)))]
    (cond
      (empty? changes)
      (full :no-changes)

      (nil? stage2)
      (full :stage2-module-test-catalog-invalid)

      (some #(not (regular-added-or-modified? %)) changes)
      (full :non-regular-change)

      (some contract-or-spec-path? paths)
      (full :contract-or-spec-change)

      (seedless-tests-only? changes)
      {:kind :selected
       :reason :seedless-tests-only
       :paths paths
       :stages []
       :modes always-pr-modes}

      (:test-only? stage2)
      {:kind :selected
       :reason :stage2-module-tests-only
       :paths paths
       :stages []
       :modes (conj always-pr-modes "bootstrap")
       :stage2-module-tests (:entries stage2)}

      (advance-status-only? changes)
      {:kind :selected
       :reason :advance-status-only
       :paths paths
       :stages []
       :modes (conj always-pr-modes "bootstrap")}

      (lint-tooling-only? paths)
      {:kind :selected
       :reason :lint-tooling-only
       :paths paths
       :stages []
       :modes always-pr-modes}

      (jvm-backend-only? changes)
      {:kind :selected
       :reason :jvm-backend-only
       :paths paths
       :stages []
       :modes always-pr-modes}

      (some cross-cutting-path? paths)
      (full :cross-cutting-change)

      (or unknown-path? (seq (:entries stage2)))
      (full :unknown-or-cross-stage-path)

      :else
      {:kind :selected
       :reason :affected-stage
       :paths paths
       :stages (vec (distinct stages))
       :modes (selected-modes stages)})))

(defn docs-only-change? [event base changes]
  (and (= "pull_request" event)
       (re-matches #"[0-9a-f]{40}" (or base ""))
       (seq changes)
       (every? docs-only-record? changes)))

(defn pull-request-selection []
  (if (not= "pull_request" (System/getenv "GITHUB_EVENT_NAME"))
    {:kind :full :reason :non-pull-request}
    (let [base (checkout-base)]
      (try
        (let [changes (changed-file-records base)
              paths (mapv :path changes)
              clojure-paths (->> changes
                                 (filter #(and (contains? #{"A" "M"} (:status %))
                                               (or (str/ends-with? (:path %) ".clj")
                                                   (str/ends-with? (:path %) ".edn"))))
                                 (mapv :path))
              docs-only? (docs-only-change? "pull_request" base changes)]
          (merge (if docs-only?
                   {:kind :docs-only
                    :reason :known-documentation-only
                    :modes always-pr-modes}
                   (stage-selection changes))
                 {:base base
                  :changes changes
                  :paths paths
                  :clojure-paths clojure-paths}))
        (catch Exception error
          ;; A missing or malformed diff must not silently narrow the matrix.
          ;; Keep the verified base and run every mode; changed-file lint is
          ;; intentionally omitted because its input was not trustworthy.
          {:kind :full
           :reason :path-discovery-failed
           :base base
           :changes []
           :paths []
           :clojure-paths []
           :selection-error (str error)})))))

(defn skip-for-docs-only? [mode selection]
  (and (contains? semantic-modes mode)
       (= :docs-only (:kind selection))
       (not (contains? #{"static" "contracts"} mode))))

(defn skip-for-stage-selection? [mode selection]
  (let [logical-mode (if (contains? resolution-modes mode)
                       "resolution"
                       mode)]
    (and (= :selected (:kind selection))
         (contains? semantic-modes mode)
         (not (contains? (:modes selection) logical-mode)))))

(defn selection-error-result [mode selection]
  (cond
    (and (= "static" mode) (:selection-error selection))
    {:id "static-selection-discovery"
     :status :failed
     :reason :path-discovery-failed
     :selection-error (:selection-error selection)}

    (and (= "bootstrap" mode) (:stage2-module-test-catalog-invalid? selection))
    {:id "stage2-module-test-catalog"
     :status :failed
     :reason :missing-or-malformed-catalog
     :path stage2-module-test-contract}))

(defn public-conformance-command []
  ["public-release-subset" 900
   (command "2g" "-X:dev-test" "ci.public-release-subset/run!")])

(defn- document-commands []
  [(script "docs" "tools/validate_uniform_docs.clj")
   (script "roadmap" "tools/validate_full_language_roadmap.clj")
   (script "roadmap-negative-controls" "tools/validate_full_language_roadmap.clj" "--self-test")])

(defn- language-boundary-command []
  ["language-boundary" 90
   (command "512m" "-M:test" "--namespace"
            "uniform.self-hosting.sh01-language-boundary-test")])

(defn- stage2-module-test-command [{:keys [namespace jvm-group]}]
  [jvm-group 2700 (command "2g" "-M:dev-test" "--progress" "--namespace" (str namespace))])

(defn- jvm-backend-regression-command []
  ["jvm-backend-regression" 180
   (command "2g" "-M:dev-test" "--progress"
            "--namespace" "uniform.backend.jvm.pipeline-test")])

(defn contract-commands []
  (into (document-commands)
        [(script "dependency-controls" "tools/acceptance_dependencies_test.clj")
         ["tooling-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.tooling.pipeline-test")]
         ["ownership-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.ownership.pipeline-test")]
         ["wasm-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.backend.wasm.pipeline-test")]
         ["c-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.backend.c.pipeline-test")]
         ["runtime-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.runtime.pipeline-test")]
         ["effects-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.effects.pipeline-test")]
         ["types-native-validation" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.types.pipeline-test")]
         ["c7-collection-call-inference-kernels" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.self-hosting.sh08-collection-call-inference-kernel-test")]
         ["c7-normal-return-inference-kernels" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.self-hosting.sh08-normal-return-inference-kernel-test")]
         ["c7-set-equality-routing" 180
          (command "2g" "-M:dev-test" "--progress" "--namespace" "uniform.self-hosting.sh08-set-equality-routing-test")]]))

(defn platform-leaf-catalog [platform catalog]
  (when-not (#{"portable" "darwin"} platform)
    (throw (ex-info "Unknown leaf platform" {:platform platform})))
  (filterv #(= (= platform "darwin") (= "darwin-publication" (:id %))) catalog))

(defn leaf-namespace-path [namespace-symbol]
  (let [relative (str (-> (str namespace-symbol)
                          (str/replace "." "/")
                          (str/replace "-" "_")) ".clj")
        candidates [(str "bootstrap/clojure/src/" relative)
                    (str "bootstrap/clojure/test/" relative)]]
    (or (some #(when (.isFile (io/file %)) %) candidates)
        (throw (ex-info "Leaf namespace has no project source file"
                        {:namespace namespace-symbol
                         :candidates candidates})))))

(def leaf-dynamic-dependency-symbols
  '#{require clojure.core/require use clojure.core/use
     load clojure.core/load
     load-file clojure.core/load-file load-string clojure.core/load-string
     requiring-resolve clojure.core/requiring-resolve
     resolve clojure.core/resolve})

(defn leaf-dynamic-dependency-form? [form]
  (or (and (symbol? form) (contains? leaf-dynamic-dependency-symbols form))
      (and (coll? form) (some leaf-dynamic-dependency-form? form))))

(defn leaf-source-forms [path]
  (binding [*read-eval* false]
    (let [eof (Object.)]
      (with-open [reader (java.io.PushbackReader. (io/reader path))]
        (loop [forms []]
          (let [form (read {:eof eof} reader)]
            (if (identical? eof form)
              forms
              (recur (conj forms form)))))))))

(def ^:dynamic *leaf-source-forms-cache* nil)

(defn- leaf-cached-source-forms [path]
  (if (nil? *leaf-source-forms-cache*)
    (leaf-source-forms path)
    (if (contains? @*leaf-source-forms-cache* path)
      (get @*leaf-source-forms-cache* path)
      (let [forms (leaf-source-forms path)]
        (swap! *leaf-source-forms-cache* assoc path forms)
        forms))))

(defn leaf-valid-reference-target? [value]
  (or (= :all value)
      (and (vector? value) (every? symbol? value))))

(defn leaf-valid-rename-map? [value]
  (and (map? value)
       (every? (fn [[from to]] (and (symbol? from) (symbol? to))) value)))

(defn leaf-validate-require-options! [spec clause]
  (loop [options (seq (rest spec))]
    (when options
      (let [option (first options)
            value (second options)]
        (when-not (and (keyword? option) (next options))
          (throw (ex-info "Unsupported leaf require option syntax"
                          {:spec spec :clause clause})))
        (when-not (case option
                    :as (symbol? value)
                    :as-alias (symbol? value)
                    :refer (leaf-valid-reference-target? value)
                    :refer-macros (leaf-valid-reference-target? value)
                    :rename (leaf-valid-rename-map? value)
                    :include-macros (boolean? value)
                    false)
          (throw (ex-info "Unsupported leaf require option"
                          {:option option :value value :spec spec :clause clause})))
        (recur (nnext options))))))

(defn leaf-required-namespaces [form]
  (when-not (and (seq? form) (= 'ns (first form)))
    (throw (ex-info "Leaf namespace source must begin with ns" {:form form})))
  (mapcat (fn [clause]
            (if-not (seq? clause)
              []
              (case (first clause)
                :require
                (mapcat (fn [spec]
                          (let [dependency (cond
                                             (symbol? spec) spec
                                             (vector? spec)
                                             (do
                                               (leaf-validate-require-options! spec clause)
                                               (first spec))
                                             :else nil)]
                            (when-not (symbol? dependency)
                              (throw (ex-info "Unsupported leaf require specification"
                                              {:spec spec :clause clause})))
                            (when (and (= 'clojure.core dependency)
                                       (vector? spec)
                                       (seq (rest spec)))
                              (throw (ex-info "Unsupported clojure.core loader alias or rename"
                                              {:spec spec :clause clause})))
                            (if (str/starts-with? (str dependency) "uniform.")
                              [dependency]
                              [])))
                        (rest clause))

                :use
                (throw (ex-info "Leaf namespace uses unsupported :use dependencies"
                                {:clause clause}))

                :import []
                :refer-clojure
                (do
                  (when (some #{:rename} (rest clause))
                    (throw (ex-info "Unsupported clojure.core loader alias or rename"
                                    {:clause clause})))
                  [])
                :gen-class []

                (throw (ex-info "Unsupported leaf namespace clause"
                                {:clause clause})))))
          (drop 2 form)))

(defn leaf-require-closure [entry]
  (loop [pending [(:namespace entry)]
         paths (set (keep identity [(:source-path entry) (:test-path entry)]))
         visited #{}]
    (if-let [namespace-symbol (peek pending)]
      (let [path (leaf-namespace-path namespace-symbol)]
        (if (contains? visited path)
          (recur (pop pending) paths visited)
          (let [forms (leaf-cached-source-forms path)
                form (first forms)]
            (when-not (and (seq? form) (= 'ns (first form)))
              (throw (ex-info "Leaf namespace source must begin with ns"
                              {:namespace namespace-symbol :path path})))
            (when (some leaf-dynamic-dependency-form? (rest forms))
              (throw (ex-info "Leaf namespace has dynamic dependency loading"
                              {:namespace namespace-symbol :path path})))
            (recur (into (pop pending) (leaf-required-namespaces form))
                   (conj paths path)
                   (conj visited path)))))
      paths)))

(defn- catalog-leaf-selection [catalog changes]
  (let [changes (vec changes)
        paths (mapv :path changes)
        stage2 (stage2-module-test-selection changes)]
    (cond
      (empty? changes)
      {:kind :full :reason :no-changes :paths paths :entries catalog}

      (some #(not (regular-added-or-modified? %)) changes)
      {:kind :full :reason :non-regular-change :paths paths :entries catalog}

      (some contract-or-spec-path? paths)
      {:kind :full :reason :contract-or-spec-change :paths paths :entries catalog}

      (nil? stage2)
      {:kind :full :reason :stage2-module-test-catalog-invalid :paths paths :entries catalog}

      (lint-tooling-only? paths)
      {:kind :selected :reason :lint-tooling-only :paths paths :entries []}

      (jvm-backend-only? changes)
      {:kind :selected :reason :jvm-backend-only :paths paths :entries []}

      (:test-only? stage2)
      {:kind :selected :reason :stage2-module-tests-only :paths paths :entries []}

      (some cross-cutting-path? paths)
      {:kind :full :reason :cross-cutting-change :paths paths :entries catalog}

      (seq (:entries stage2))
      {:kind :full :reason :unknown-or-unowned-leaf-path :paths paths :entries catalog}

      (every? docs-only-record? changes)
      {:kind :docs-only :reason :known-documentation-only :paths paths :entries []}

      :else
      (try
        ;; The cache is deliberately fresh for each selection. It shares parsed
        ;; source forms across catalog closures without retaining source state
        ;; between CI invocations.
        (binding [*leaf-source-forms-cache* (atom {})]
          (let [closures (mapv (fn [entry]
                                 {:entry entry :paths (leaf-require-closure entry)}) catalog)
                closure-paths (into #{} (mapcat :paths closures))
                unknown-path? (some (fn [{:keys [path]}]
                                      (and (not (docs-only-path? path))
                                           (not (contains? closure-paths path))
                                           (not (contains? leaf-stage-consumer-paths path))))
                                    changes)]
            (if unknown-path?
              {:kind :full
               :reason :unknown-or-unowned-leaf-path
               :paths paths
               :entries catalog}
              (let [matching-ids (->> closures
                                      (filter #(some (set paths) (:paths %)))
                                      (map (comp :id :entry))
                                      set)]
                {:kind :selected
                 :reason :affected-leaf
                 :paths paths
                 :entries (filterv #(contains? matching-ids (:id %)) catalog)}))))
        (catch Exception error
          {:kind :full
           :reason :leaf-closure-failed
           :paths paths
           :selection-error (str error)
           :entries catalog})))))

(defn leaf-selection-for-changes [platform catalog changes]
  (update (catalog-leaf-selection catalog changes) :entries #(platform-leaf-catalog platform %)))

(defn leaf-selection
  ([platform catalog]
   (platform-leaf-catalog platform catalog))
  ([platform catalog changes]
   (:entries (leaf-selection-for-changes platform catalog changes))))

(defn load-leaf-catalog []
  (binding [*command-line-args* nil]
    (load-file "bootstrap/clojure/test/uniform/bootstrap_free_leaf_test_runner.clj"))
  (var-get (requiring-resolve 'uniform.bootstrap-free-leaf-test-runner/catalog)))

(defn- scheduled-leaf-modes [selection]
  (cond
    (or (= :docs-only (:kind selection))
        (contains? #{:jvm-backend-only :lint-tooling-only :seedless-tests-only :stage2-module-tests-only}
                   (:reason selection)))
    #{}

    (seq (:changes selection))
    (let [{:keys [kind entries]} (catalog-leaf-selection (load-leaf-catalog) (:changes selection))]
      (if (= :selected kind)
        (into #{} (keep #(when (seq (platform-leaf-catalog % entries)) (str "leaves-" %)))
              ["portable" "darwin"])
        leaf-modes))

    :else leaf-modes))

(defn selection-output-lines [selection]
  (let [selection (if (or (= :docs-only (:kind selection))
                          (and (= :selected (:kind selection))
                               (set? (:modes selection))
                               (every? (:modes selection) always-pr-modes))
                          (= :full (:kind selection)))
                    selection
                    {:kind :full})
        modes (case (:kind selection)
                :docs-only always-pr-modes
                :selected (:modes selection)
                semantic-modes)
        modes (cond-> (into modes (scheduled-leaf-modes selection))
                (and (not= :docs-only (:kind selection))
                     (not (contains? #{:jvm-backend-only :stage2-module-tests-only} (:reason selection))))
                (conj "darwin-unsupported"))]
    (into (mapv #(str % "=" (contains? modes %))
                ["static" "contracts" "bootstrap" "macro" "resolution"
                 "checked-core-runtime" "leaves-portable" "leaves-darwin" "darwin-unsupported"])
          [(str "static-tools-required=" (not= :docs-only (:kind selection)))
           (str "checked-js-owner-required=" (checked-js-owner-required? selection))
           (str "stage2-module-tests-required="
                (boolean (or (:selection-error selection) (seq (:stage2-module-tests selection)))))
           "selection-valid=true"])))

(defn select! []
  (let [selection (pull-request-selection)
        outputs (selection-output-lines selection)]
    (when-let [path (System/getenv "GITHUB_OUTPUT")]
      (spit path (str (str/join "\n" outputs) "\n") :append true))
    (println "CI selection" (pr-str (select-keys selection [:kind :reason :base :paths])))
    (println "CI scheduling outputs" (str/join " " outputs))
    0))

(defn leaf-command
  ([platform] (leaf-command platform nil))
  ([platform selection]
   (let [result (or (:leaf-selection selection)
                    (let [catalog (load-leaf-catalog)]
                      (if (contains? selection :changes)
                        (leaf-selection-for-changes platform catalog (:changes selection))
                        {:kind :full :reason :non-pull-request
                         :entries (platform-leaf-catalog platform catalog)})))
         selected (:entries result)]
     (when (empty? selected)
       (throw (ex-info "Empty platform leaf selection" {:platform platform :result result})))
     (apply command "512m" "-M:leaf-test"
            (mapcat (fn [entry] ["--namespace" (str (:namespace entry))]) selected)))))

(def static-control-dependencies
  "Exact inputs of the static controls that can be narrowed in PR selection.

  The selector's `:lint-tooling-only` reason is backed by the same reviewed
  allowlist. Stage-owned compiler paths and the enumerated JVM backend paths
  use changed-file lint."
  {:clojure-lint #{".clj-kondo/config.edn"
                   "tools/ci/lint.clj"
                   "tools/ci/lint_context.clj"
                   "tools/ci/lint_facade_test.clj"
                   "tools/ci/lint_macro_test.clj"
                   "tools/ci/lint_macros.clj"
                   "tools/ci/kondo/hooks/c2.clj"
                   "tools/ci/kondo/hooks/module_analysis.clj"}
   :clojure-format #{"tools/ci/lint.clj"
                     "tools/ci/lint_context.clj"
                     "tools/ci/lint_facade_test.clj"
                     "tools/ci/lint_macro_test.clj"
                     "tools/ci/lint_macros.clj"
                     "tools/ci/kondo/hooks/c2.clj"
                     "tools/ci/kondo/hooks/module_analysis.clj"}
   :harness-controls #{".clj-kondo/config.edn"
                       "tools/ci/lint.clj"
                       "tools/ci/lint_context.clj"
                       "tools/ci/lint_macros.clj"}
   :macro-context-controls #{"tools/ci/lint.clj"
                             "tools/ci/lint_context.clj"
                             "tools/ci/lint_macro_test.clj"
                             "tools/ci/lint_macros.clj"
                             ".clj-kondo/config.edn"
                             "tools/ci/kondo/config.edn"
                             "tools/ci/kondo/hooks/c2.clj"
                             "tools/ci/kondo/hooks/module_analysis.clj"}
   :facade-context-controls #{"tools/ci/lint.clj"
                              "tools/ci/lint_context.clj"
                              "tools/ci/lint_facade_test.clj"
                              "tools/ci/lint_macros.clj"
                              ".clj-kondo/config.edn"
                              "tools/ci/kondo/config.edn"
                              "tools/ci/kondo/hooks/c2.clj"
                              "tools/ci/kondo/hooks/module_analysis.clj"}})

(def static-control-selector-paths
  "The exact lint-tooling paths accepted by the shared selector contract."
  (into #{} (mapcat val static-control-dependencies)))

(defn- selected-static-paths
  "Return paths only for a complete, known selected map.

  `nil`, full selections, docs-only selections, missing paths, malformed paths,
  and unknown paths intentionally return nil.  The caller interprets nil as a
  request for the complete static control suite."
  [selection]
  (when (and (map? selection)
             (= :selected (:kind selection))
             (not (:selection-error selection)))
    (let [paths (if (contains? selection :paths)
                  (:paths selection)
                  (:clojure-paths selection))]
      (when (and (sequential? paths)
                 (seq paths)
                 (every? string? paths)
                 (case (:reason selection)
                   :lint-tooling-only (every? static-control-selector-paths paths)
                   :jvm-backend-only (every? jvm-backend-paths paths)
                   :stage2-module-tests-only
                   (every? (set (map :path (:stage2-module-tests selection))) paths)
                   (every? #(some? (stage-owner %)) paths)))
        (vec paths)))))

(defn- static-control-required?
  "Whether one static command is needed for the supplied existing selection.

  Only a known :selected map is narrowed.  Every other selection shape is
  intentionally complete, preserving scheduled/push/broad runs and malformed
  or unknown selector data."
  [control selection]
  (if-let [paths (selected-static-paths selection)]
    (some #(contains? (get static-control-dependencies control #{}) %) paths)
    true))

(declare commands-for-selection)

(defn commands [mode]
  (commands-for-selection mode nil))

(defn commands-for-selection [mode selection]
  (case mode
    "static" (let [base (or (:base selection) (checkout-base))
                   paths (if (contains? selection :clojure-paths)
                           (:clojure-paths selection)
                           (if (contains? selection :paths)
                             (let [selected (:paths selection)]
                               (if (sequential? selected)
                                 (filterv #(and (string? %)
                                                (or (str/ends-with? % ".clj")
                                                    (str/ends-with? % ".edn")))
                                          selected)
                                 []))
                             (changed-clojure-paths base)))]
               (concat (cond-> [["whitespace" 30 ["git" "diff" "--check" base "HEAD"]]]
                         (static-control-required? :workflow-lint selection)
                         (conj ["workflow-lint" 30 ["actionlint" "-color"]])
                         (static-control-required? :clojure-lint selection)
                         (conj ["clojure-lint" 60 ["clj-kondo" "--lint" "tools/ci"]])
                         (static-control-required? :clojure-format selection)
                         (conj ["clojure-format" 60 ["cljfmt" "check" "tools/ci"]])
                         (static-control-required? :harness-controls selection)
                         (conj ["harness-controls" 60 (command "256m" "-M" "tools/ci/run_test.clj")])
                         (static-control-required? :project-scope-runner-controls selection)
                         (conj ["project-scope-runner-controls" 120
                                (command "1g" "-M:dev-test"
                                         "--namespace" "uniform.project-tests.test-scope-runner-test"
                                         "--fail-fast")])
                         (static-control-required? :progress-controls selection)
                         (conj ["progress-controls" 60 (command "128m" "-M" "tools/ci/progress_test.clj")])
                         (static-control-required? :macro-context-controls selection)
                         (conj ["macro-context-controls" 60 (command "256m" "-M" "tools/ci/lint_macro_test.clj")])
                         (static-control-required? :facade-context-controls selection)
                         (conj ["facade-context-controls" 60 (command "256m" "-M" "tools/ci/lint_facade_test.clj")]))
                       (when (some #{"tools/ci/snapshot.clj" "tools/ci/snapshot_test.clj"} paths)
                         [["snapshot-controls" 120
                           (command "256m" "-M" "tools/ci/snapshot_test.clj")]])
                       (when (seq paths)
                         [["changed-clojure-lint" 120
                           (apply command "256m" "-M" "tools/ci/lint.clj" base paths)]])))
    "contracts" (case (:kind selection)
                  :docs-only (document-commands)
                  :selected (if (= :jvm-backend-only (:reason selection))
                              [(language-boundary-command)
                               (jvm-backend-regression-command)]
                              (contract-commands))
                  (conj (contract-commands) (jvm-backend-regression-command)))
    "public-release" [(public-conformance-command)]
    "bootstrap"
    (let [stage2-only? (= :stage2-module-tests-only (:reason selection))]
      (cond-> [["cold-bootstrap-load" 120
                (command "1g" "-M" "-e"
                         "(assert (nil? (find-ns 'uniform.bootstrap))) (require 'uniform.bootstrap) (println :cold-bootstrap-loaded)")]]
        (not stage2-only?)
        (into [["reader-regression" 120
                (command "1g" "-M:dev-test"
                         "--namespace" "uniform.reader.artifact-test"
                         "--namespace" "uniform.reader.tokenizer-test"
                         "--namespace" "uniform.reader.forms-test"
                         "--namespace" "uniform.reader.literals-test"
                         "--namespace" "uniform.reader.legacy-parser-test"
                         "--namespace" "uniform.source-span-test"
                         "--namespace" "uniform.reader-primitives-test"
                         "--namespace" "uniform.c3-reader-expansions-test"
                         "--namespace" "uniform.cli.launcher-test"
                         "--namespace" "uniform.self-hosting.seed-readable-printer-test"
                         "--namespace" "uniform.reader.selectors-test"
                         "--namespace" "uniform.reader.conditionals-test"
                         "--namespace" "uniform.reader.projection-test"
                         "--namespace" "uniform.reader.portable-api-test"
                         "--namespace" "uniform.reader.hosted-build-test"
                         "--namespace" "uniform.reader.compiler-source-test"
                         "--namespace" "uniform.cli.destination-test"
                         "--namespace" "uniform.tooling.reader-conditionals-test")]
               ["compiler-controls" 240
                (command "2g" "-M:dev-test"
                         "--namespace" "uniform.compiler-probe-test"
                         "--namespace" "uniform.formal.replay-test"
                         "--namespace" "uniform.stage2-plan-compiler-test")]
               ["syntax-regression" 600
                (command "2g" "-M:dev-test"
                         "--namespace" "uniform.syntax.pipeline-test"
                         "--namespace" "uniform.syntax.owner-calls-test"
                         "--namespace" "uniform.bootstrap-compatibility.c3-test"
                         "--namespace" "uniform.reader.inspection-test"
                         "--namespace" "uniform.self-hosting.sh04-fresh-c2-construction-test"
                         "--namespace" "uniform.self-hosting.sh04-form-index-test"
                         "--namespace" "uniform.self-hosting.sh04-literal-index-test")]])
        (and (not stage2-only?) (reader-plan-hash-required? selection))
        (conj ["reader-plan-hash-regression" 120
               (command "2g" "-M:dev-test"
                        "--namespace" "uniform.self-hosting.sh03-reader-adapter-test"
                        "--exact" "uniform.self-hosting.sh03-reader-adapter-test/sh03-current-reader-plan-checks-keep-historical-priority"
                        "--fail-fast")])
        (and (not stage2-only?) (bootstrap-input-controls-required? selection))
        (conj ["bootstrap-input-controls" 600
               (command "2g" "-M:dev-test"
                        "--namespace" "uniform.bootstrap.rebuild.inputs-test"
                        "--namespace" "uniform.bootstrap.rebuild.component-test")])
        true
        (into [(language-boundary-command)
               ["catalog-controls" 120
                (command "512m" "-M:test" "--namespace"
                         "uniform.self-hosting.sh01-stage0-leaf-test-runner-test")]
               ["ownership-inventory" 90
                (command "512m" "-M:test" "--namespace"
                         "uniform.self-hosting.sh01-ownership-test")]])
        true
        (into (map stage2-module-test-command) (:stage2-module-tests selection))))
    "macro" [["macro-pipeline-cohort" 900
              (command "2g" "-M:dev-test"
                       "--progress"
                       "--namespace" "uniform.macro.pipeline-test"
                       "--namespace" "uniform.macro.native-reports-test"
                       "--namespace" "uniform.macro.owner-calls-test"
                       "--regex" macro-pipeline-cohort-regex)]
             ["macro-receipt-controls" 900
              (apply command "2g" "-M:dev-test"
                     "--progress"
                     "--namespace" "uniform.macro.pipeline-test"
                     (mapcat #(vector "--exact" %) macro-receipt-test-vars))]
             ["macro-bootstrap-compatibility" 900
              (command "2g" "-M:dev-test"
                       "--progress"
                       "--namespace" "uniform.bootstrap-compatibility.c4-test")]]
    "resolution" [["resolution-regression" 900
                   (command "2g" "-M:dev-test"
                            "--progress"
                            "--namespace" "uniform.resolution.pipeline-test"
                            "--namespace" "uniform.self-hosting.sh06-unmetered-resolution-test"
                            "--namespace" "uniform.self-hosting.sh06-invocation-selection-test")]]
    "resolution-pipeline" [["resolution-pipeline" 600
                            (command "2g" "-M:dev-test"
                                     "--progress"
                                     "--namespace" "uniform.resolution.pipeline-test"
                                     "--regex" resolution-pipeline-cohort-regex)]
                           ["resolution-pipeline-fresh-replay" 600
                            (command "2g" "-M:dev-test"
                                     "--progress"
                                     "--namespace" "uniform.resolution.pipeline-test"
                                     "--exact" resolution-pipeline-final-test)]]
    "resolution-unmetered" [["resolution-unmetered" 600
                             (command "2g" "-M:dev-test"
                                      "--progress"
                                      "--namespace" "uniform.self-hosting.sh06-unmetered-resolution-test")]]
    "resolution-invocation-selection" [["resolution-invocation-selection" 600
                                        (command "2g" "-M:dev-test"
                                                 "--progress"
                                                 "--namespace" "uniform.self-hosting.sh06-invocation-selection-test")]]
    "checked-core-runtime"
    (let [base [["checked-core-runtime-regression" 180
                 (command "2g" "-M:dev-test"
                          "--namespace" "uniform.checked-core.pipeline-test")]
                ["checked-core-current-binding-regression" 180
                 (command "2g" "-M:dev-test"
                          "--namespace" "uniform.self-hosting.sh07-var-reference-test"
                          "--prefix" "sh07-current-binding"
                          "--exact" "sh07-b5-qualified-var-development-kernel")]
                ["checked-core-projection-kernel-regression" 180
                 (command "2g" "-M:dev-test"
                          "--namespace" "uniform.self-hosting.sh07-mutation-test"
                          "--exact" "sh07-character-source-occurrence-development-kernel"
                          "--exact" "sh07-map-source-order-development-kernel"
                          "--exact" "sh07-map-quoted-duplicate-source-development-kernel")]
                ["mir-native-validation" 180
                 (command "2g" "-M:dev-test"
                          "--progress" "--namespace" "uniform.mir.pipeline-test")]]
          base (cond-> base
                 (checked-js-owner-required? selection)
                 (conj ["checked-js-b6-owner-regression" 900
                        (command "2g" "-M:dev-test"
                                 "--namespace" "uniform.backend.js-checked-mir-test"
                                 "--namespace" "uniform.backend.js-checked-guard-test"
                                 "--namespace" "uniform.compiler.checked-targets-test"
                                 "--exact" "uniform.backend.js-checked-mir-test/canonical-selector-has-one-live-checked-js-handoff"
                                 "--exact" "uniform.backend.js-checked-mir-test/canonical-selector-map-uses-utf8-spans-and-utf16-positions"
                                 "--exact" "uniform.compiler.checked-targets-test/checked-target-grammar-is-closed-and-separate"
                                 "--exact" "uniform.compiler.checked-targets-test/checked-target-refusals-before-compilation"
                                 "--exact" "uniform.compiler.checked-targets-test/target-artifact-uc01-carriers"
                                 "--exact" "uniform.compiler.checked-targets-test/checked-target-publication-is-atomic-on-late-refusal"
                                 "--exact" "uniform.compiler.checked-targets-test/silicon-images-require-the-selected-request-calendar-and-fresh-replay"
                                 "--exact" "scalar-module-target-execution"
                                 "--exact" "scalar-module-composed-and-shadowed-call"
                                 "--exact" "scalar-module-discovery-and-explicit-policy-ordering"
                                 "--exact" "scalar-module-rejects-unsupported-source-extension"
                                 "--exact" "uniform.backend.js-checked-mir-test/checked-add-requires-original-guard"
                                 "--exact" "uniform.backend.js-checked-guard-test/checked-add-requires-original-guard"
                                 "--progress")]))]
      (cond-> base
        (or (nil? selection) (= :full (:kind selection))
            (some selector-export-paths (selection-paths selection)))
        (conj ["checked-core-export" 900
               (command "2g" "-M:dev-test" "--progress"
                        "--namespace" "uniform.compiler.checked-core-application-test"
                        "--namespace" "uniform.compiler.checked-core-binding-report-test"
                        "--namespace" "uniform.compiler.checked-core-export-test"
                        "--namespace" "uniform.compiler.checked-core-identity-test"
                        "--namespace" "uniform.compiler.scalar-source-test")])
        (checked-reader-required? selection)
        (conj ["checked-reader-build" 2100
               (command "2g" "-M:dev-test" "--progress"
                        "--namespace" "uniform.reader.checked-build-test")]
              ["runtime-reader-build" 2100
               (command "2g" "-M:dev-test" "--progress"
                        "--namespace" "uniform.reader.runtime-artifacts-test")]
              ["runtime-reader-js-build" 2100
               (command "2g" "-M:dev-test" "--progress"
                        "--namespace" "uniform.reader.runtime-js-test")])
        (public-js-smoke-required? selection)
        (conj ["public-js-compiler-smoke" 900
               (command "1g" "-M:dev-test"
                        "--namespace" "uniform.compiler.public-js-smoke-test"
                        "--exact" "public-js-compiler-smoke"
                        "--exact" "public-js-stale-jar")])
        (c7-source-change? selection)
        (conj ["c7-uniform-source-consumers" 1800
               (apply command "2g" "-M:dev-test"
                      "--progress"
                      "--namespace" "uniform.self-hosting.sh08-function-call-type-test"
                      (mapcat #(vector "--exact" %)
                              ["sh08-function-arity-current-source-composition"
                               "sh08-function-argument-type-current-source-composition"]))])
        (b6-source-change? selection)
        (conj ["b6-uniform-source-check" 180
               (command "2g" "-M:dev-test"
                        "--namespace" "uniform.bootstrap-test"
                        "--exact" "public-check-accepts-uniform-authored-b6-javascript-typescript-backend-design")])))
    "leaves-portable" [["fresh-portable-leaf-catalog" 900 (leaf-command "portable" selection)]]
    "darwin-probe" [["darwin-host" 15 ["sw_vers"]]
                    ["darwin-kernel" 15 ["uname" "-a"]]
                    ["darwin-build" 15 ["sysctl" "kern.version" "kern.osversion"]]
                    ["darwin-sdk" 15 ["xcrun" "--show-sdk-version"]]
                    ["darwin-abi" 30 (command "256m" "-J--enable-native-access=ALL-UNNAMED"
                                              "-M" "tools/ci/darwin_probe.clj")]]
    "darwin-unsupported" [["darwin-host" 15 ["sw_vers"]]
                          ["darwin-kernel" 15 ["uname" "-a"]]
                          ["darwin-build" 15 ["sysctl" "kern.version" "kern.osversion"]]
                          ["darwin-sdk" 15 ["xcrun" "--show-sdk-version"]]
                          ["darwin-unsupported-refusal" 30
                           (command "256m" "-J--enable-native-access=ALL-UNNAMED"
                                    "-M" "tools/ci/darwin_unsupported_test.clj")]]
    "leaves-darwin" [["fresh-darwin-leaf-catalog" 180 (leaf-command "darwin" selection)]]
    (throw (ex-info "Unknown CI mode" {:mode mode}))))

(defn docs-only-static-commands [selection]
  [["whitespace" 30 ["git" "diff" "--check" (:base selection) "HEAD"]]])

(defn leaf-mode? [mode]
  (contains? leaf-modes mode))

(defn leaf-platform-for-mode [mode]
  (case mode
    "leaves-portable" "portable"
    "leaves-darwin" "darwin"
    nil))

(defn leaf-selection-for-mode [mode selection]
  (when-let [platform (leaf-platform-for-mode mode)]
    (let [catalog (load-leaf-catalog)]
      (if (contains? selection :changes)
        (leaf-selection-for-changes platform catalog (:changes selection))
        {:kind :full
         :reason :non-pull-request
         :entries (platform-leaf-catalog platform catalog)}))))

(defn execution-selection [selection force-full?]
  (if (and force-full? (not= :non-pull-request (:reason selection)))
    ;; Keep verified changed-file lint and additive test commands. Dropping
    ;; narrowing inputs forces the full platform catalog and owner checks.
    (assoc (select-keys selection [:base :clojure-paths :selection-error
                                   :stage2-module-tests :stage2-module-test-catalog-invalid?])
           :kind :full :reason :shared-selection-unavailable)
    selection))

(defn run-mode! [mode]
  (let [selection (if (or (contains? semantic-modes mode) (leaf-mode? mode))
                    (execution-selection (pull-request-selection)
                                         (= "true" (System/getenv "CI_FORCE_FULL")))
                    {:kind :full :reason :non-semantic-mode})
        skipped? (skip-for-docs-only? mode selection)
        stage-skipped? (skip-for-stage-selection? mode selection)
        docs-only? (= :docs-only (:kind selection))
        leaf-selection (leaf-selection-for-mode mode selection)
        leaf-skipped? (and leaf-selection
                           (or docs-only?
                               (and (= :selected (:kind leaf-selection))
                                    (empty? (:entries leaf-selection)))))
        selection-error (selection-error-result mode selection)
        command-selection (cond-> selection
                            leaf-selection (assoc :leaf-selection leaf-selection))
        results (cond-> (cond
                          (or skipped? stage-skipped? leaf-skipped?)
                          [{:id (str mode (cond
                                            skipped? "-docs-only-skip"
                                            stage-skipped? "-unaffected-skip"
                                            :else "-unaffected-leaf-skip"))
                            :status :skipped
                            :reason (cond
                                      skipped? :docs-only-pr
                                      stage-skipped? :unaffected-stage
                                      :else :unaffected-leaf)
                            :selection (:kind selection)}]
                          (and docs-only? (= "static" mode))
                          (mapv #(apply execute! %) (docs-only-static-commands selection))
                          :else (mapv #(apply execute! %)
                                      (commands-for-selection mode command-selection)))
                  selection-error (conj selection-error))
        summary (if (= :full (:kind selection))
                  results
                  {:mode mode :selection selection :results results})]
    (spit (io/file output (str mode "-summary.edn")) (str (pr-str summary) "\n"))
    (when skipped?
      (println "CI mode" mode "skipped for known documentation-only PR"))
    (when (and docs-only? (= "static" mode))
      (println "CI mode static ran the docs-only whitespace check"))
    (if (every? #(contains? #{:passed :skipped} (:status %)) results) 0 1)))

(defn run! [mode]
  (if (= "select" mode)
    (select!)
    (run-mode! mode)))

(when (seq *command-line-args*)
  (System/exit (run! (first *command-line-args*))))
