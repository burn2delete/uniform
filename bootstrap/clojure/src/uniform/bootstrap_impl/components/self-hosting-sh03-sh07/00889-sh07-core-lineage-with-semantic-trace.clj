

(defn-
 sh07-core-lineage-with-semantic-trace
 [resolution-artifact semantic-trace]
 (#'uniform.checked-core/lineage-with-semantic-trace
  resolution-artifact
  semantic-trace
  (checked-core-stage-operations)))

(defn
 sh07-core-lineage
 [resolution-artifact]
 (uniform.checked-core/lineage
  resolution-artifact
  (checked-core-stage-operations)))

(defn
 sh07-core-projection-binding-input
 [request]
 (uniform.checked-core/projection-binding-input
  request
  (checked-core-stage-operations)))

(defn
 sh07-b13-alias-name
 [resolution]
 (uniform.checked-core/alias-name
  resolution
  (checked-core-stage-operations)))

(defn
 sh07-b13-fragment-record
 [lineage module ordinal tree bindings resolutions aliases]
 (uniform.checked-core/fragment-record
  lineage
  module
  ordinal
  tree
  bindings
  resolutions
  aliases
  (checked-core-stage-operations)))

(defn
 sh07-b13-fragment-manifest
 [lineage module trees bindings resolutions aliases]
 (uniform.checked-core/fragment-manifest
  lineage
  module
  trees
  bindings
  resolutions
  aliases
  (checked-core-stage-operations)))

(defn
 sh07-b13-binding-order
 [module trees bindings]
 (uniform.checked-core/binding-order
  module
  trees
  bindings
  (checked-core-stage-operations)))

(defn
 sh07-b13-fragment-coverage
 [module forms bindings resolutions fragment-manifest]
 (uniform.checked-core/fragment-coverage
  module
  forms
  bindings
  resolutions
  fragment-manifest
  (checked-core-stage-operations)))