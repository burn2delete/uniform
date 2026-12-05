(def p15-s23-b3-llvm-scalar-types uniform.backend.llvm/scalar-types)

(def p15-s23-b3-llvm-forward-opcodes uniform.backend.llvm/forward-opcodes)

(def p15-s23-b3-llvm-comparison-opcodes uniform.backend.llvm/comparison-opcodes)

(def p15-s23-b3-llvm-supported-opcodes uniform.backend.llvm/supported-opcodes)

(defn p15-s23-b3-llvm-signed-i64?
  [value]
  (uniform.backend.llvm/signed-i64? value))

(defn p15-s23-b3-llvm-block-order
  [mir function]
  (uniform.backend.llvm/block-order mir function))

(defn p15-s23-b3-llvm-operation-sequence
  [function block-order]
  (uniform.backend.llvm/operation-sequence function block-order))

(defn p15-s23-b3-llvm-block-labels
  [block-order]
  (uniform.backend.llvm/block-labels block-order))

(defn p15-s23-b3-llvm-operation-reference-allowed?
  [operation operand-id by-id position-by-id block-labels]
  (uniform.backend.llvm/operation-reference-allowed? operation operand-id by-id position-by-id block-labels))

(defn p15-s23-b3-llvm-operation-rejection
  ([operations operation]
   (uniform.backend.llvm/operation-rejection #'p15-s23-b3-llvm-operation-rejection #'p15-s23-b3-llvm-block-labels #'p15-s23-b3-llvm-supported-opcodes #'p15-s23-b3-llvm-signed-i64? #'p15-s23-b3-llvm-forward-opcodes #'p15-s23-b3-llvm-operation-reference-allowed? #'p15-s23-b3-llvm-scalar-types #'p15-s23-b3-llvm-comparison-opcodes operations operation))
  ([operations operation block-labels]
   (uniform.backend.llvm/operation-rejection #'p15-s23-b3-llvm-operation-rejection #'p15-s23-b3-llvm-block-labels #'p15-s23-b3-llvm-supported-opcodes #'p15-s23-b3-llvm-signed-i64? #'p15-s23-b3-llvm-forward-opcodes #'p15-s23-b3-llvm-operation-reference-allowed? #'p15-s23-b3-llvm-scalar-types #'p15-s23-b3-llvm-comparison-opcodes operations operation block-labels)))
