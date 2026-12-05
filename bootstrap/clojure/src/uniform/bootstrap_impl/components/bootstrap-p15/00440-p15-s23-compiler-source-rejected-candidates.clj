

(def p15-s23-compiler-source-rejected-candidates
  [{:fixture :internal-p15-s23-compiler-missing-stage
    :candidate {}
    :expected-diagnostic "P15S23C001"}
   {:fixture :internal-p15-s23-compiler-pipeline-gap
    :candidate {:engine :uniform-p15-s23-compiler-source-inventory-v1
                :canonical-pipeline [:read-source]
                :source-modules []
                :required-evidence []
                :self-hosting-claims
                {:full-language-compiler-self-hosted? false
                 :clojure-seed-retired? false}
                :seed-boundary {:still-trusted? true}}
    :expected-diagnostic "P15S23C002"}
   {:fixture :internal-p15-s23-compiler-source-gap
    :candidate {:engine :uniform-p15-s23-compiler-source-inventory-v1
                :canonical-pipeline p15-s23-canonical-compiler-pipeline
                :source-modules []
                :required-evidence (vec (p15-s23-required-evidence-keys))
                :self-hosting-claims
                {:full-language-compiler-self-hosted? false
                 :clojure-seed-retired? false}
                :seed-boundary {:still-trusted? true}}
    :expected-diagnostic "P15S23C003"}
   {:fixture :internal-p15-s23-compiler-evidence-gap
    :candidate {:engine :uniform-p15-s23-compiler-source-inventory-v1
                :canonical-pipeline p15-s23-canonical-compiler-pipeline
                :source-modules
                [{:component :reader
                  :path "bootstrap/uniform/src/uniform/bootstrap/reader.uform"}
                 {:component :syntax
                  :path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"}
                 {:component :diagnostics
                  :path "bootstrap/uniform/src/uniform/bootstrap/diagnostics.uform"}
                 {:component :source-frontend
                  :path "bootstrap/uniform/src/uniform/compiler/l1_c2_surface_syntax_reader.uform"}
                 {:component :syntax-object-model
                  :path "bootstrap/uniform/src/uniform/compiler/c3_syntax_object_model.uform"}
                 {:component :macro-expansion
                  :path "language/compiler/src/uniform/compiler/c4_macro_expansion_engine.uform"}
                 {:component :name-resolution
                  :path "language/compiler/src/uniform/compiler/c5_name_resolution_namespace_analyzer.uform"}
                 {:component :core-semantics
                  :path "language/compiler/src/uniform/compiler/l2_core_language_semantics.uform"}
                 {:component :core-lowering
                  :path "language/compiler/src/uniform/compiler/c6_core_lowering_engine.uform"}
                 {:component :type-checker
                  :path "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform"}
                 {:component :effect-checker
                  :path "language/compiler/src/uniform/compiler/c8_effect_checker_engine.uform"}
                 {:component :ownership-checker
                  :path "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"}
                 {:component :safety-analysis
                  :path "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"}
                 {:component :mir-specification
                  :path "language/compiler/src/uniform/compiler/c11_mir_specification.uform"}
                 {:component :domain-ir-architecture
                  :path "language/compiler/src/uniform/compiler/c12_domain_ir_architecture.uform"}
                 {:component :mir-optimization
                  :path "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"}
                 {:component :target-lowering
                  :path "language/compiler/src/uniform/compiler/c14_target_lowering_architecture.uform"}
                 {:component :compiler-diagnostics
                  :path "bootstrap/uniform/src/uniform/compiler/c15_compiler_diagnostics.uform"}
                 {:component :incremental-compilation
                  :path "language/compiler/src/uniform/compiler/c16_incremental_compilation_design.uform"}
                 {:component :compiler-plugin-pass-api
                  :path "language/compiler/src/uniform/compiler/c17_compiler_plugin_pass_api.uform"}
                 {:component :compiler-verification
                  :path "language/compiler/src/uniform/compiler/c18_compiler_verification_pass_correctness.uform"}
                 {:component :backend-interface
                  :path "language/compiler/src/uniform/backend/b1_backend_interface_specification.uform"}
                 {:component :c-backend
                  :path "language/compiler/src/uniform/backend/b2_c_backend_design.uform"}
                 {:component :llvm-backend
                  :path "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform"}
                 {:component :wasm-backend
                  :path "language/compiler/src/uniform/backend/b4_wasm_backend_design.uform"}
                 {:component :jvm-backend
                  :path "language/compiler/src/uniform/backend/b5_jvm_backend_design.uform"}
                 {:component :js-ts-backend
                  :path "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"}
                 {:component :mlir-backend
                  :path "language/compiler/src/uniform/backend/b7_mlir_backend_design.uform"}
                 {:component :gpu-backend
                  :path "language/compiler/src/uniform/backend/b8_gpu_backend_design.uform"}
                 {:component :hdl-backend
                  :path "language/compiler/src/uniform/backend/b9_hdl_backend_design.uform"}
                 {:component :workflow-backend
                  :path "language/compiler/src/uniform/backend/b10_workflow_graph_backend_design.uform"}
                 {:component :query-backend
                  :path "language/compiler/src/uniform/backend/b11_query_relational_backend_design.uform"}
                 {:component :mobile-backend
                  :path "language/compiler/src/uniform/backend/b12_mobile_backend_design.uform"}
                 {:component :compiler-source-inventory
                  :path p15-s23-compiler-source-path}]
                :required-evidence []
                :self-hosting-claims
                {:full-language-compiler-self-hosted? false
                 :clojure-seed-retired? false}
                :seed-boundary {:still-trusted? true}}
    :expected-diagnostic "P15S23C004"}
   {:fixture :internal-p15-s23-compiler-overclaim
    :candidate {:engine :uniform-p15-s23-compiler-source-inventory-v1
                :canonical-pipeline p15-s23-canonical-compiler-pipeline
                :source-modules
                [{:component :reader
                  :path "bootstrap/uniform/src/uniform/bootstrap/reader.uform"}
                 {:component :syntax
                  :path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"}
                 {:component :diagnostics
                  :path "bootstrap/uniform/src/uniform/bootstrap/diagnostics.uform"}
                 {:component :source-frontend
                  :path "bootstrap/uniform/src/uniform/compiler/l1_c2_surface_syntax_reader.uform"}
                 {:component :syntax-object-model
                  :path "bootstrap/uniform/src/uniform/compiler/c3_syntax_object_model.uform"}
                 {:component :macro-expansion
                  :path "language/compiler/src/uniform/compiler/c4_macro_expansion_engine.uform"}
                 {:component :name-resolution
                  :path "language/compiler/src/uniform/compiler/c5_name_resolution_namespace_analyzer.uform"}
                 {:component :core-semantics
                  :path "language/compiler/src/uniform/compiler/l2_core_language_semantics.uform"}
                 {:component :core-lowering
                  :path "language/compiler/src/uniform/compiler/c6_core_lowering_engine.uform"}
                 {:component :type-checker
                  :path "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform"}
                 {:component :effect-checker
                  :path "language/compiler/src/uniform/compiler/c8_effect_checker_engine.uform"}
                 {:component :ownership-checker
                  :path "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"}
                 {:component :safety-analysis
                  :path "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"}
                 {:component :mir-specification
                  :path "language/compiler/src/uniform/compiler/c11_mir_specification.uform"}
                 {:component :domain-ir-architecture
                  :path "language/compiler/src/uniform/compiler/c12_domain_ir_architecture.uform"}
                 {:component :mir-optimization
                  :path "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"}
                 {:component :target-lowering
                  :path "language/compiler/src/uniform/compiler/c14_target_lowering_architecture.uform"}
                 {:component :compiler-diagnostics
                  :path "bootstrap/uniform/src/uniform/compiler/c15_compiler_diagnostics.uform"}
                 {:component :incremental-compilation
                  :path "language/compiler/src/uniform/compiler/c16_incremental_compilation_design.uform"}
                 {:component :compiler-plugin-pass-api
                  :path "language/compiler/src/uniform/compiler/c17_compiler_plugin_pass_api.uform"}
                 {:component :compiler-verification
                  :path "language/compiler/src/uniform/compiler/c18_compiler_verification_pass_correctness.uform"}
                 {:component :backend-interface
                  :path "language/compiler/src/uniform/backend/b1_backend_interface_specification.uform"}
                 {:component :c-backend
                  :path "language/compiler/src/uniform/backend/b2_c_backend_design.uform"}
                 {:component :llvm-backend
                  :path "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform"}
                 {:component :wasm-backend
                  :path "language/compiler/src/uniform/backend/b4_wasm_backend_design.uform"}
                 {:component :jvm-backend
                  :path "language/compiler/src/uniform/backend/b5_jvm_backend_design.uform"}
                 {:component :js-ts-backend
                  :path "language/compiler/src/uniform/backend/b6_javascript_typescript_backend_design.uform"}
                 {:component :mlir-backend
                  :path "language/compiler/src/uniform/backend/b7_mlir_backend_design.uform"}
                 {:component :gpu-backend
                  :path "language/compiler/src/uniform/backend/b8_gpu_backend_design.uform"}
                 {:component :hdl-backend
                  :path "language/compiler/src/uniform/backend/b9_hdl_backend_design.uform"}
                 {:component :workflow-backend
                  :path "language/compiler/src/uniform/backend/b10_workflow_graph_backend_design.uform"}
                 {:component :query-backend
                  :path "language/compiler/src/uniform/backend/b11_query_relational_backend_design.uform"}
                 {:component :mobile-backend
                  :path "language/compiler/src/uniform/backend/b12_mobile_backend_design.uform"}
                 {:component :compiler-source-inventory
                  :path p15-s23-compiler-source-path}]
                :required-evidence (vec (p15-s23-required-evidence-keys))
                :self-hosting-claims
                {:full-language-compiler-self-hosted? true
                 :clojure-seed-retired? true}
                :seed-boundary {:still-trusted? false}}
    :expected-diagnostic "P15S23C005"}])

(defn p15-s23-compiler-source-rejected-records
  [source-path]
  (mapv (fn [{:keys [fixture candidate expected-diagnostic]}]
          (let [diagnostics
                (p15-s23-compiler-source-inventory-diagnostics
                 source-path candidate)]
            {:fixture fixture
             :status :rejected
             :expected-diagnostic expected-diagnostic
             :diagnostics diagnostics}))
        p15-s23-compiler-source-rejected-candidates))

(defn p15-s23-compiler-source-inventory-proof
  [artifact]
  (let [compiler-stage (:compiler-stage artifact)
        diagnostics
        (set (map :diagnostic
                  (get-in artifact
                          [:p15-s23-compiler-source-inventory-diagnostic-stream
                           :diagnostics])))
        rejected-diagnostics
        (set (mapcat #(map :diagnostic (:diagnostics %))
                     (:rejected-p15-s23-compiler-source-fixtures artifact)))]
    {:compiler-source-authored-in-uniform? true
     :status :in-progress
     :task "P15-S23"
     :canonical-pipeline-covered?
     (= p15-s23-canonical-compiler-pipeline
        (:canonical-pipeline compiler-stage))
     :source-inventory-covered?
     (= p15-s23-compiler-source-components
        (set (map :component (:source-inventory artifact))))
     :required-evidence-enumerated?
     (= (p15-s23-required-evidence-keys)
        (set (:required-evidence compiler-stage)))
     :does-not-claim-full-self-hosting?
     (false? (get-in compiler-stage
                     [:self-hosting-claims
                      :full-language-compiler-self-hosted?]))
     :does-not-claim-clojure-seed-retirement?
     (false? (get-in compiler-stage
                     [:self-hosting-claims :clojure-seed-retired?]))
     :seed-boundary-explicit?
     (true? (get-in compiler-stage [:seed-boundary :still-trusted?]))
     :rejected-candidates-covered?
     (set/subset? (set p15-s23-compiler-source-inventory-diagnostic-ids)
                  rejected-diagnostics)
     :diagnostics-covered?
     (= (set p15-s23-compiler-source-inventory-diagnostic-ids)
        diagnostics)
     :limitations
     {:full-language-compiler-self-hosted? false
      :clojure-seed-retired? false
      :compiles-whole-claimed-subset? false
      :nontrivial-uniform-app-through-self-hosted-toolchain? false
      :next-required-capability
      :implement_compiler_stage_from_this_source_inventory}}))
