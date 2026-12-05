

;; ---------------------------------------------------------------------------
;; Authentic C11 -> C13 -> C14 -> B1 packet for bounded LLVM
;; ---------------------------------------------------------------------------

(def p15-s23-c13-source-relative-path
  "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform")
(def p15-s23-c14-source-relative-path
  "language/compiler/src/uniform/compiler/c14_target_lowering_architecture.uform")
(def p15-s23-b1-source-relative-path
  "language/compiler/src/uniform/backend/b1_backend_interface_specification.uform")

(def p15-s23-c13-source-byte-count 175334)
(def p15-s23-c13-expected-source-content-hash
  "sha256:2563969d466b74f2eea9f4477a3b1d8c8bdb80f9d7f18b93187e5907ae69de2e")
(def p15-s23-c13-expected-plan-semantic-hash
  "sha256:3ca443670addd91ff7e271b29f5e0e22f19b2bb9dd4df38154e31e04d794fb5f")
(def p15-s23-c13-expected-functions-semantic-hash
  "sha256:3f32029679ca91ca0e8da01f0e326f624adaa42a46b00df17007624918478204")
(def p15-s23-c13-expected-builder-semantic-hash
  "sha256:91f68328307a940c1e1bc5c6ea9d5c0c2a90bedd057c55c49f0fc9955e8cdae3")
(def p15-s23-c13-builder-function
  'c13-build-bounded-identity-optimized-mir)
(def p15-s23-c13-required-functions
  {'c13-bounded-identity-input-valid?
   {:arity 2 :params ['mir 'evidence]}
   'c13-operation-ids
   {:arity 2 :params ['instructions 'result]}
   'c13-operation-order-from-blocks
   {:arity 3 :params ['blocks 'block-order 'result]}
   'c13-bounded-operation-count?
   {:arity 1 :params ['mir]}
   'c13-bounded-operation-order
   {:arity 1 :params ['mir]}
   'c13-unique-operation-ids?
   {:arity 2 :params ['operation-ids 'seen]}
   'c13-bounded-mir-operation-shape-valid?
   {:arity 2 :params ['mir 'operation-order]}
   'c13-build-bounded-identity-optimized-mir
   {:arity 2 :params ['mir 'evidence]}
   'sh16-c13-evidence-input-valid?
   {:arity 1 :params ['request]}
   'sh16-build-c13-evidence-boundary
   {:arity 1 :params ['request]}
   'sh16-verify-c13-evidence-boundary
   {:arity 2 :params ['request 'candidate]}})

(def p15-s23-c14-source-byte-count 217401)
(def p15-s23-c14-expected-source-content-hash
  "sha256:6b379e842842fe3254f4f30cea499a44e0dcb992baeaa701d93b40f0ff277f02")
(def p15-s23-c14-expected-plan-semantic-hash
  "sha256:4f99da2865ca59349ea873bf96511960c1c80a6fc572d92a390323bfa5517589")
(def p15-s23-c14-expected-functions-semantic-hash
  "sha256:8c0e7f82172fc104ee4debaa6a0991018ca8076c8c50c8e2c00dc60d676e0980")
(def p15-s23-c14-expected-builder-semantic-hash
  "sha256:982cf0d77a2026c55699d3ac44a0d0d9f0b29f1a214e2b54ab9bc2d97c5ab5b7")
(def p15-s23-c14-builder-function
  'c14-build-bounded-llvm-lowering-record)
(def p15-s23-c14-required-functions
  {'c14-bounded-optimized-input-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-llvm-bounded-mir-surface-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-llvm-process-result-valid?
   {:arity 3 :params ['mir 'operations 'operations-by-id]}
   'c14-llvm-first-invalid-constant
   {:arity 1 :params ['operations]}
   'c14-bounded-policy-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-build-bounded-llvm-lowering-record
   {:arity 2 :params ['optimized 'policy]}})

(def p15-s23-c14-c-builder-function
  'c14-build-bounded-c-lowering-record)
(def p15-s23-c14-c-expected-builder-semantic-hash
  "sha256:3209bb1605d40c7a466a53eb01d6cf7a4d243210ce6a0c189ceb3b15564f09ee")
(def p15-s23-c14-c-required-functions
  {'c14-bounded-optimized-input-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-target-valid?
   {:arity 1 :params ['target]}
   'c14-c-dependencies-valid?
   {:arity 2 :params ['optimized 'dependencies]}
   'c14-c-bounded-mir-surface-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-target-envelope-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-policy-core-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-contract-bindings-match?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-policy-evidence-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-c-policy-scope-valid?
   {:arity 1 :params ['policy]}
   'c14-bounded-c-policy-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-build-bounded-c-lowering-record
   {:arity 2 :params ['optimized 'policy]}})

(def p15-s23-c14-wasm-builder-function
  'c14-build-bounded-wasm-lowering-record)
(def p15-s23-c14-wasm-expected-builder-semantic-hash
  "sha256:fe20574f102acb55063e64223715adf2e2fa40a25e9e147616ee554f9989b3fa")
(def p15-s23-c14-wasm-required-functions
  {'c14-bounded-optimized-input-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-wasm-target-valid? {:arity 1 :params ['target]}
   'c14-wasm-bounded-mir-surface-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-wasm-dependencies-valid?
   {:arity 2 :params ['optimized 'dependencies]}
   'c14-wasm-contract-bindings-match?
   {:arity 2 :params ['optimized 'policy]}
   'c14-wasm-policy-evidence-valid?
   {:arity 2 :params ['optimized 'policy]}
   'c14-wasm-policy-valid? {:arity 2 :params ['optimized 'policy]}
   'c14-wasm-first-invalid-constant {:arity 1 :params ['operations]}
   'c14-build-bounded-wasm-lowering-record
   {:arity 2 :params ['optimized 'policy]}})

(def p15-s23-b1-source-byte-count 149828)
(def p15-s23-b1-expected-source-content-hash
  "sha256:69bc3b356b9687a3ba839d8b078f7aff51bcb29f2d33b6f0cc2c9482938f5410")
(def p15-s23-b1-expected-plan-semantic-hash
  "sha256:9f6e095b79061119d9bbdeae40776656c40b822dbb67f2f5ead5104084a628eb")
(def p15-s23-b1-expected-functions-semantic-hash
  "sha256:6d81c3e571e8bbdde906b98d12e350f3626bad2c9851002a4c3bc3e5c1eec084")
(def p15-s23-b1-expected-builder-semantic-hash
  "sha256:53b3d1b61fc09ce735169ed5f5324bb2839da27a85862e471e7b7dfc0ebb4a33")
(def p15-s23-b1-builder-function
  'b1-build-bounded-llvm-authenticated-packet)
(def p15-s23-b1-required-functions
  {'b1-bounded-c14-input-valid?
   {:arity 1 :params ['lowering]}
   'b1-bounded-llvm-manifest-valid?
   {:arity 1 :params ['backend-manifest]}
   'b1-build-bounded-llvm-authenticated-packet
   {:arity 2 :params ['lowering 'backend-manifest]}})

(def p15-s23-b1-c-builder-function
  'b1-build-bounded-c-authenticated-packet)
(def p15-s23-b1-c-expected-builder-semantic-hash
  "sha256:9fa86940d7874c4260fea5e6c38bc6d01a5bbd3115bdd1e2c8c8d2bbf4d82760")
(def p15-s23-b1-c-required-functions
  {'b1-bounded-c14-c-input-valid?
   {:arity 1 :params ['lowering]}
   'b1-bounded-c-manifest-valid?
   {:arity 1 :params ['backend-manifest]}
   'b1-build-bounded-c-authenticated-packet
   {:arity 2 :params ['lowering 'backend-manifest]}})

(def p15-s23-b1-wasm-builder-function
  'b1-build-bounded-wasm-authenticated-packet)
(def p15-s23-b1-wasm-expected-builder-semantic-hash
  "sha256:e958c2fca6c24ef6eea840cd75b38137fe047cd06a49677175be70855f29e50d")
(def p15-s23-b1-wasm-required-functions
  {'b1-wasm-content-bindings-valid?
   {:arity 2 :params ['remaining 'bindings]}
   'b1-c14-wasm-target-valid? {:arity 1 :params ['target]}
   'b1-c14-wasm-contract-bindings-valid?
   {:arity 1 :params ['request]}
   'b1-c14-wasm-dependencies-valid? {:arity 1 :params ['request]}
   'b1-bounded-c14-wasm-request-valid? {:arity 1 :params ['request]}
   'b1-bounded-c14-wasm-eligibility-valid?
   {:arity 1 :params ['eligibility]}
   'b1-c14-wasm-source-rule-valid? {:arity 1 :params ['rule]}
   'b1-c14-wasm-payload-valid? {:arity 1 :params ['lowering]}
   'b1-bounded-c14-wasm-input-valid? {:arity 1 :params ['lowering]}
   'b1-bounded-wasm-manifest-valid?
   {:arity 1 :params ['backend-manifest]}
   'b1-build-bounded-wasm-authenticated-packet
   {:arity 2 :params ['lowering 'backend-manifest]}})

(def p15-s23-sh02-source-relative-path
  "language/compiler/src/uniform/compiler/authenticated_envelope.uform")
(def p15-s23-sh02-source-byte-count 61040)
(def p15-s23-sh02-expected-source-content-hash
  "sha256:aa427355dcdb34841ff18d778c4b6eb4a0311c0968c46726ba09d4ad43d4b55a")
(def p15-s23-sh02-expected-plan-semantic-hash
  "sha256:fc90cc4fa8bbe98eea17ace67b25be9797fbbda106b92880fe5cf8264804b4e3")
(def p15-s23-sh02-expected-plan-id
  "sha256:28dbe0cc99ddde9137de908cbd134be084ff605ce2d0f1f51c6ae89164bbeb3b")
(def p15-s23-sh02-expected-functions-semantic-hash
  "sha256:9c5a1c16d6bad0a6250d9c433630290287a890bef44830bf86fca9167ed18f77")
(def p15-s23-sh02-expected-builder-semantic-hash
  "sha256:244965b1403ba62a3b6354c55ef6533e8650c933b5c1367283a69072f5647267")
(def p15-s23-sh02-expected-verifier-semantic-hash
  "sha256:befc9da0b63fa181c52c76a95b7ae0b2eb0480962877d36539cb472479bec5c4")
(def p15-s23-sh02-expected-function-count 60)
(def p15-s23-sh02-builder-function
  'authenticated-envelope-build-template)
(def p15-s23-sh02-verifier-function
  'authenticated-envelope-verify-template)
(def p15-s23-sh02-required-functions
  {'authenticated-envelope-build-template
   {:arity 1 :params ['descriptor]}
   'authenticated-envelope-verify-template
   {:arity 3 :params ['descriptor 'artifact-template 'digest-requests]}})
