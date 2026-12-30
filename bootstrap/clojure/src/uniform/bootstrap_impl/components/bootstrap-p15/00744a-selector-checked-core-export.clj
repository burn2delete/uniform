(def ^:private selector-export-owner-sha256
  "sha256:ca56884f7cd42355bc48541dc03a157599e912e87d788eeb3b9b33a1f6a7a325")

(require '[uniform.compiler.selector-evidence :as selector-evidence])
(require '[uniform.compiler.checked-core-identity :as checked-core-identity])
(require '[uniform.compiler.checked-core-binding-report :as checked-core-binding-report])

(defn- selector-owner-snapshot [owners]
  (let [directory (.getParentFile (java.io.File. ^String (get-in owners [:checked-core :source-path])))
        file (java.io.File. directory "scalar_select_checked_core.uform")
        snapshot (p15-s23-application-source-snapshot! (.getPath file))]
    (selector-evidence/check!
     (= selector-export-owner-sha256 (:content-hash snapshot))
     :pinned-selector-builder-and-verifier)
    snapshot))

(defn- selector-compiled-owner [source owner]
  ;; The seed and digest graph are shared with the historical hosted
  ;; application. This family has its own pinned Uniform source and plan.
  (let [path (:path owner)
        hash (:content-hash owner)
        {:keys [emitter-rule]}
        (p15-s23-c6c10-authenticated-source-binding-inputs!
         source 2 :development-current)
        plan (p15-s23-stage2-compiler-artifact-plan (:emitter emitter-rule) path (:text owner))
        manifest (p15-s23-c6c10-function-merkle-manifest path hash (:functions plan))
        pins {:source hash :functions (:root-digest manifest)
              :emitter (:source-rule-hash emitter-rule)
              :plan (p15-s23-c6c10-canonical-digest
                     path (p15-s23-c6c10-plan-pin-input hash plan manifest))}]
    (selector-evidence/check!
     (and (= "sha256:a344c75cb43a6d61a79d62cee66d10cc342edcc6f9f72d6105dc3f89bb5c3e8d" (:plan pins))
          (= hash (get-in plan [:source :sha256]))
          (= 1 (get-in plan [:functions p15-s23-c6c10-builder-function :arity]))
          (= 3 (get-in plan [:functions p15-s23-c6c10-verifier-function :arity])))
     :selector-owner-abi)
    {:plan plan :pins pins}))

(defn- selector-parents [source policy owners pins]
  (let [{:keys [path text content-hash]} source
        reader-path (get-in owners [:reader :source-path])
        reader (sh03-reader-current-binding! path reader-path)
        invocation {:reader-source-path reader-path
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection
                    {:schema :uniform/sh04-development-syntax-selection-v1
                     :source-path (get-in owners [:syntax :source-path])}}
        raw (p15-s23-stage2-c2-c3-front-end-products
             path text (reader-project-context-for-source path) true reader-path invocation)
        front (:front-end (p15-s23-c6c10-authenticate-and-project-front-end path raw invocation))
        receipt (p15-s23-c6c10-current-reader-envelope-state!
                 path raw reader-path (dissoc reader :plan) :compiler-application)
        stage0 (application-stage0-syntax path text)
        _ (selector-evidence/check!
           (and (= (get-in owners [:reader :source-content-hash]) (:source-content-hash reader))
                (= content-hash (get-in front [:source-unit-record :bytes-hash]))
                (= (:forms stage0) (:forms raw))
                (= policy (reader-namespace/source-target-policy path (:forms stage0))))
           :authoritative-reader-and-policy)
        context (merge (select-keys policy [:module :profile :effects :capabilities :safety])
                       {:source-path path :ns-form (first (:forms raw)) :exports ['choose]
                        :requires [] :imports [] :providers [] :metadata {} :doc nil})
        resolved (binding [*selector-module-context* context]
                   (p15-s23-c6c10-resolved-scalar-functions
                    path front (:authenticated-c3-source-artifact raw)
                    (assoc invocation :macro-source-mode :development-current)))
        parent-ids {:source content-hash
                    :c2 (get-in raw [:c2-reader-artifact :artifact-id])
                    :c3 (get-in raw [:authenticated-c3-source-artifact :artifact-id])
                    :c4 (:sh05-artifact-id resolved)
                    :c5 (:sh06-artifact-id resolved)
                    :projection (:projection-binding resolved)
                    :resolution (:sh06-semantic-projection-id resolved)
                    :reader-receipt (p15-s23-c6c10-canonical-digest path receipt)}
        _ (selector-evidence/check!
           (every? #(and (string? %) (re-matches #"sha256:[0-9a-f]{64}" %))
                   (concat (vals parent-ids) (vals pins)))
           :complete-parent-identities)
        parents (assoc parent-ids :builder pins
                       :owners (into {} (map (fn [[k v]] [k (:source-content-hash v)])) owners))
        input (selector-evidence/builder-input front resolved policy parents)]
    (p15-s23-c6c10-require-trusted-carrier! path :selector-builder-input input)
    {:input input
     :resolved (-> (select-keys resolved
                               [:kind :source-content-hash :sh06-artifact-id
                                :projection-binding :sh06-semantic-projection-id :coordinates
                                :bindings :resolutions])
                   (assoc :declarations
                          (mapv (fn [declaration]
                                  {:name (:name declaration)
                                   :function-form-id (:function-form-id declaration)
                                   :function-syntax-id (:function-syntax-id declaration)
                                   :function-binding-id
                                   (get-in declaration [:function-binding :binding-id])})
                                (:declarations resolved))))}))

(defn- construct-selector [source policy owners owner]
  (let [path (:path source)
        compiled (selector-compiled-owner path owner)
        ingress #(selector-parents source policy owners (:pins compiled))
        {:keys [input]} (ingress)
        raw (p15-s23-c6c10-invoke-pinned-source-function!
             path compiled p15-s23-c6c10-builder-function [input] :selector-builder)]
    (when-not (= :accepted (:status raw))
      (p15-s23-c6c10-host-fail!
       "C6-VERIFY" path :checked-selector (select-keys raw [:reason :form :span])))
    (let [sealed (p15-s23-c6c10-seal-digest-request-result! path raw)
          fresh-parent (ingress)
          fresh (:input fresh-parent)
          fresh-resolved (:resolved fresh-parent)
          _ (selector-evidence/check!
             (= (p15-s23-c6c10-canonical-identity path input)
                (p15-s23-c6c10-canonical-identity path fresh))
             :fresh-selector-parent-replay)
          report (p15-s23-c6c10-invoke-pinned-source-function!
                  path compiled p15-s23-c6c10-verifier-function
                  [fresh (:artifact-template raw) (:digest-requests raw)] :selector-verifier)
          _ (p15-s23-c6c10-require-trusted-carrier! path :selector-verifier-result report)
          verified (p15-s23-c6c10-validate-uniform-replay-report! path raw report)]
      {:input fresh :checked-core (:sealed-artifact-template sealed)
       :graph (:graph-proof sealed)
       :parent-projection {:resolved fresh-resolved
                           :projection-binding (:projection-binding fresh-resolved)
                           :sh06-semantic-projection-id
                           (:sh06-semantic-projection-id fresh-resolved)}
       :verification (assoc (select-keys verified [:status :checks :request-count :semantic-authority])
                            :id (p15-s23-c6c10-canonical-digest path report))})))

(defn- selector-admissions [path source]
  (let [admissions (mapv #(authorize-source-target path %) [:js-ts :silicon-i64])
        [js silicon] admissions]
    (selector-evidence/check!
     (and (= (select-keys source [:content-hash :byte-count]) (:source js) (:source silicon))
          (= (:policy js) (:policy silicon))
          (= [:js-ts :silicon-i64] (mapv #(get-in % [:request :target]) admissions)
             (get-in js [:policy :declared-targets]))
          (every? #(and (= :admitted (:status %))
                        (= :not-built (get-in % [:request :product]))) admissions))
     :two-independent-target-admissions)
    ;; Source tokens have occurrence metadata. Bind the occurrence tree
    ;; separately and use the bare namespace symbol in canonical records.
    (mapv #(update-in % [:policy :module] (fn [s] (symbol (str s)))) admissions)))

(defn- selector-file-snapshot [requested]
  ;; Carry the key that C2 checked for this read, never a later pathname query.
  (let [raw (c2-pass-cache/file-bound-source-snapshot! requested)]
    {:path (:canonical-path raw)
     :file-key (:file-key raw)
     :content-hash (:bytes-hash raw)
     :byte-count (:byte-count raw)
     :text (sh03-reader-strict-source-text! requested requested (:bytes raw))}))

(defn- selector-source-snapshot [requested]
  ;; Capture the requested leaf without following links *before* resolving
  ;; directory aliases (e.g. /var on macOS). C4 authenticates the real path.
  ;; Compare both byte snapshots again at publication.
  (let [raw (selector-file-snapshot requested)
        path (.getCanonicalPath (java.io.File. ^String (:path raw)))
        source (selector-file-snapshot path)]
    (selector-evidence/check!
     (and (= path (.getCanonicalPath (java.io.File. ^String requested)))
          (= (assoc raw :path path) source))
     :same-source-at-canonical-path)
    source))

(defn export-selector-checked-core
  "The input is a source path only. Return UC01 bytes and a private replay
   receipt. The host cannot submit a plan, binding, report or target policy."
  [source-path]
  (binding [*print-length* nil *print-level* nil *print-meta* false
            *print-dup* false *print-readably* true *print-namespace-maps* false
            *application-reader-owner* (atom nil)]
    (selector-evidence/check!
     (and (string? source-path) (p15-s23-c6c10-valid-unicode-string? source-path)
          (str/ends-with? source-path ".uform") (uniform-source? source-path))
     :actual-selector-source)
    (let [source (selector-source-snapshot source-path)
          path (:path source)
          owners (p15-s23-c6c10-application-owner-sources)
          owner (selector-owner-snapshot owners)
          admissions (selector-admissions source-path source)
          policy (:policy (first admissions))
          {:keys [forms records]} (application-stage0-syntax path (:text source))
          occurrence-facts ((requiring-resolve 'uniform.compiler.scalar-source/facts)
                            path (:text source) forms records)
          {:keys [input checked-core] :as produced}
          (p15-s23-with-stage2-plan-emission-context
           #(construct-selector source policy owners owner))
          portable (selector-evidence/project input checked-core occurrence-facts)
          resolved (get-in produced [:parent-projection :resolved])
          identity-base {:package (:package portable) :checked-core checked-core
                         :verification (:verification produced) :resolved resolved
                         :source occurrence-facts}
          producer-identities (checked-core-identity/producer-identities identity-base)
          binding-tables (checked-core-binding-report/producer-tables
                          occurrence-facts resolved checked-core (:verification produced)
                          (:package portable) producer-identities)
          binding-report (checked-core-binding-report/project binding-tables (:package portable))
          identity-input (assoc identity-base :binding-report-digest (:digest binding-report))
          identity-report (checked-core-identity/project identity-input)
          _ (checked-core-identity/verify! identity-input identity-report)
          location (checked-core-identity/physical-receipt source (:package portable))
          receipt (assoc (dissoc produced :input)
                         :kind :uniform/selector-production-record :version 2
                         :physical (:physical location) :physical-id (:physical-id location)
                         :authority :study-only :self-hosted? false
                         :admissions admissions :package-digest (:digest portable)
                         :producer-identities producer-identities
                         :binding-producer-tables binding-tables
                         :binding-report (:report binding-report)
                         :binding-report-digest (:digest binding-report)
                         :identity-report (:report identity-report)
                         :identity-report-digest (:digest identity-report)
                         :identity-producer-kind (:producer-kind identity-report)
                         :historical-c6-equivalence?
                         (:historical-c6-equivalence? identity-report)
                         :requests (selector-evidence/commitments portable))
          _ (p15-s23-c6c10-require-trusted-carrier! path :selector-production-record receipt)
          artifact (assoc portable :producer receipt
                          :producer-id (p15-s23-c6c10-canonical-digest path receipt))]
      (p15-s23-c6c10-recheck-application-owners! path owners)
      (selector-evidence/check!
       (and (= owner (selector-owner-snapshot owners))
            (= source (selector-file-snapshot path)
               (selector-source-snapshot source-path)))
       :stable-source-and-selector-owner)
      artifact)))

(defn verify-selector-checked-core!
  "Compare an in-memory export with a fresh rebuild of the actual source.
   Digest checks are early refusals. Only the final full comparison can pass."
  [source-path candidate]
  (selector-evidence/check!
   (and (contains? #{clojure.lang.PersistentArrayMap clojure.lang.PersistentHashMap}
                   (class candidate))
        (nil? (meta candidate)) (bytes? (:bytes candidate)))
   :selector-export-carrier)
  (let [path "<checked-core-export>"
        data (dissoc candidate :bytes)
        bytes (aclone ^bytes (:bytes candidate))]
    (p15-s23-c6c10-require-trusted-carrier! path :selector-export data)
    (selector-evidence/check!
     (and (= #{:package :digest :request-ids :producer :producer-id} (set (keys data)))
          (= (:producer-id data) (p15-s23-c6c10-canonical-digest path (:producer data)))
          (= (:digest data) (get-in data [:producer :package-digest]))
          (= (selector-evidence/commitments data) (get-in data [:producer :requests]))
          ((requiring-resolve 'uniform.compiler.checked-core-export/verify-package)
           (assoc data :bytes bytes)))
     :selector-production-record)
    (let [fresh (export-selector-checked-core source-path)]
      (selector-evidence/check!
       (and (java.util.Arrays/equals ^bytes bytes ^bytes (:bytes fresh))
            (= (p15-s23-c6c10-canonical-identity path (dissoc fresh :bytes))
               (p15-s23-c6c10-canonical-identity path data)))
       :exact-fresh-source-export)
      {:status :passed :digest (:digest fresh) :producer-id (:producer-id fresh)
       :authority :study-only})))
