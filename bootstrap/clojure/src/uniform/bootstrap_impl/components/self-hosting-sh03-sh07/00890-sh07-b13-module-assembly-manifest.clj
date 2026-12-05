(defn
 sh07-b13-module-assembly-manifest
 [lineage fragment-manifest]
 (uniform.checked-core/module-assembly-manifest
  lineage
  fragment-manifest
  (checked-core-stage-operations)))

(defn-
 sh07-core-request-from-verified-upstream
 [resolution-artifact upstream-verification]
 (#'uniform.checked-core/request-from-verified-upstream
  resolution-artifact
  upstream-verification
  (checked-core-stage-operations)))

(defn
 sh07-core-authenticated-request
 ([resolution-artifact]
  (uniform.checked-core/authenticated-request
   resolution-artifact
   (checked-core-stage-operations)))
 ([resolution-artifact context]
  (uniform.checked-core/authenticated-request
   resolution-artifact
   context
   (checked-core-stage-operations)))
 ([resolution-artifact context invocation]
  (uniform.checked-core/authenticated-request
   resolution-artifact
   context
   invocation
   (assoc (checked-core-stage-operations)
          :sh03-reader-authenticated-envelope-options
          (fn [source-path selected-invocation]
            (sh03-reader-authenticated-envelope-options
             source-path
             (if (map? selected-invocation)
               (dissoc selected-invocation :macro-source-mode)
               selected-invocation)))))))
(defn
 sh07-core-digest-reference-ordinal
 [value]
 (uniform.checked-core/digest-reference-ordinal
  value
  (checked-core-stage-operations)))

(defn
 sh07-core-resolve-reference!
 [source-path value resolved-digests]
 (uniform.checked-core/resolve-reference!
  source-path
  value
  resolved-digests
  (checked-core-stage-operations)))

(defn
 sh07-core-resolve-reference-vector!
 [source-path values resolved-digests]
 (uniform.checked-core/resolve-reference-vector!
  source-path
  values
  resolved-digests
  (checked-core-stage-operations)))
(defn
 sh07-core-semantic-projection-id
 [value]
 (uniform.checked-core/semantic-projection-id
  value
  (checked-core-stage-operations)))

(defn
 sh07-core-semantic-binding
 [semantic-projection-id binding]
 (uniform.checked-core/semantic-binding
  semantic-projection-id
  binding
  (checked-core-stage-operations)))

(defn
 sh07-core-semantic-resolution
 [resolution]
 (uniform.checked-core/semantic-resolution
  resolution
  (checked-core-stage-operations)))

(defn
 sh07-core-semantic-var-reference
 [semantic-projection-id reference]
 (uniform.checked-core/semantic-var-reference
  semantic-projection-id
  reference
  (checked-core-stage-operations)))
