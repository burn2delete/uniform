(ns uniform.p18.t00.orchestration
  "P18-T00 command, artifact, and report orchestration over injected effects."
  (:require [uniform.p18.t00.parity :as parity]))

(defn accepted-extension-record
  [{:keys [semantic-summary bootstrap-shell release-shell read-edn-stdout
           compile-artifact-source-path]}
   {:keys [uniform bootstrap-output-prefix release-output-prefix]
    :as fixture}]
  (let [bootstrap-uniform-output (str bootstrap-output-prefix "-uniform")
        release-uniform-output (str release-output-prefix "-uniform")
        uniform-summary (semantic-summary uniform)
        uniform-check (bootstrap-shell "clojure" "-M:uniform" "check" uniform)
        uniform-run (bootstrap-shell "clojure" "-M:uniform" "run" uniform)
        uniform-run-compiled (bootstrap-shell "clojure" "-M:uniform"
                                                "run-compiled" uniform)
        uniform-compile (bootstrap-shell "clojure" "-M:uniform" "compile"
                                         uniform "-o" bootstrap-uniform-output)
        uniform-compile-artifact (read-edn-stdout uniform-compile)
        uniform-exec (bootstrap-shell bootstrap-uniform-output)
        release-uniform-check (release-shell "bin/uniform" "check" uniform)
        release-uniform-run (release-shell "bin/uniform" "run" uniform)
        release-uniform-compile (release-shell "bin/uniform" "compile"
                                               uniform "-o"
                                               release-uniform-output)
        release-uniform-artifact (read-edn-stdout release-uniform-compile)
        release-uniform-source-path
        (compile-artifact-source-path release-uniform-artifact)
        release-uniform-exec (release-shell release-uniform-output)
        results [uniform-check uniform-run uniform-run-compiled uniform-compile
                 uniform-exec release-uniform-check release-uniform-run
                 release-uniform-compile release-uniform-exec]]
    (parity/accepted-extension-record
     fixture
     {:uniform-summary uniform-summary
      :uniform-check uniform-check
      :uniform-run uniform-run
      :uniform-run-compiled uniform-run-compiled
      :uniform-compile uniform-compile
      :uniform-compile-artifact uniform-compile-artifact
      :uniform-exec uniform-exec
      :release-uniform-check release-uniform-check
      :release-uniform-run release-uniform-run
      :release-uniform-compile release-uniform-compile
      :release-uniform-source-path release-uniform-source-path
      :release-uniform-exec release-uniform-exec
      :results results})))

(defn rejected-extension-record
  [{:keys [bootstrap-shell release-shell]}
   {:keys [uniform output-prefix] :as fixture}]
  (let [bootstrap-uniform
        (bootstrap-shell "clojure" "-M:uniform" "run-compiled" uniform)
        release-uniform
        (release-shell "bin/uniform" "compile" uniform
                       "-o" (str output-prefix "-uniform"))]
    (parity/rejected-extension-record
     fixture
     {:bootstrap-uniform bootstrap-uniform
      :release-uniform release-uniform})))

(defn canonical-source-extensions-artifact!
  [{:keys [write-final-release-artifacts! accepted-fixtures
           rejected-fixtures accepted-extension-record
           rejected-extension-record capability-proof artifact-id]}]
  (write-final-release-artifacts!)
  (let [accepted (mapv accepted-extension-record accepted-fixtures)
        rejected (mapv rejected-extension-record rejected-fixtures)
        artifact-base
        {:kind :uniform/p18-t00-canonical-source-extensions-proof
         :task "P18-T00"
         :status :complete
         :phase :binary-distribution-and-seedless-release
         :source-extension-contract
         {:canonical-extensions [".uform"]
          :uniform-source-kind :uniform-branded-source
          :deprecation-warnings? false
          :compatibility-warnings? false}
         :accepted-extension-parity accepted
         :rejected-extension-parity rejected
         :governing-documents ["C2" "C15" "PKG3" "PKG10" "PKG12"
                               "T1" "BOOT7" "BOOT8" "D9"]
         :diagnostics []}
        proof (capability-proof artifact-base)]
    (assoc artifact-base
           :capability-based-proof proof
           :artifact-id
           (artifact-id (assoc artifact-base :capability-based-proof proof)))))

(defn write-canonical-source-extension-artifacts!
  [{:keys [artifact! artifact-dir report-path ensure-dir! report-parent
           write-edn! write-report! report-markdown]}]
  (let [artifact (artifact!)]
    (ensure-dir! artifact-dir)
    (ensure-dir! report-parent)
    (write-edn!
     (str artifact-dir "/p18-t00-canonical-source-extensions-proof.edn")
     artifact)
    (write-edn!
     (str artifact-dir "/p18-t00-accepted-extension-parity.edn")
     (:accepted-extension-parity artifact))
    (write-edn!
     (str artifact-dir "/p18-t00-rejected-extension-parity.edn")
     (:rejected-extension-parity artifact))
    (write-report! report-path (report-markdown artifact))
    artifact))
