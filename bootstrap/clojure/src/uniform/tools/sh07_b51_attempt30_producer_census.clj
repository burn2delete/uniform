(ns uniform.tools.sh07-b51-attempt30-producer-census
  "Offline source-first exhaustive census checker for SH-07 B51 Attempt 30.

  This namespace is intentionally self-contained.  It shares only the
  repository's canonical reader encoding and SHA-256 scalar primitive.  In
  particular it does not call the Attempt-28 census, carrier traversal,
  reachability, row, normalization, or digest-schedule implementation."
  (:require [clojure.set :as set]
            [uniform.c2-artifact-identity.canonical :as canonical]
            [uniform.digest :as digest]
            [uniform.tools.sh07-b51-attempt32-materialize :as materialize]))

;; Ordered implementation files retain this namespace and its API.
(load
 "/uniform/tools/sh07_b51_attempt30_producer_census/01-input-keys"
 "/uniform/tools/sh07_b51_attempt30_producer_census/02-value-profile"
 "/uniform/tools/sh07_b51_attempt30_producer_census/03-source-indexes"
 "/uniform/tools/sh07_b51_attempt30_producer_census/04-scan-m2"
 "/uniform/tools/sh07_b51_attempt30_producer_census/05-validate-envelope"
 "/uniform/tools/sh07_b51_attempt30_producer_census/06-validate-builtin-parity"
 "/uniform/tools/sh07_b51_attempt30_producer_census/07-category-product"
 "/uniform/tools/sh07_b51_attempt30_producer_census/08-builtin-commitments"
 "/uniform/tools/sh07_b51_attempt30_producer_census/09-certificate-valid"
 "/uniform/tools/sh07_b51_attempt30_producer_census/10-produce-accepted")
