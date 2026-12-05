

(defn
 sh07-core-children
 [value]
 (uniform.checked-core/children value (checked-core-stage-operations)))

(defn
 sh07-core-decimal-descriptor
 [source-path value evidence projection-form-id]
 (uniform.checked-core/decimal-descriptor
  source-path
  value
  evidence
  projection-form-id
  (checked-core-stage-operations)))

(defn
 sh07-core-decimal-evidence
 [resolution-artifact]
 (uniform.checked-core/decimal-evidence
  resolution-artifact
  (checked-core-stage-operations)))

(defn
 sh07-core-projected-form-id
 [source-revision-id root-syntax-id path kind]
 (uniform.checked-core/projected-form-id
  source-revision-id
  root-syntax-id
  path
  kind
  (checked-core-stage-operations)))

(defn
 sh07-core-projected-syntax-id
 [source-revision-id root-syntax-id path kind trace]
 (uniform.checked-core/projected-syntax-id
  source-revision-id
  root-syntax-id
  path
  kind
  trace
  (checked-core-stage-operations)))

(defn-
 sh07-core-projected-source-mismatch
 [source target]
 (#'uniform.checked-core/projected-source-mismatch
  source
  target
  (checked-core-stage-operations)))

(defn
 sh07-core-neutral-value
 ([source-path
   source-revision-id
   root-syntax-id
   path
   decimal-evidence
   value]
  (uniform.checked-core/neutral-value
   source-path
   source-revision-id
   root-syntax-id
   path
   decimal-evidence
   value
   (checked-core-stage-operations)))
 ([source-path
   source-revision-id
   root-syntax-id
   path
   decimal-evidence
   value
   source-occurrences]
  (uniform.checked-core/neutral-value
   source-path
   source-revision-id
   root-syntax-id
   path
   decimal-evidence
   value
   source-occurrences
   (checked-core-stage-operations))))

(defn
 sh07-core-macro-trace
 [lineage sh05-step]
 (uniform.checked-core/macro-trace
  lineage
  sh05-step
  (checked-core-stage-operations)))

(defn
 sh07-core-root-syntax-id
 [source-revision-id ordinal form]
 (uniform.checked-core/root-syntax-id
  source-revision-id
  ordinal
  form
  (checked-core-stage-operations)))

(defn
 sh07-core-decimal-evidence-complete!
 [source-path decimal-evidence]
 (uniform.checked-core/decimal-evidence-complete!
  source-path
  decimal-evidence
  (checked-core-stage-operations)))

(defn
 sh07-core-semantic-macro-trace
 [trace]
 (uniform.checked-core/semantic-macro-trace
  trace
  (checked-core-stage-operations)))
