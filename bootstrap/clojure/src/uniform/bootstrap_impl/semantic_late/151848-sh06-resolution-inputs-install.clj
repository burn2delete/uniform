; Compatibility installation; lexical algorithms live in uniform.resolution.
(defn
 sh06-resolution-analysis-inputs
 [module sh05-artifact overrides]
 (uniform.resolution/analysis-inputs
  module
  sh05-artifact
  overrides
  (resolution-stage-operations)))
