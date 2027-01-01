(ns uniform.c5-name-resolution.engine
  (:require [uniform.c5-name-resolution.artifacts :as artifacts]
            [uniform.c5-name-resolution.bindings :as bindings]
            [uniform.c5-name-resolution.config :as config]
            [uniform.c5-name-resolution.diagnostics :as diagnostics]
            [uniform.c5-name-resolution.lexical :as lexical]
            [uniform.c5-name-resolution.operations :as ops]
            [uniform.c5-name-resolution.resolution :as resolution]))

(defn- compiler-c5-resolution-records-artifact
  [source-path records c4-artifact module-artifact reader-provenance]
  (let [forms (mapv :form records)
        _ (ops/validate-ns-syntax! source-path forms)
        module (ops/parse-module source-path forms)
        overrides ((ops/op-fn :c5-resolution-source-overrides config/c5-resolution-source-overrides) module)
        _ ((ops/op-fn :c5-resolution-validate-overrides! diagnostics/c5-resolution-validate-overrides!) source-path module overrides)
        expanded-stream (:expanded-syntax-stream c4-artifact)
        alias-table ((ops/op-fn :c5-alias-table bindings/c5-alias-table) module)
        import-export-table ((ops/op-fn :c5-import-export-table bindings/c5-import-export-table) module)
        definition-bindings ((ops/op-fn :c5-definition-bindings bindings/c5-definition-bindings) module module-artifact c4-artifact)
        macro-bindings ((ops/op-fn :c5-macro-bindings bindings/c5-macro-bindings) module c4-artifact)
        lexical-scope-graph ((ops/op-fn :c5-local-scope-graph lexical/c5-local-scope-graph) module expanded-stream)
        binding-table ((ops/op-fn :c5-binding-table resolution/c5-binding-table) module definition-bindings macro-bindings lexical-scope-graph expanded-stream)
        dependency-graph ((ops/op-fn :c5-dependency-graph artifacts/c5-dependency-graph) module)
        cross-profile-report ((ops/op-fn :c5-cross-profile-edge-report artifacts/c5-cross-profile-edge-report) module dependency-graph)
        invalidation ((ops/op-fn :c5-incremental-invalidation-keys artifacts/c5-incremental-invalidation-keys) module c4-artifact binding-table dependency-graph)
        namespace-analysis ((ops/op-fn :c5-namespace-analysis-artifact artifacts/c5-namespace-analysis-artifact) module binding-table alias-table import-export-table dependency-graph cross-profile-report)
        verifier ((ops/op-fn :c5-resolution-verification-report artifacts/c5-resolution-verification-report) binding-table lexical-scope-graph dependency-graph cross-profile-report invalidation)
        artifact-base (cond-> {:kind :uniform/stage0-c5-name-resolution-artifact :task "P06-D084" :document-set ["C5"]
                       :governing-document (ops/op-value :c5-resolution-governing-document config/c5-resolution-governing-document)
                       :pass {:name :c5-name-resolution-and-namespace-analyzer :input :c4-expanded-syntax-artifact :output :namespace-analysis
                              :requires [:expanded-syntax-stream :macro-expansion-context :alias-table :package-dependency-graph :active-profile :active-target :language-facets]
                              :preserves [:source-spans :syntax-ids :hygiene :generated-origin :profile :target :effects :capabilities]
                              :emits [:namespace-analysis :binding-table :alias-table :import-export-table :lexical-scope-graph :dependency-graph :cross-profile-edge-report :resolution-diagnostics :incremental-invalidation-keys]
                              :rejects (ops/op-value :c5-resolution-diagnostic-ids config/c5-resolution-diagnostic-ids)}
                       :source-overrides overrides
                       :module (select-keys module [:module :source-path :profile :target
                                                    :declared-targets :target-authorization
                                                    :effects :capabilities :safety :metadata])
                       :c4-macro-expansion-artifact (select-keys c4-artifact [:kind :artifact-id :expanded-syntax-stream :macro-expansion-trace :macro-environment :generated-origin-source-map])
                       :namespace-analysis namespace-analysis :binding-table binding-table :alias-table alias-table
                       :import-export-table import-export-table :lexical-scope-graph lexical-scope-graph
                       :dependency-graph dependency-graph :cross-profile-edge-report cross-profile-report
                       :resolution-diagnostics ((ops/op-fn :c5-resolution-diagnostics artifacts/c5-resolution-diagnostics) module)
                       :incremental-invalidation-keys invalidation :resolution-verification-report verifier
                       :rejected-design-coverage (ops/op-value :c5-resolution-rejected-designs config/c5-resolution-rejected-designs)
                       :diagnostics []}
                        reader-provenance
                        (assoc :reader-provenance reader-provenance))
        _ ((ops/op-fn :c5-resolution-validate! diagnostics/c5-resolution-validate!) source-path artifact-base)
        capability-proof ((ops/op-fn :c5-resolution-capability-proof artifacts/c5-resolution-capability-proof) artifact-base)
        conformance {:documents ["C5"] :task "P06-D084" :required-diagnostic-ids (ops/op-value :c5-resolution-diagnostic-ids config/c5-resolution-diagnostic-ids)
                     :namespace-analysis-status :complete :binding-table-status :complete :alias-table-status :complete
                     :import-export-status :complete :lexical-scope-status :complete :dependency-graph-status :complete
                     :cross-profile-status :complete :diagnostic-status :complete :invalidation-status :stable :status :complete}
        artifact (assoc artifact-base :capability-based-proof capability-proof :c5-resolution-results conformance)]
    (assoc artifact :artifact-id (ops/c4-artifact-id artifact))))

(defn compiler-c5-resolution-source-artifact [source-path source-text]
  (let [records (ops/read-source-form-records source-path source-text)
        c4-artifact (ops/compiler-c4-macro-source-artifact source-path source-text)
        module-artifact (ops/module-source-artifact source-path source-text)]
    (compiler-c5-resolution-records-artifact
     source-path records c4-artifact module-artifact nil)))

(defn compiler-c5-resolution-selected-records-artifact
  "Build C5 over an already selected C2 view and selected C4 artifact.

  Reader receipt data is retained as provenance. Target authority is read from
  module-analysis' invocation-local source-bound destination."
  [source-path source-text active-c2-view c4-artifact]
  (let [records (:parsed-records active-c2-view)
        active-root-ids (:top-level-form-ids active-c2-view)
        receipt (:reader-selection active-c2-view)
        full-c2-artifact (:full-c2-artifact active-c2-view)
        record-ids (mapv :form-id records)]
    (when-not (and (map? active-c2-view)
                   (string? source-path) (string? source-text)
                   (vector? records) (seq records) (every? map? records)
                   (vector? active-root-ids) (= active-root-ids record-ids)
                   (or (nil? receipt) (map? receipt))
                   (map? full-c2-artifact)
                   (map? c4-artifact)
                   (vector? (:expanded-syntax-stream c4-artifact)))
      (throw (ex-info "C5 selected-record input has an invalid active C2/C4 shape"
                      {:id "C5-READER-INPUT" :source-path source-path
                       :record-ids record-ids :active-root-ids active-root-ids
                       :has-selection-receipt? (map? receipt)
                       :has-full-c2-artifact? (map? full-c2-artifact)
                       :c4-kind (:kind c4-artifact)})))
    (let [module-artifact
          ((ops/op-fn :module-source-artifact-from-records
                      (ops/unsupported-host-operation
                       :module-source-artifact-from-records))
           source-path source-text records)
          reader-provenance
          {:selection receipt
           :active-top-level-form-ids active-root-ids
           :selected-record-identities
           (mapv #(select-keys % [:form-id :parent-form-id :syntax-id :span
                                  :reader-origin :generated-origin]) records)
           :active-syntax-seed-stream (:syntax-seed-stream active-c2-view)
           :selected-form-tree (:form-tree active-c2-view)
           :source-unit-record (:source-unit-record active-c2-view)
           :full-c2-artifact full-c2-artifact}]
      (compiler-c5-resolution-records-artifact
       source-path records c4-artifact module-artifact
       reader-provenance))))

(defn compiler-c5-resolution-file-artifact [path]
  ((ops/op-fn :compiler-c5-resolution-source-artifact compiler-c5-resolution-source-artifact) path (slurp path)))
