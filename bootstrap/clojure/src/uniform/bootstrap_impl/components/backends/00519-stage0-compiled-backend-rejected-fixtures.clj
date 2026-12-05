

(def stage0-compiled-backend-rejected-fixtures
  [{:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-unverified-input.uform"
    :diagnostic "B1-INPUT"
    :rejected-behavior :real_backend_claim_from_unverified_input}
   {:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-jvm-manifest.uform"
    :diagnostic "B5-MANIFEST"
    :rejected-behavior :incomplete_jvm_artifact_manifest}
   {:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-jvm-null.uform"
    :diagnostic "B5-NULL"
    :rejected-behavior :unchecked_jvm_null_flow}
   {:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-provenance.uform"
    :diagnostic "B13-PROVENANCE"
    :rejected-behavior :backend_artifact_missing_provenance}
   {:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-release.uform"
    :diagnostic "B13-RELEASE"
    :rejected-behavior :release_grade_artifact_from_development_evidence}
   {:fixture "bootstrap/clojure/fixtures/rejected/core-app-backend-conformance.uform"
    :diagnostic "B14-ARTIFACT"
    :rejected-behavior :invalid_backend_artifact_manifest_validation}])