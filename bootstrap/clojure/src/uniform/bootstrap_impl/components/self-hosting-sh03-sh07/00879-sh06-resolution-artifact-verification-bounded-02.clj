
(defn-
 sh06-resolution-artifact-verification-bounded*
 ([artifact construction?]
  (sh06-resolution-artifact-verification-bounded*
   artifact
   construction?
   :uniform.bootstrap/legacy))
 ([artifact construction? context]
  (#'uniform.resolution/verify-current*
   artifact
   construction?
   context
   (resolution-stage-operations))))
