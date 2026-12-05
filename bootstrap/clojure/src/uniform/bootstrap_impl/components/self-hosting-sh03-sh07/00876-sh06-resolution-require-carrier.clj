(defn
 sh06-resolution-require-carrier!
 [source-path carrier value]
 (uniform.resolution/require-carrier!
  source-path
  carrier
  value
  (resolution-stage-operations)))

(defn
 sh06-resolution-digest-reference
 [value]
 (uniform.resolution/digest-reference value))

(defn
 sh06-resolution-resolve-declared-id!
 [source-path value resolved-digests slot]
 (uniform.resolution/resolve-declared-id!
  source-path
  value
  resolved-digests
  slot
  (resolution-stage-operations)))

(defn
 sh06-resolution-resolve-record-binding-id!
 [source-path record resolved-digests slot]
 (uniform.resolution/resolve-record-binding-id!
  source-path
  record
  resolved-digests
  slot
  (resolution-stage-operations)))

(defn
 sh06-resolution-resolve-analysis!
 ([source-path raw-analysis resolved-digests]
  (uniform.resolution/resolve-analysis!
   source-path
   raw-analysis
   resolved-digests
   (resolution-stage-operations)))
 ([source-path
   raw-analysis
   resolved-digests
   allow-pending-artifact-id?]
  (uniform.resolution/resolve-analysis!
   source-path
   raw-analysis
   resolved-digests
   allow-pending-artifact-id?
   (resolution-stage-operations))))

(defn
 sh06-resolution-resolve-digest-requests!
 [source-path raw-analysis digest-requests]
 (uniform.resolution/resolve-digest-requests!
  source-path
  raw-analysis
  digest-requests
  (resolution-stage-operations)))

(defn
 sh06-resolution-raise-rejection!
 [source-path template]
 (uniform.resolution/raise-rejection!
  source-path
  template
  (resolution-stage-operations)))

(defn
 sh06-resolution-run-request!
 [source-path binding request]
 (uniform.resolution/run-request!
  source-path
  binding
  request
  (resolution-stage-operations)))

(defn
 sh06-resolution-order-compatibility
 [order]
 (uniform.resolution/order-compatibility order))
