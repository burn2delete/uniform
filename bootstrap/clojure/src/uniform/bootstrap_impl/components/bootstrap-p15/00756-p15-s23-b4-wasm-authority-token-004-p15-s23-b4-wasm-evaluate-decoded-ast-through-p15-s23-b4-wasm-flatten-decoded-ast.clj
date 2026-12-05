(let [p15-s23-b4-wasm-authority-token (nth __uniform_bootstrap_lexical_values_136338 0)
      p15-s23-b4-wasm-node-state (nth __uniform_bootstrap_lexical_values_136338 1)]
(defn p15-s23-b4-wasm-evaluate-decoded-ast
  [ast locals stack]
  (uniform.backend.wasm/evaluate-decoded-ast
   #'p15-s23-b4-wasm-evaluate-decoded-ast
   ast locals stack))

(defn p15-s23-b4-wasm-flatten-decoded-ast
  [ast]
  (uniform.backend.wasm/flatten-decoded-ast
   #'p15-s23-b4-wasm-flatten-decoded-ast
   ast)))
