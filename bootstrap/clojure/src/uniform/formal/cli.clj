(ns uniform.formal.cli
  "Source-only proof command. Reconstruct the complete judgment on every call.
  A receipt can invalidate a result, never supply one."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [uniform.bootstrap :as bootstrap]
            [uniform.formal.module :as module]))

(def ^:private usage
  "uniform prove PROOF.uform --request REQUEST.uform [--library LIB.uform]... [--replay RECEIPT.edn]")

(defn- parse! [[proof request-flag request & more]]
  (let [path? #(and (string? %) (not (str/blank? %)) (not (str/starts-with? % "-")))]
    (when-not (and (path? proof) (= "--request" request-flag) (path? request)
                   (even? (count more)))
      (module/fail! "B1-INPUT" usage))
    (reduce (fn [opts [k path]]
              (when-not (path? path) (module/fail! "B1-INPUT" usage))
              (case k
                "--library" (update opts :libraries conj path)
                "--replay" (if (:receipt opts)
                             (module/fail! "B1-INPUT" usage)
                             (assoc opts :receipt path))
                (module/fail! "B1-INPUT" usage)))
            {:proof proof :request request :libraries []} (partition 2 more))))

(defn- source-file [name]
  (let [resource (io/resource name)]
    (when-not (= "file" (some-> resource .getProtocol))
      (module/fail! "P12-TRUST" "Run this development command from a compiler source checkout"))
    (io/file (.toURI resource))))

(defn- adapters []
  ;; Snapshot the host sources involved in binding a request, decoding the
  ;; proof and reporting the result. They are part of the trust boundary.
  (into {} (for [name ["uniform/formal/module.clj" "uniform/formal/cli.clj"]]
             [name (module/sha (module/read-text! (source-file name)))])))

(defn- compiler! []
  ;; A proof directory is never a provider search path.
  (let [root (nth (iterate #(.getParentFile ^java.io.File %)
                           (source-file "uniform/formal/cli.clj")) 6)
        path (.getCanonicalPath (io/file root "language/compiler/src/uniform/formal/kernel.uform"))
        text (module/read-text! path)
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! path :jvm))
        plan (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter path text)]
    (when-not (and (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                   (true? (:compiler-artifact-plan? plan))
                   (= (module/sha text) (get-in plan [:source :sha256]))
                   (= {:module 'uniform.formal.kernel :profile :meta :target :jvm
                       :safety :safe :effects #{} :capabilities #{}}
                      (:module plan))
                   (= {:declared #{} :inferred #{} :capabilities #{}} (:effect-summary plan))
                   (zero? (get-in plan [:instruction-summary :lowering-boundary] 0)))
      (module/fail! "P12-TRUST" "Expected the pure Uniform proof checker plan"))
    plan))

(defn- recheck! [plan {:keys [request evidence definition-spans proof-spans inputs]}]
  (let [result (bootstrap/p15-s23-stage2-runtime-execute-function
                {:engine :uniform-formal-kernel :compiler-artifact-plan? true}
                plan 'replay [request evidence])]
    (when-let [id (:diagnostic result)]
      (module/fail! id (:message result)
                    {:claim-id (:claim-id result) :proof-id (:sha256 (peek inputs))
                     :source-span (or (get definition-spans (:definition-index result))
                                      (get proof-spans (:proof-index result))
                                      (first proof-spans))}))
    (when-not (and (= (:binding request) (:binding evidence))
                   (= [] (:assumptions request))
                   (vector? (:claims result)) (seq (:claims result))
                   (= (:claims request) (mapv #(select-keys % [:name :type]) (:claims result)))
                   (= result {:status :checked :kernel module/kernel-id :binding (:binding request)
                              :assumptions [] :check-elision-eligible? false
                              :claims (mapv module/proof-object (:proofs evidence))}))
      (module/fail! "P12-TRUST" "The checker did not return the requested closed derivation"))
    result))

(defn- render [value]
  (binding [*print-length* nil *print-level* nil *print-meta* false *print-dup* false
            *print-readably* true *print-namespace-maps* false]
    (pr-str value)))

(defn- location [span]
  (select-keys span [:form-index :byte-start :byte-end]))

(defn- artifact [plan inputs result]
  (let [receipt (assoc result
                       :artifact :uniform/explicit-proof-v1
                       :inputs (:inputs inputs)
                       :claim-locations (mapv location (:claim-spans inputs))
                       :proof-locations (mapv location (:proof-spans inputs))
                       :definitions-sha256 (module/sha (render (get-in inputs [:request :definitions])))
                       :checker (select-keys plan [:source :plan-id :compiler])
                       :host-adapters (adapters)
                       :clojure-seed-boundary? true
                       :self-hosted? false)]
    (assoc receipt :receipt-sha256 (module/sha (render receipt)))))

(defn- source! [role path]
  (module/read-source! role path (module/read-text! path)))

(defn prove!
  "Return one reproducible EDN record including its final LF. --replay
  compares the entire freshly derived record to prior bytes without parsing them."
  [arguments]
  (try
    (let [{:keys [proof request libraries receipt]} (parse! arguments)
          inputs (module/prepare! (source! :request request) (source! :proof proof)
                                  (mapv #(source! :library %) libraries))
          plan (compiler!)
          result (recheck! plan inputs)
          output (str (render (artifact plan inputs result)) "\n")]
      (when (and receipt (not= output (module/read-text! receipt)))
        (module/fail! "DOM19-STALE" "Fresh replay differs from the supplied receipt"))
      output)
    (catch StackOverflowError _
      (module/fail! "P12-RESOURCE" "The seed exhausted its stack during proof replay"))))
