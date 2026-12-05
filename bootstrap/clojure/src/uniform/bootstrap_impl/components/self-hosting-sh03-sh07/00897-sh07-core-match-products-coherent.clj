

(defn
 sh07-core-match-products-coherent?
 [core]
 (uniform.checked-core/match-products-coherent?
  core
  (checked-core-stage-operations)))

(defn
 sh07-core-verification-checks
 [artifact expected upstream-verification]
 (uniform.checked-core/verification-checks
  artifact
  expected
  upstream-verification
  (checked-core-stage-operations)))

(defn
 sh07-core-proof-from-checks
 [checks]
 (uniform.checked-core/proof-from-checks
  checks
  (checked-core-stage-operations)))

(defn
 sh07-core-exact-comparison-value
 [value]
 (uniform.checked-core/exact-comparison-value
  value
  (checked-core-stage-operations)))