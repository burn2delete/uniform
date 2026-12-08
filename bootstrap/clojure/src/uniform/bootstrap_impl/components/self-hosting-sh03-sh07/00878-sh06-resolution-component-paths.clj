

(def sh06-resolution-component-paths
  [[:document-set [:document-set]]
   [:provenance [:provenance]]
   [:pass [:pass]]
   [:execution-boundary [:execution-boundary]]
   [:capability-based-proof [:capability-based-proof]]
   [:diagnostics [:diagnostics]]
   [:sh05-macro-artifact [:sh05-macro-artifact]]
   [:plan-binding [:uniform-resolution-boundary :plan-binding]]
   [:authenticated-resolution-request
    [:uniform-resolution-boundary :authenticated-resolution-request]]
   [:module-inputs [:uniform-resolution-boundary :module-inputs]]
   [:raw-template-result
    [:uniform-resolution-boundary :raw-template-result]]
   [:raw-analysis [:uniform-resolution-boundary :raw-analysis]]
   [:resolved-analysis [:uniform-resolution-boundary :resolved-analysis]]
   [:digest-requests [:uniform-resolution-boundary :digest-requests]]
   [:resolved-digests [:uniform-resolution-boundary :resolved-digests]]
   [:template-verification
    [:uniform-resolution-boundary :template-verification]]
   [:resolved-verification
    [:uniform-resolution-boundary :resolved-verification]]
   [:authenticated-envelope-descriptor
    [:uniform-resolution-boundary :authenticated-envelope-descriptor]]
   [:authenticated-envelope
    [:uniform-resolution-boundary :authenticated-envelope]]
   [:namespace-analysis [:namespace-analysis]]
   [:binding-table [:binding-table]]
   [:alias-table [:alias-table]]
   [:import-export-table [:import-export-table]]
   [:lexical-scope-graph [:lexical-scope-graph]]
   [:dependency-graph [:dependency-graph]]
   [:cross-profile-edge-report [:cross-profile-edge-report]]
   [:incremental-invalidation-keys [:incremental-invalidation-keys]]
   [:resolution-table [:resolution-table]]])

(defn sh06-resolution-carrier-validation
  ([value]
   (sh06-resolution-carrier-validation value (java.util.IdentityHashMap.)))
  ([value shared-passed]
   (p15-s23-trusted-carrier-validation value :default-only :hosted-initializer shared-passed)))

(defn sh06-resolution-component-validations
  ([artifact]
   (sh06-resolution-component-validations artifact (java.util.IdentityHashMap.)))
  ([artifact shared-passed]
   (into
    (sorted-map)
    (map
     (fn [[component path]]
       [component
        (sh06-resolution-carrier-validation
         (get-in artifact path) shared-passed)]))
    sh06-resolution-component-paths)))

(def sh06-resolution-pass-contract
  {:name :sh06-uniform-name-resolution
   :input :authenticated-sh05-expanded-syntax
   :output :authenticated-sh06-namespace-analysis
   :preserves [:source-spans :syntax-ids :macro-lineage
               :profile :target :effects :capabilities]
   :rejects c5-resolution-diagnostic-ids})

(def sh06-resolution-execution-boundary-contract
  {:resolution-authority :uniform
   :uniform-module 'uniform.resolution
   :plan-runner :clojure-stage0
   :digest-resolver :clojure-stage0
   :envelope-binder :clojure-stage0
   :compatibility-adapter :clojure-stage0
   :self-hosted? false})
