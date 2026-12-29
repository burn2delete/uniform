(ns uniform.macro.pipeline-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.development-test-runner :as development]
            [uniform.digest :as digest]
            [uniform.macro-run-storage :as macro-run-storage]
            [uniform.reader.identity-expectations :as expected]
            [uniform.macro :as macro]))

(defn- operations [] ((ns-resolve 'uniform.bootstrap 'macro-stage-operations)))
(defn- with-macro-operation [source-path source-mode ops thunk]
  ((deref (ns-resolve 'uniform.macro 'with-macro-operation))
   source-path source-mode ops thunk))
(defn- caught [operation]
  (try (operation) nil (catch clojure.lang.ExceptionInfo error error)))
(defn- fixture-path
  ([extension] (fixture-path extension "defn-basic"))
  ([extension basename]
   (.getCanonicalPath (io/file (str "bootstrap/clojure/fixtures/self-hosting/sh-05/accepted/" basename extension)))))
(defn- context
  ([extension] (context extension "defn-basic"))
  ([extension basename]
  (let [source (fixture-path extension basename)
        reader (.getCanonicalPath (io/file bootstrap/sh03-reader-source-relative-path))
        syntax (.getCanonicalPath (io/file "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"))
        invocation {:reader-source-path reader
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                              :source-path syntax}}
        c3 (bootstrap/compiler-c3-syntax-source-artifact
             source (slurp source) (bootstrap/reader-project-context-for-source source)
             nil nil reader invocation)
        forms (get-in c3 [:c2-reader-artifact :parsed-semantic-values])
        module (bootstrap/parse-module source forms)
        syntax (second (bootstrap/sh05-source-syntax-stream c3))
        binding (bootstrap/sh05-macro-current-binding!
                 source invocation :development-current)
        request (bootstrap/sh05-default-macro-request source c3 module syntax
                                                     (second forms) invocation binding)]
    {:source source :invocation invocation :c3 c3 :request request
     :binding binding})))
(def ^:private uniform-context (delay (context ".uform")))

(defn- current-binding-fixture []
  (let [source {:source-path "current-macro.uform"
                :source-byte-count 7
                :source-content-hash "sha256:current"}
        identities {:plan-semantic-hash "sha256:plan"
                    :functions-semantic-hash "sha256:functions"
                    :function-count 1
                    :function-names-hash "sha256:names"
                    :function-shapes-hash "sha256:shapes"
                    :public-function-hashes {}
                    :public-function-shapes {}}
        plan {:kind :uniform/stage2-compiler-artifact-plan
              :compiler-artifact-plan? true
              :module {:module 'uniform.macro
                       :profile :meta
                       :target :jvm
                       :effects #{}
                       :capabilities #{}
                       :safety :safe}}
        binding (merge source
                       {:revision-status :development-unadmitted
                        :source-authority :development-current
                        :plan plan}
                       identities)]
    {:source source :binding binding :identities identities}))

(defn- assert-parent-lineage [artifact c3 binding]
  (let [expected-preimage (expected/macro-preimage artifact)]
    ;; The explicit current Reader implementation is an input, so a whole-artifact
    ;; digest is not a golden for fixture text alone. Keep the actual parent joins
    ;; and prove that neither upstream identity can disappear from the digest.
    (is (= expected-preimage
           (macro/artifact-identity-input artifact (operations))))
    (is (= (expected/macro-id artifact) (:artifact-id artifact)))
    (is (= {:kind :uniform/sh05-macro-expansion-artifact :slice :SH-05 :task "SH-05"
            :status :accepted :document-set ["L4" "C4"] :diagnostics []}
           (select-keys artifact [:kind :slice :task :status :document-set :diagnostics])))
    (is (= (select-keys binding expected/macro-plan-fields)
           (:plan-binding expected-preimage))))
  (is (= ((:input (operations)) :c4-macro-governing-document) (:governing-document artifact)))
  (is (= {:artifact :uniform/sh05-macro-environment
          :macros [{:name 'defn
                    :version (get-in binding [:public-function-hashes 'sh05-expand-macro-template])
                    :phase :macro-expansion}]
          :status :complete}
         (:macro-environment artifact)))
  (is (= (:artifact-id c3)
         (get-in artifact [:sh04-syntax-artifact :artifact-id])))
  (is (= (get-in c3 [:uniform-syntax-boundary :resolved-syntax-result :artifact-id])
         (get-in artifact [:sh04-syntax-artifact :syntax-stream-id])))
  (doseq [field [:artifact-id :syntax-stream-id]]
    (let [changed (assoc-in artifact [:sh04-syntax-artifact field] "changed-parent")]
      (is (not= (:artifact-id artifact) (macro/artifact-id changed (operations)))
          (str "upstream " field " remains identity-bearing")))))

(deftest macro-stage-contract-and-seed-operation-inventories-agree
  (let [contract (:uniform/namespace-contract (meta #'macro/expand))
        ops (operations)]
    (is (= 'uniform.macro (:namespace contract)))
    (is (= 62 (count (:public-api contract))))
    (is (= (set (keys (:public-api contract))) (set (keys (ns-publics 'uniform.macro)))))
    (is (= (set (:operation-inputs contract)) (set (keys ops))))
    (doseq [[name api] (:public-api contract)]
      (is (= (:arglists api) (:arglists (meta (ns-resolve 'uniform.macro name))))))
    (is (= 46 ((:input ops) :sh05-macro-expected-function-count)))))

(deftest genuine-native-c4-construction-preserves-source-products-and-rejects-tampering
  (doseq [extension [".uform"]]
    (let [source (.getCanonicalPath (io/file (str "bootstrap/clojure/fixtures/accepted/compiler-c4-macro-engine" extension)))
          text (slurp source)
          reader (.getCanonicalPath (io/file bootstrap/sh03-reader-source-relative-path))
          syntax (.getCanonicalPath (io/file "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"))
          invocation {:reader-source-path reader :authenticated-envelope-options {:source :development-current}
                      :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1 :source-path syntax}}
          c3 (bootstrap/compiler-c3-syntax-source-artifact
              source text (bootstrap/reader-project-context-for-source source) nil nil reader invocation)
          module (bootstrap/parse-module source (get-in c3 [:c2-reader-artifact :parsed-semantic-values]))
          overrides (bootstrap/c4-macro-source-overrides module)
          hosted (bootstrap/macro-source-artifact source text)
          contract (:native-construction-contract (:uniform/namespace-contract (meta #'macro/assemble-native-artifact)))
          projections (into {} (for [key (:projection-ports contract)]
                                 [key (ns-resolve 'uniform.bootstrap (symbol (name key)))]))
          assemble (fn [parent expanded]
                     (macro/assemble-native-artifact
                      source module overrides parent expanded projections
                      #'bootstrap/c4-macro-governing-document #'bootstrap/c4-macro-diagnostic-ids
                      #'bootstrap/c4-macro-rejected-designs #'bootstrap/c4-macro-validate!
                      #'bootstrap/c4-macro-capability-proof #'bootstrap/c4-artifact-id))
          artifact (assemble c3 hosted)]
      ;; Actual development producers, with no legacy C4 constructor or guard substitution.
      (is (= :uniform/stage0-c4-macro-expansion-artifact (:kind artifact)))
      (is (= (str "sha256:" (digest/sha256-hex (pr-str (dissoc artifact :artifact-id)))) (:artifact-id artifact)))
      (is (= (str "sha256:" (digest/sha256-hex (pr-str (:macro-expansion-trace artifact))))
             (get-in artifact [:self-hosting-comparison-inputs :seed-trace-hash])))
      (is (= (select-keys c3 [:kind :artifact-id :syntax-object-stream :syntax-verification-report])
             (:c3-syntax-object-artifact artifact)))
      (is (= (get-in c3 [:syntax-object-stream 0 :syntax/id]) (get-in artifact [:macro-expansion-input :syntax-root])))
      (is (= 3 (count (:macro-expansion-trace artifact))))
      (is (every? #(seq (:generated-origin %)) (:macro-expansion-trace artifact)))
      (is (= :complete (get-in artifact [:capability-based-proof :status])))
      (doseq [[id parent expanded] [["C4-RETURN" (assoc c3 :syntax-object-stream []) hosted]
                                    ["C4-RETURN" c3 (assoc hosted :expanded-syntax-object-stream [])]
                                    ["C4-TRACE" c3 (assoc-in hosted [:macro-expansion-trace 0 :generated-origin] [])]]]
        (let [data (ex-data (caught #(assemble parent expanded)))]
          (is (= id (:id data)))
          (is (= source (get-in data [:source-span :source]))))))))

(deftest real-paired-macro-expansion-retains-identities-provenance-and-output
  (let [artifacts
        (mapv (fn [ctx]
                (let [{:keys [source c3 request binding invocation]}
                      (development/observe-macro-paired-interval!
                       :context #(deref ctx))
                      run (development/observe-macro-paired-interval!
                           :expand #(macro/expand source binding request (operations)))
                      artifact (development/observe-macro-paired-interval!
                                :construct
                                #(bootstrap/sh05-macro-artifact-from-c3-artifact
                                  source c3 invocation :development-current))]
                  (is (= :development-unadmitted (:revision-status binding)))
                  (is (= :development-current (:source-authority binding)))
                  (is (= run
                         (development/observe-macro-paired-interval!
                          :bootstrap-expand
                          #(bootstrap/sh05-run-macro-request! source binding request))))
                  (is (= :passed (get-in run [:template-verification :status])))
                  (is (= :passed (get-in run [:resolved-verification :status])))
                  (is (= '[(def add-one (fn [x] (+ x 1)))] (:expanded-forms artifact)))
                  (is (= source (get-in artifact [:provenance :source-path])))
                  (is (seq (get-in artifact [:macro-expansion-trace 0 :generated-origin])))
                  (is (= :passed
                         (:status
                          (development/observe-macro-paired-interval!
                           :verify
                           #(bootstrap/sh05-macro-artifact-verification
                             artifact invocation :development-current)))))
                  (development/observe-macro-paired-interval!
                   :lineage #(assert-parent-lineage artifact c3 binding))
                  artifact))
              [uniform-context (delay (context ".uform"))])]
    (is (not (identical? (first artifacts) (second artifacts))))
    (development/observe-macro-paired-interval!
     :compare
     #(is (= (select-keys (first artifacts) [:artifact-id :expanded-syntax-stream-id :macro-expansion-trace-id :expanded-forms])
             (select-keys (second artifacts) [:artifact-id :expanded-syntax-stream-id :macro-expansion-trace-id :expanded-forms]))))))

(deftest real-macro-requests-reject-illegal-return-and-build-authority
  (let [{:keys [source binding request]} @uniform-context]
    (doseq [[rule changed] [["C4-RETURN" (assoc-in request [:policy :macro-return-kind] :value)]
                           ["C4-BUILD-EFFECT" (assoc-in request [:policy :requested-build-effects] [:build/read-file])]]]
      (let [data (ex-data (caught #(macro/expand source binding changed (operations))))]
        (is (= rule (:id data)))
        (is (= source (get-in data [:source-span :source])))))))

(deftest plan-pins-and-identity-cache-do-not-admit-substituted-plans
  (let [{:keys [source binding]} @uniform-context
        ops (operations)
        input (:input ops)
        changed-binding (assoc binding :function-count -1)]
    (is (= "C4-TRACE"
           (:id (ex-data (caught #(macro/read-pinned-plan-source! source ops))))))
    (is (= "C4-TRACE" (:id (ex-data (caught #(macro/current-plan-binding!
                                               source (assoc ops :input
                                                             (fn [key]
                                                               (if (= key :sh05-macro-cached-binding)
                                                                 (delay changed-binding) (input key))))))))))
    (is (= "C4-TRACE" (:id (ex-data (caught #(macro/read-pinned-plan-source!
                                               source (assoc ops :input
                                                             (fn [key]
                                                               (if (= key :sh05-macro-expected-source-byte-count)
                                                                 (inc (input key)) (input key))))))))))
    (is (= (macro/compute-plan-identities (:plan binding) ops)
           (macro/plan-identities (:plan binding) ops)))))

(deftest digest-resolution-only-replaces-declared-control-slots
  (let [{:keys [source request binding]} @uniform-context
        ops (operations)
        run (macro/expand source binding request ops)
        template (assoc (get-in run [:raw-template-result :expansion-template])
                        :ordinary-semantic-data {:digest-ref 0})
        resolved (macro/resolve-expansion-template! source template (:resolved-digests run) ops)]
    (is (= {:digest-ref 0} (:ordinary-semantic-data resolved)))
    (is (= (first (:resolved-digests run)) (:output-syntax-id resolved)))
    (is (= "C4-TRACE" (:id (ex-data (caught #(macro/resolve-expansion-template!
                                               source (assoc template :output-syntax-id "substitute")
                                               (:resolved-digests run) ops))))))
    (is (= "C4-TRACE" (:id (ex-data (caught #(macro/resolve-digest-preimage!
                                               source {:ordinal 1 :purpose :sh05-expanded-syntax-id :preimage :wrong}
                                               [] ops))))))))

(deftest execution-interposition-and-host-containment-remain-live
  (let [ops (operations)
        failure (ex-info "injected" {:id "TEST-INJECTED"})
        changed (assoc ops :p15-s23-stage2-runtime-execute-function (fn [& _] (throw failure)))
        data (ex-data (caught #(macro/execute-plan! "source.uform" {:plan {}} 'entry [] changed)))]
    (is (= "C4-RETURN" (:id data)))
    (is (= "TEST-INJECTED" (get-in data [:facts :contained-diagnostic])))
    (is (= {:retained :semantic-value}
           (with-redefs [bootstrap/p15-s23-stage2-runtime-execute-function
                         (fn [& _] (with-meta {:retained :semantic-value} {:host-only true}))]
             (bootstrap/sh05-macro-execute! "source.uform" {:plan {}} 'entry []))))
    (let [interrupt (InterruptedException. "test")
          observed (try
                     (macro/execute-plan! "source.uform" {:plan {}} 'entry []
                                                  (assoc ops :p15-s23-stage2-runtime-execute-function
                                                         (fn [& _] (throw interrupt))))
                     (catch InterruptedException error [error (.isInterrupted (Thread/currentThread))])
                     (finally (Thread/interrupted)))]
      (is (identical? interrupt (first observed)))
      (is (true? (second observed))))
    (let [data (ex-data (caught #(macro/contain-operation! "source.uform" :real-host-stack
                                                          (fn [] (throw (StackOverflowError.))) ops)))]
      (is (= "C4-DEPTH" (:id data)))
      (is (= "java.lang.StackOverflowError" (get-in data [:facts :contained-host-error]))))))

(defn- artifact-context
  ([extension] (artifact-context extension "defn-multiple"))
  ([extension basename]
   (let [{:keys [source c3 invocation] :as ctx} (context extension basename)]
     (assoc ctx :artifact
            (macro/assemble source c3 false invocation (operations)
                            :development-current)))))
(def ^:private multi-uniform (delay (artifact-context ".uform")))
(def ^:private basic-uniform (delay (artifact-context ".uform" "defn-basic")))
(defn- private-var [name] (or (ns-resolve 'uniform.bootstrap name)
                            (throw (ex-info "Required seed seam is absent" {:name name}))))
(def ^:private basic-verifier-report
  (delay
    (let [{:keys [artifact invocation]} @basic-uniform]
      ;; Capture one real report from the valid source-backed artifact. The
      ;; cache-key harness below replaces only the private inner verifier with
      ;; this captured value, never with a synthetic authority result.
      (bootstrap/sh05-macro-artifact-verification
       artifact invocation :development-current))))
(defn- with-report-context [operation]
  (let [ctx (atom {:open? true :owner-thread-id (.getId (Thread/currentThread))
                   :phase :construction :epoch 0 :receipts [] :executions {}
                   :reuses {} :check-catalogs {} :failed-report-executions 0})]
    (try
      (with-bindings {(private-var '*sh07-proof-transaction-context*) ctx}
        (operation ctx))
      (finally (swap! ctx assoc :open? false :receipts [])))))

(deftest multi-artifact-construction-and-verification-are-co-canonical
  (doseq [ctx [multi-uniform (delay (artifact-context ".uform"))]]
    (let [{:keys [source c3 invocation artifact binding]} @ctx
          ops (operations)
          report (macro/verify artifact false invocation :development-current ops)]
      (is (= :passed (:status report)))
      (is (= report (bootstrap/sh05-macro-artifact-verification
                     artifact invocation :development-current)))
      (is (= artifact
             (bootstrap/sh05-macro-artifact-from-c3-artifact
              source c3 invocation :development-current)))
      (is (= 2 (:expanded-defn-count artifact)))
      (is (= (:artifact-id (:artifact @multi-uniform)) (:artifact-id artifact)))
      (is (= '[(def add-one (fn [x] (+ x 1))) (def double-value (fn [x] (+ x x)))]
             (:expanded-forms artifact)))
      (assert-parent-lineage artifact c3 binding)
      (is (= (:artifact-id artifact) (macro/artifact-id artifact ops)))
      (is (= source (get-in artifact [:provenance :source-path])))
      (is (= (mapv :syntax/id (subvec (bootstrap/sh05-source-syntax-stream c3) 1))
             (mapv :input-syntax-id (:macro-expansion-trace artifact)))))))

(deftest invalid-parent-rejects-before-macro-work
  (let [{:keys [source c3 invocation]} @multi-uniform
        calls (atom 0)
        ops (assoc (operations) :sh05-macro-current-binding! (fn [& _] (swap! calls inc)))
        error (caught #(macro/assemble source (assoc c3 :artifact-id "forged") false invocation ops))]
    (is (= "C4-RETURN" (:id (ex-data error))))
    (is (= [:authenticated-c3-syntax-parent] (:missing-fields (ex-data error))))
    (is (zero? @calls))))

(deftest artifact-forgeries-and-physical-provenance-drift-fail-verification
  (let [{:keys [artifact invocation]} @multi-uniform
        runs (get-in artifact [:uniform-macro-boundary :expansion-runs])
        mutations [(assoc artifact :expanded-defn-count 99)
                   (assoc-in artifact [:uniform-macro-boundary :expansion-runs] (vec (reverse runs)))
                   (assoc-in artifact [:uniform-macro-boundary :expansion-runs] (vec (rest runs)))
                   (assoc-in artifact [:expanded-syntax-stream 1 :origin] [])
                   (assoc-in artifact [:macro-environment :macros 0 :version] "forged")
                   (assoc-in artifact [:uniform-macro-boundary :plan-binding :self-hosted?] true)
                   (assoc-in artifact [:uniform-macro-boundary :plan-binding :source-mode] :pinned)
                   (assoc-in artifact [:uniform-macro-boundary :plan-binding :revision-status] :pinned)
                   (assoc-in artifact [:uniform-macro-boundary :plan-binding :source-authority]
                             :pinned-uniform-source)
                   (assoc-in artifact [:execution-boundary :macro-source-mode] :pinned)
                   (assoc-in artifact [:execution-boundary :macro-revision-status] :pinned)
                   (assoc-in artifact [:execution-boundary :macro-source-authority]
                             :pinned-uniform-source)
                   (assoc-in artifact [:capability-based-proof :status] :forged)]
        path-drift (assoc-in artifact [:provenance :source-path] "different-source.uform")]
    (with-report-context
      (fn [_]
        (doseq [changed (conj mutations path-drift)]
          (let [report (bootstrap/sh05-macro-artifact-verification
                        changed invocation :development-current)]
            (is (= :failed (:status report)))
            (is (seq (:failed-checks report)))))))
    (is (= (:artifact-id artifact) (macro/artifact-id path-drift (operations))))
    (is (= {:ordinary {:digest-ref 0} :metadata {:doc "kept"}}
           (macro/path-neutral-value {:ordinary {:digest-ref 0} :metadata {:doc "kept"}
                                      :actual-source-path "/physical"} (operations))))))

(deftest current-binding-does-not-reuse-an-interposed-builder
  (let [calls (atom 0)
        reads (atom 0)
        {:keys [source binding identities]} (current-binding-fixture)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source!
                   (fn [& _] (swap! reads inc) source)
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))]
    (is (= binding (macro/current-plan-binding!
                    "current-macro.uform" ops :development-current)))
    (is (= binding (macro/current-plan-binding!
                    "current-macro.uform" ops :development-current)))
    (is (= 2 @calls))
    (is (= 4 @reads))))

(deftest current-binding-reuses-preparation-only-within-one-operation
  (let [{:keys [source binding identities]} (current-binding-fixture)
        calls (atom 0)
        reads (atom 0)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source!
                   (fn [& _] (swap! reads inc) source)
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))]
    (with-macro-operation
      (:source-path source) :development-current ops
      (fn []
        (is (= binding (macro/current-plan-binding!
                        (:source-path source) ops :development-current)))
        (is (= binding (macro/current-plan-binding!
                        (:source-path source) ops :development-current)))))
    (is (= 1 @calls))
    (is (= 3 @reads))
    (with-macro-operation
      (:source-path source) :development-current ops
      #(is (= binding (macro/current-plan-binding!
                       (:source-path source) ops :development-current))))
    (is (= 2 @calls))
    (is (= 5 @reads))))

(deftest current-binding-rejects-source-drift-within-one-operation
  (let [{:keys [source binding identities]} (current-binding-fixture)
        changed-source (assoc source :source-content-hash "sha256:changed")
        sources (atom [source source changed-source])
        calls (atom 0)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source!
                   (fn [& _]
                     (let [current (first @sources)]
                       (swap! sources rest)
                       current))
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))]
    (with-macro-operation
      (:source-path source) :development-current ops
      (fn []
        (is (= binding (macro/current-plan-binding!
                        (:source-path source) ops :development-current)))
        (let [error (caught #(macro/current-plan-binding!
                              (:source-path source) ops :development-current))]
          (is (= [:current-macro-source-and-plan-binding]
                 (:missing-fields (ex-data error)))))))
    (is (= 1 @calls))))

(deftest current-binding-rejects-source-drift-during-preparation
  (let [{:keys [source binding identities]} (current-binding-fixture)
        changed-source (assoc source :source-content-hash "sha256:changed")
        sources (atom [source changed-source])
        calls (atom 0)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source!
                   (fn [& _]
                     (let [current (first @sources)]
                       (swap! sources rest)
                       current))
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))]
    (with-macro-operation
      (:source-path source) :development-current ops
      (fn []
        (let [error (caught (fn []
                              (macro/current-plan-binding!
                               (:source-path source)
                               ops
                               :development-current)))]
          (is (= [:current-macro-source-and-plan-binding]
                 (:missing-fields (ex-data error)))))))
    (is (= 1 @calls))))

(deftest current-binding-rejects-operation-interposition-within-one-operation
  (let [{:keys [source binding identities]} (current-binding-fixture)
        calls (atom 0)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source! (constantly source)
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))]
    (with-macro-operation
      (:source-path source) :development-current ops
      (fn []
        (is (= binding (macro/current-plan-binding!
                        (:source-path source) ops :development-current)))
        (let [interposed-ops
              (assoc ops :sh05-macro-build-binding!
                     (fn [& _] (swap! calls inc) binding))
              error (caught #(macro/current-plan-binding!
                              (:source-path source)
                              interposed-ops
                              :development-current))]
          (is (= [:current-macro-operation-interposition]
                 (:missing-fields (ex-data error)))))
        (let [builder-var (ns-resolve 'uniform.macro
                                      'build-plan-binding!)
              error (with-redefs-fn
                      {builder-var (fn [& _] binding)}
                      (fn []
                        (caught #(macro/current-plan-binding!
                                  (:source-path source)
                                  ops
                                  :development-current))))]
          (is (= [:current-macro-operation-interposition]
                 (:missing-fields (ex-data error)))))))
    (is (= 1 @calls))))

(deftest forged-macro-operation-context-cannot-supply-a-prepared-binding
  (let [{:keys [source binding identities]} (current-binding-fixture)
        calls (atom 0)
        context-var (ns-resolve 'uniform.macro '*macro-operation-context*)
        ops (assoc (operations)
                   :sh05-macro-read-pinned-source! (constantly source)
                   :sh05-macro-plan-identities (fn [_] identities)
                   :sh05-macro-build-binding!
                   (fn [& _] (swap! calls inc) binding))
        forged-context
        (atom {:source-path (:source-path source)
               :source-mode :development-current
               :source source
               :binding binding})
        error (with-bindings
                {context-var forged-context}
                (try
                  (with-macro-operation
                    (:source-path source)
                    :development-current
                    ops
                    (fn []
                      (macro/current-plan-binding!
                       (:source-path source)
                       ops
                       :development-current)))
                  nil
                  (catch clojure.lang.ExceptionInfo caught-error
                    caught-error)))]
    (is (= [:current-macro-operation-context]
           (:missing-fields (ex-data error))))
    (is (zero? @calls))))

(deftest macro-builders-have-no-supplied-source-route
  (let [forged-source {:source-path "forged/macro.uform"
                       :source-text "(forged)"
                       :source-byte-count 9
                       :source-content-hash "sha256:forged"}
        adapter (ns-resolve 'uniform.bootstrap 'sh05-macro-build-binding!)
        builder (ns-resolve 'uniform.macro 'build-plan-binding!)
        private-builder (ns-resolve 'uniform.macro
                                    'build-plan-binding-from-source!)
        arity-errors
        (mapv (fn [[operation args]]
                (try
                  (apply operation args)
                  nil
                  (catch clojure.lang.ArityException error
                    error)))
              [[adapter ["<forged>" :development-current forged-source]]
               [builder ["<forged>" {} :development-current forged-source]]])]
    (is (some? adapter))
    (is (some? builder))
    (is (nil? private-builder))
    (is (every? #(instance? clojure.lang.ArityException %) arity-errors))))

(deftest unknown-macro-source-mode-is-rejected-before-assembly
  (let [{:keys [source c3 invocation]} @uniform-context
        error (caught #(bootstrap/sh05-macro-artifact-from-c3-artifact
                        source c3 invocation :unknown-macro-source-mode))]
    (is (= "C4-TRACE" (:id (ex-data error))))
    (is (= [:known-macro-source-mode]
           (:missing-fields (ex-data error))))))

(defn- with-basic-inner-verifier [operation]
  (let [{:keys [artifact invocation]} @basic-uniform
        report @basic-verifier-report
        calls (atom [])]
    (with-redefs-fn
      {(private-var 'sh05-macro-artifact-verification*)
       (fn [& args]
         (swap! calls conj (vec args))
         report)}
      #(operation artifact invocation report calls))))

(defn- assert-inner-verifier-calls [calls artifact invocation]
  (is (= 3 (count @calls)))
  (doseq [args @calls]
    (is (= 4 (count args)))
    (is (identical? artifact (nth args 0)))
    (is (false? (nth args 1)))
    (is (identical? invocation (nth args 2)))
    (is (= :development-current (nth args 3)))))

(defn- assert-public-receipt-interposition [interpose]
  (with-basic-inner-verifier
    (fn [artifact invocation report calls]
      (is (= :passed (:status report)))
      (with-report-context
        (fn [ctx]
          (is (= report
                 (bootstrap/sh05-macro-artifact-verification
                  artifact invocation :development-current)))
          (is (= report
                 (bootstrap/sh05-macro-artifact-verification
                  artifact invocation :development-current)))
          (is (= 1 (get-in @ctx [:executions :sh05])))
          (is (= 1 (get-in @ctx [:reuses :sh05])))
          (interpose
           (fn []
             (dotimes [_ 2]
               (is (= report
                      (bootstrap/sh05-macro-artifact-verification
                       artifact invocation :development-current))))))
          (is (= 3 (get-in @ctx [:executions :sh05])))
          (is (= 1 (get-in @ctx [:reuses :sh05])))
          (is (= report
                 (bootstrap/sh05-macro-artifact-verification
                  artifact invocation :development-current)))
          (is (= 2 (get-in @ctx [:reuses :sh05])))
          (assert-inner-verifier-calls calls artifact invocation))))))

(defn- assert-real-operation-interpositions-together []
  (let [{:keys [artifact invocation]} @basic-uniform
        vars [#'macro/verify #'macro/expanded-syntax-object
              #'bootstrap/sh05-macro-uniform-verifier-report
              #'macro-run-storage/exact?]
        originals (into {} (map (fn [v] [v @v]) vars))
        calls (into {} (map (fn [v] [v (atom 0)]) vars))
        replacements
        (into {}
              (map (fn [v]
                     [v (fn [& args]
                          (swap! (calls v) inc)
                          (apply (originals v) args))])
                   vars))
        report
        (with-redefs-fn
          replacements
          #(bootstrap/sh05-macro-artifact-verification
            artifact invocation :development-current))]
    ;; One genuine source-backed verification exercises all four callbacks;
    ;; the public receipt test above still checks each root invalidation alone.
    (is (= :passed (:status report)))
    (doseq [v vars]
      (is (pos? @(calls v))))))

(deftest public-receipt-reuse-requires-current-stage-and-seed-operations
  (let [_ @basic-uniform
        _ @basic-verifier-report]
    (doseq [v [#'macro/verify #'macro/expanded-syntax-object
               #'bootstrap/sh05-macro-uniform-verifier-report
               #'macro-run-storage/exact?]]
      (let [replacement (fn [& _] :unit-interposition)]
        (assert-public-receipt-interposition
         (fn [operation]
           (with-redefs-fn
             {v replacement}
             #(do
                (is (identical? replacement @v))
                (operation)))))))
    (let [defaults (private-var 'macro-stage-defaults)
          original @defaults
          copied (reduce-kv assoc {} original)]
      (is (= original copied))
      (is (not (identical? original copied)))
      (assert-public-receipt-interposition
       #(with-redefs-fn
          {defaults (assoc copied :verifier-root (fn [] :not-a-guard))}
          %)))
    (let [cache (private-var 'sh05-macro-pinned-plan-identities)
          replacement (atom @@cache)]
      (assert-public-receipt-interposition
       #(with-redefs-fn {cache replacement} %)))
    (let [version (private-var 'sh05-macro-version)
          replacement (String. ^String @version)]
      (is (= @version replacement))
      (is (not (identical? @version replacement)))
      (assert-public-receipt-interposition
       #(with-redefs-fn {version replacement} %)))))

(deftest source-backed-operation-interpositions-stay-live
  (assert-real-operation-interpositions-together))

(deftest identical-value-thread-binding-disables-receipt-reuse
  (let [_ @basic-uniform
        _ @basic-verifier-report
        v #'macro/verify dynamic? (.isDynamic v) original @v]
    (try
      (.setDynamic v true)
      (assert-public-receipt-interposition
       #(with-bindings {v original} (%)))
      (finally (.setDynamic v dynamic?)))))

(deftest invocation-rejection-precedes-the-stage-verifier
  (let [{:keys [artifact]} @multi-uniform calls (atom 0)
        options (private-var 'sh03-reader-authenticated-envelope-options)]
    (with-redefs-fn
      {options (fn [& _] (throw (ex-info "invalid invocation" {:id "TEST-INVOCATION"})))
       #'macro/verify (fn [& _] (swap! calls inc))}
      #(is (= "TEST-INVOCATION"
              (:id (ex-data (caught (fn [] (bootstrap/sh05-macro-artifact-verification artifact {:invalid true}))))))))
    (is (zero? @calls))))

(deftest interrupted-macro-verification-unwinds-production-receipt-lifetime
  (let [{:keys [artifact source invocation]} @multi-uniform
        interrupt (InterruptedException. "macro verification")
        cleanup (atom nil)
        observer (private-var '*sh07-proof-transaction-cleanup-observer*)
        ;; Isolate lifetime control flow; no checked-core admission runs.
        prerequisites {(private-var 'sh07-core-assert-pinned-revision!) (fn [& _] {})
                       (private-var 'sh07-proof-transaction-source-snapshot) (fn [_] {})
                       (private-var 'sh07-proof-transaction-core-snapshot) (fn [] {})}
        observed
        (try
          (with-redefs-fn prerequisites
            #(with-bindings {observer (fn [value] (reset! cleanup value))}
               (bootstrap/sh07-core-file-proof-transaction
                source
                (fn [_]
                  (bootstrap/sh05-macro-artifact-verification
                   artifact invocation :development-current)
                  (with-redefs [bootstrap/sh05-macro-uniform-verifier-report (fn [& _] (throw interrupt))]
                    (bootstrap/sh05-macro-artifact-verification
                     artifact invocation :development-current))))))
          (catch InterruptedException error [error (.isInterrupted (Thread/currentThread))])
          (finally (Thread/interrupted)))]
    (is (identical? interrupt (first observed)))
    (is (true? (second observed)))
    (is (= {:open? false :cleanup-complete? true :retained-receipt-count 0}
           (select-keys @cleanup [:open? :cleanup-complete? :retained-receipt-count])))))

(deftest old-helper-vars-stay-unmapped
  (doseq [suffix ["carrier" "expansion-replay" "provenance" "proof"]]
    (is (nil? (ns-resolve 'uniform.bootstrap
                         (symbol (str "semantic-late-sh05-macro-artifact-verification*-" suffix)))))))
