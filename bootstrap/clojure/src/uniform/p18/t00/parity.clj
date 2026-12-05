(ns uniform.p18.t00.parity
  "Pure P18-T00 accepted and rejected command parity projections."
  (:require [clojure.string :as str]
            [uniform.p18.t00.semantics :as semantics]))

(def ^:private path-specific-summary-keys
  [:source-path :source-extension :source-kind :source-unit-path
   :source-unit-kind :reader-source-path :reader-source-map-path])

(defn- semantic-core
  [summary]
  (apply dissoc summary path-specific-summary-keys))

(defn accepted-extension-record
  [{:keys [uniform expected-stdout bootstrap-module release-module]}
   {:keys [uniform-summary uniform-check
           uniform-run uniform-run-compiled
           uniform-compile uniform-compile-artifact
           uniform-exec
           release-uniform-check release-uniform-run
           release-uniform-compile
           release-uniform-source-path
           release-uniform-exec results]}]
  (let [semantic-equivalent?
        (map? (semantic-core uniform-summary))
        provenance-preserved?
        (and (= uniform (get-in uniform-compile-artifact [:source :path]))
             (= uniform release-uniform-source-path)
             (= uniform (:source-unit-path uniform-summary))
             (= uniform (:reader-source-map-path uniform-summary)))]
    {:uniform-source uniform
     :expected-stdout expected-stdout
     :bootstrap-module bootstrap-module
     :release-module release-module
     :uniform-summary uniform-summary
     :bootstrap-check-parity?
     (and (zero? (:exit uniform-check))
          (= (:out uniform-check)
             (str "uniform stage0 check passed: " bootstrap-module "\n")))
     :bootstrap-run-parity?
     (and (= expected-stdout (:out uniform-run))
          (zero? (:exit uniform-run)))
     :bootstrap-compile-parity?
     (and (zero? (:exit uniform-compile))
          (= expected-stdout (:out uniform-exec)))
     :bootstrap-run-compiled-parity?
     (and (= expected-stdout (:out uniform-run-compiled))
          (zero? (:exit uniform-run-compiled)))
     :release-check-parity?
     (and (zero? (:exit release-uniform-check))
          (str/includes? (:out release-uniform-check) " check passed: "))
     :release-run-parity?
     (and (= expected-stdout (:out release-uniform-run))
          (zero? (:exit release-uniform-run)))
     :release-compile-parity?
     (and (zero? (:exit release-uniform-compile))
          (= expected-stdout (:out release-uniform-exec)))
     :semantic-equivalent? semantic-equivalent?
     :provenance-preserves-actual-extension? provenance-preserved?
     :no-deprecation-or-compatibility-warning?
     (not-any? semantics/output-has-warning? results)
     :bootstrap-compile-provenance
     {:uniform (get-in uniform-compile-artifact [:source :path])}
     :release-compile-provenance
     {:uniform release-uniform-source-path}
     :matches-expected?
     (and semantic-equivalent?
          provenance-preserved?
          (not-any? semantics/output-has-warning? results)
          (every? zero? (map :exit results)))}))

(defn rejected-extension-record
  [{:keys [uniform expected-diagnostic]}
   {:keys [bootstrap-uniform release-uniform]
    :as results-by-command}]
  (let [results (mapv results-by-command
                      [:bootstrap-uniform :release-uniform])]
    {:uniform-source uniform
     :expected-diagnostic expected-diagnostic
     :bootstrap-diagnostic-parity?
     (and (= 1 (:exit bootstrap-uniform))
          (str/includes? (:err bootstrap-uniform) expected-diagnostic))
     :release-diagnostic-parity?
     (and (= 1 (:exit release-uniform))
          (str/includes? (:err release-uniform) expected-diagnostic))
     :no-deprecation-or-compatibility-warning?
     (not-any? semantics/output-has-warning? results)
     :matches-expected?
     (and (= 1 (:exit bootstrap-uniform) (:exit release-uniform))
          (every? #(str/includes? (:err %) expected-diagnostic) results)
          (not-any? semantics/output-has-warning? results))}))
