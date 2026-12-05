

(def p15-s23-c11-mir-block-keys uniform.mir/block-keys)

(def p15-s23-c11-mir-operation-keys uniform.mir/operation-keys)

(def p15-s23-c11-mir-terminator-keys uniform.mir/terminator-keys)

(defn p15-s23-c11-mir-validate-module-envelope!
  [source-path checked-core mir]
  (uniform.mir/validate-module-envelope!
   {:entry-parameter! #'p15-s23-c11-mir-entry-parameter!
    :module-keys p15-s23-c11-mir-module-keys
    :function-keys p15-s23-c11-mir-function-keys
    :require! #'p15-s23-c11-mir-require!
    :require-strict-structure! #'p15-s23-c11-mir-require-strict-structure!
    :pass-contract-record #'p15-s23-c11-mir-pass-contract-record}
   source-path checked-core mir))
