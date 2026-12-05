(ns uniform.tools.sh07-b51-attempt32-materialize
  "Pure V9 semantic materialization helpers loaded by the fresh M process only."
  (:require [uniform.tools.sh07-b51-v9-codec :as codec]))

;; Ordered implementation files retain this namespace and its API.
(load
 "/uniform/tools/sh07_b51_attempt32_materialize/01-fail"
 "/uniform/tools/sh07_b51_attempt32_materialize/02-stage-semantic-specs"
 "/uniform/tools/sh07_b51_attempt32_materialize/03-executable-top-level-forms"
 "/uniform/tools/sh07_b51_attempt32_materialize/04-measurement-specs-e3"
 "/uniform/tools/sh07_b51_attempt32_materialize/05-module-coordinate"
 "/uniform/tools/sh07_b51_attempt32_materialize/06-evaluation-index"
 "/uniform/tools/sh07_b51_attempt32_materialize/07-pre-stages"
 "/uniform/tools/sh07_b51_attempt32_materialize/08-carrier-measure")
