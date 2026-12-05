(defn
 sh04-syntax-registered-literal-projection-authentic?
 [c2-view uniform-boundary]
 (uniform.syntax/registered-literal-projection-authentic?
  c2-view
  uniform-boundary
  (syntax-stage-reader-view-operations)))
