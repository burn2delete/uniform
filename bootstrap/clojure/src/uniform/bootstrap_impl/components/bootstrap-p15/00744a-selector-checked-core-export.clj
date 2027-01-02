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

(defn- selector-artifact-preimage [template]
  {:domain :uniform/c6-c10-checked-core-artifact-v1
   :semantic-artifact (dissoc template :artifact-id)})

(defn- selector-c6-report-subject [source-path checked-core report]
  (selector-evidence/check!
   (and (map? checked-core) (map? (:parents checked-core))
        (map? report) (map? (:artifact-template report)))
   :exact-c6-report-shape)
  (let [parents (:parents checked-core)
        owners (:owners parents)
        builder (:builder parents)
        digest? #(and (string? %) (re-matches #"sha256:[0-9a-f]{64}" %))
        parent-keys #{:source :c2 :c3 :c4 :c5 :projection :resolution :reader-receipt
                      :owners :builder :export-span}
        owner-keys #{:reader :syntax :expansion :resolution :expression :checked-core}
        builder-keys #{:source :functions :emitter :plan}]
    (selector-evidence/check!
     (and (= parent-keys (set (keys parents)))
          (map? owners) (= owner-keys (set (keys owners)))
          (map? builder) (= builder-keys (set (keys builder)))
          (every? digest? (concat (vals (select-keys parents
                                                     [:source :c2 :c3 :c4 :c5 :projection
                                                      :resolution :reader-receipt]))
                                  (vals owners) (vals builder)
                                  [(:artifact-id checked-core)])))
     :exact-c6-parent-subject)
    (let [owner-hashes (into (array-map)
                             (map (fn [[owner digest]] [(name owner) digest]))
                             (sort-by (comp name key) owners))
          builder-pins (into (array-map)
                             (map (fn [[pin digest]] [(name pin) digest]))
                             (sort-by (comp name key) builder))
          version (get-in report [:artifact-template :schema-version])
          parent-inputs (mapv parents [:source :c2 :c3 :c4 :c5 :projection
                                       :resolution :reader-receipt])
          report-inputs (:digest-graph-roots report)
          artifact-id (:artifact-id checked-core)
          input-ids (vec (distinct (concat parent-inputs (vals owner-hashes)
                                           (vals builder-pins) [artifact-id])))]
      (selector-evidence/check!
       (and (= #{:artifact-template :checks :diagnostics :digest-graph-root
                 :digest-graph-roots :request-count :semantic-authority :status}
               (set (keys report)))
            (= :passed (:status report))
            (= :uniform-source (:semantic-authority report))
            (= 1 (:request-count report))
            (vector? (:checks report)) (vector? (:diagnostics report))
            (empty? (:diagnostics report))
            (= 1 version)
            (= {:digest-ref 0} (:digest-graph-root report))
            (= [{:digest-ref 0}] report-inputs)
            (= {:digest-ref 0} (get-in report [:artifact-template :artifact-id]))
            (= checked-core (assoc (:artifact-template report) :artifact-id artifact-id))
            (= (count input-ids) (count (set input-ids))))
       :exact-c6-report-subject)
      ;; scalar-complete hashes the semantic record before inserting its
      ;; artifact ID. Substituting a supplied ID in the verified template
      ;; only checks its shape. Rebuild request zero's exact preimage.
      (selector-evidence/check!
       (= artifact-id
          (p15-s23-c6c10-canonical-digest
           source-path (selector-artifact-preimage (:artifact-template report))))
       :exact-c6-artifact-id)
      (let [raw-report-id (p15-s23-c6c10-canonical-digest source-path report)
            report-binding {:kind :uniform/selector-c6-c10-report-binding-v1
                            :report report
                            :raw-report-id raw-report-id
                            :owner-hashes owner-hashes
                            :builder-pins builder-pins
                            :version version
                            :input-ids input-ids}
            binding-id (p15-s23-c6c10-canonical-digest source-path report-binding)]
        (selector-evidence/check! (and (digest? raw-report-id) (digest? binding-id))
                                  :exact-c6-report-identities)
        {:id raw-report-id :raw-report-id raw-report-id :binding-id binding-id
         :version version :input-ids input-ids
         :owner-hashes owner-hashes :builder-pins builder-pins}))))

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
          verified (p15-s23-c6c10-validate-uniform-replay-report! path raw report)
          report-subject (selector-c6-report-subject
                          path (:sealed-artifact-template sealed) report)]
      {:input fresh :checked-core (:sealed-artifact-template sealed)
       :c6-report report
       :c6-report-subject report-subject
       :graph (:graph-proof sealed)
       :parent-projection {:resolved fresh-resolved
                           :projection-binding (:projection-binding fresh-resolved)
                           :sh06-semantic-projection-id
                           (:sh06-semantic-projection-id fresh-resolved)}
       :verification (assoc (select-keys verified
                                         [:status :checks :request-count :semantic-authority
                                          :diagnostics])
                            :id (:id report-subject)
                            :binding-id (:binding-id report-subject)
                            :raw-report-id (:raw-report-id report-subject)
                            :version (:version report-subject)
                            :input-ids (:input-ids report-subject)
                            :owner-hashes (:owner-hashes report-subject)
                            :builder-pins (:builder-pins report-subject))})))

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

(defn recheck-selector-inputs!
  "Recheck the physical source and compiler inputs for a prepared job. The
   file identity stays private. No second reader or C6 construction runs."
  [requested candidate]
  (let [source (selector-source-snapshot requested)
        producer (:producer candidate)
        owners (p15-s23-c6c10-application-owner-sources)
        owner (selector-owner-snapshot owners)
        verification (:verification producer)]
    (selector-evidence/check!
     (and (= (select-keys producer [:physical :physical-id])
             (checked-core-identity/physical-receipt source (:package candidate)))
          (= (:owner-hashes verification)
             (into {} (map (fn [[id row]] [(name id) (:source-content-hash row)])) owners))
          (= (:content-hash owner) (get-in verification [:builder-pins "source"])))
     :stable-selector-publication-inputs)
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

(defn validate-selector-checked-core-record!
  "Validate the local selector record, package, producer ID and both ordered
   request commitments without claiming freshness against current source."
  [candidate]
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
          (map? (:producer data)))
     :selector-production-record-shape)
    (let [producer (:producer data)
          checked-core (:checked-core producer)
          report (:c6-report producer)
          verification (:verification producer)]
      (selector-evidence/check!
       (and (map? checked-core) (map? (:parents checked-core))
            (map? (get-in checked-core [:parents :owners]))
            (map? (get-in checked-core [:parents :builder]))
            (map? report) (map? (:artifact-template report))
            (map? verification))
       :selector-production-record-shape)
      (let [report-subject (selector-c6-report-subject path checked-core report)]
        (selector-evidence/check!
         (and (= [:uniform/selector-production-record 2 :study-only false]
                 ((juxt :kind :version :authority :self-hosted?) producer))
              (= (:producer-id data) (p15-s23-c6c10-canonical-digest path producer))
              (= (:digest data) (:package-digest producer))
              (= report-subject (:c6-report-subject producer))
              (= [(:id report-subject) (:raw-report-id report-subject)
                  (:binding-id report-subject)
                  (:version report-subject) (:input-ids report-subject)
                  (:owner-hashes report-subject) (:builder-pins report-subject)]
                 ((juxt :id :raw-report-id :binding-id :version :input-ids
                        :owner-hashes :builder-pins)
                  verification))
              (= [(:status report) (:semantic-authority report) (:checks report)
                  (:diagnostics report) (:request-count report)]
                 ((juxt :status :semantic-authority :checks :diagnostics :request-count)
                  verification))
              (= (selector-evidence/commitments data) (:requests producer))
              ((requiring-resolve 'uniform.compiler.checked-core-export/verify-package)
               (assoc data :bytes bytes)))
         :selector-production-record)
        {:status :validated :authority :study-only
         :digest (:digest data) :producer-id (:producer-id data)}))))

(def ^:private selector-u05-producer-keys
  #{:checked-core :c6-report :c6-report-subject :graph :parent-projection :verification
    :kind :version :physical :physical-id :authority :self-hosted? :admissions
    :package-digest :producer-identities :binding-producer-tables :binding-report
    :binding-report-digest :identity-report :identity-report-digest
    :identity-producer-kind :historical-c6-equivalence? :requests})

(defn- selector-local-admissions [package checked-core]
  ;; U01's immutable admission shape, reconstructed from the C6 policy
  ;; and the verified portable source. Only a fresh export reopens files.
  (let [source (get-in package ["provenance" "sources" 0])
        m (get-in package ["core" "modules" 0])
        policy (:policy checked-core)
        targets [:js-ts :silicon-i64]
        admitted (assoc (dissoc policy :exports)
                        :edition :uniform.foundation.0 :phase :run
                        :package (get m "package") :version (get m "version")
                        :source-path (get source "path") :fragment :scalar-select.0)]
    (selector-evidence/check!
     (= {:module 'convergence.scalar :profile :core :declared-targets targets
         :safety :safe :effects #{} :capabilities #{} :exports ['choose]}
        policy)
     :u05-policy)
    (mapv (fn [target]
            {:artifact :uniform/source-target-admission :schema-version 1
             :status :admitted :policy admitted
             :request {:target target :product :not-built}
             :source {:content-hash (get source "digest")
                      :byte-count (parse-long (get source "bytes"))}
             :rechecks {:source :same-bytes :compiler-owners :same}})
          targets)))

(defn- selector-local-graph [producer]
  ;; Reuse the sealed-request implementation for the exact one-node graph.
  (let [report (:c6-report producer)
        template (:artifact-template report)]
    (:graph-proof
     (p15-s23-c6c10-seal-digest-request-result!
      "<checked-core-export>"
      {:status :accepted :artifact-template template
       :digest-requests [{:key 0 :ordinal 0 :algorithm :sha256
                          :encoding :uniform/canonical-edn-v1 :depends-on []
                          :preimage (selector-artifact-preimage template)}]
       :digest-graph-roots (:digest-graph-roots report)
       :digest-graph-root (:digest-graph-root report) :diagnostics []
       :authority {:semantic-owner :uniform-source :scope :bounded-pure-c6-c10
                   :host-role :generic-validation-hashing-and-instantiation
                   :self-hosted? false}}))))

(defn validate-selector-checked-core-evidence-envelope!
  "Check the envelope before U05 reconstructs the binding and identity
   projections. This internal step alone cannot validate a sidecar."
  [candidate]
  (validate-selector-checked-core-record! candidate)
  (let [producer (:producer candidate)
        package (:package candidate)
        checked-core (:checked-core producer)
        parent-projection (:parent-projection producer)
        resolved (:resolved parent-projection)
        physical (get-in producer [:physical "bindings" 0])]
    (selector-evidence/check!
     (and (= selector-u05-producer-keys (set (keys producer)))
          (map? parent-projection) (map? resolved)
          (vector? (:producer-identities producer))
          (map? (:binding-producer-tables producer)) (map? (:binding-report producer))
          (map? (:identity-report producer)) (map? physical) (map? (:graph producer))
          (vector? (:admissions producer)))
     :u05-producer-shape)
    (let [location (try
                     (checked-core-identity/physical-receipt
                      {:path (get physical "path") :file-key (get physical "fileId")
                       :content-hash (get-in checked-core [:parents :source])}
                      package)
                     (catch Exception _ nil))]
      (selector-evidence/check!
       (and (= location (select-keys producer [:physical :physical-id]))
            (= (selector-local-graph producer) (:graph producer))
            (= #{:resolved :projection-binding :sh06-semantic-projection-id}
               (set (keys parent-projection)))
            (= (:projection-binding resolved)
               (get-in checked-core [:parents :projection])
               (:projection-binding parent-projection))
            (= (:sh06-artifact-id resolved) (get-in checked-core [:parents :c5]))
            (= (:sh06-semantic-projection-id resolved)
               (get-in checked-core [:parents :resolution])
               (:sh06-semantic-projection-id parent-projection))
            (= (selector-local-admissions package checked-core) (:admissions producer))
            (= false (:historical-c6-equivalence? producer))
            (= "uniform.scalar-producer.0" (:identity-producer-kind producer)))
       :u05-producer-reprojection)
      true)))

(defn verify-selector-checked-core!
  "Compare an in-memory export with a fresh rebuild of the actual source.
   Digest checks are early refusals. Only the final full comparison can pass."
  [source-path candidate]
  (validate-selector-checked-core-record! candidate)
  (let [path "<checked-core-export>"
        data (dissoc candidate :bytes)
        bytes (aclone ^bytes (:bytes candidate))
        fresh (export-selector-checked-core source-path)]
    (selector-evidence/check!
     (and (java.util.Arrays/equals ^bytes bytes ^bytes (:bytes fresh))
          (= (p15-s23-c6c10-canonical-identity path (dissoc fresh :bytes))
             (p15-s23-c6c10-canonical-identity path data)))
     :exact-fresh-source-export)
    {:status :passed :digest (:digest fresh) :producer-id (:producer-id fresh)
     :authority :study-only}))
