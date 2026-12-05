(defn
 sh07-core-request-preflight!
 [request]
 (uniform.checked-core/request-preflight!
  request
  (checked-core-stage-operations)))
