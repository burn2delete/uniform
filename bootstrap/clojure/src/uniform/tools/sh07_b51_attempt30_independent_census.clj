(ns uniform.tools.sh07-b51-attempt30-independent-census
  (:require [uniform.c2-artifact-identity.canonical :as canonical]
            [uniform.digest :as digest]
            [uniform.tools.sh07-b51-attempt32-materialize :as materialize]))

;; Ordered implementation files retain this namespace and its API.
(load
 "/uniform/tools/sh07_b51_attempt30_independent_census/01-input-keys"
 "/uniform/tools/sh07_b51_attempt30_independent_census/02-certificate-profile-within"
 "/uniform/tools/sh07_b51_attempt30_independent_census/03-instruction-children"
 "/uniform/tools/sh07_b51_attempt30_independent_census/04-check-and-derive-inputs"
 "/uniform/tools/sh07_b51_attempt30_independent_census/05-normalized-external-source-rows"
 "/uniform/tools/sh07_b51_attempt30_independent_census/06-category-rows"
 "/uniform/tools/sh07_b51_attempt30_independent_census/07-transcript-within"
 "/uniform/tools/sh07_b51_attempt30_independent_census/08-certificate-valid"
 "/uniform/tools/sh07_b51_attempt30_independent_census/09-valid-accepted-output")
