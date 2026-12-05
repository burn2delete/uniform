(defn p15-s23-b3-llvm-evaluate-operations
  [operations]
  (uniform.backend.llvm/evaluate-operations #'p15-s23-b3-llvm-forward-opcodes operations))

(defn p15-s23-b3-llvm-scalar-exit-code
  [value]
  (uniform.backend.llvm/scalar-exit-code value))
