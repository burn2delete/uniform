

(defn- c2-pass-cache-revalidate-artifact!
  ([source-path source-text expected-source-unit current-binding artifact entry key]
   (c2-pass-cache-revalidate-artifact!
    source-path source-text expected-source-unit current-binding artifact entry key nil))
  ([source-path source-text expected-source-unit current-binding
    artifact entry key envelope-options]
  (sh03-reader-validate-envelope-options! source-path envelope-options)
  (let [source-unit (:source-unit-record artifact)
        token-stream (:token-stream artifact)
        form-tree (:form-tree artifact)
        syntax-seeds (:syntax-seed-stream artifact)
        extension-invocations
        (:reader-extension-invocation-records artifact)
        diagnostics (:reader-diagnostics artifact)
        decimal-projection
        (:sh07-decimal-occurrence-projection artifact)
        decimal-projection-id
        (:decimal-occurrence-projection-id
         (:uniform-reader-boundary artifact))
        reader-conditionals?
        (boolean (some #(#{:reader-conditional :reader-splice} (:kind %))
                        form-tree))
        expected-pass-contract
        (if reader-conditionals?
          (update c2-pass-cache-pass-contract :preserves
                  (fnil conj []) :complete-source-branches)
          c2-pass-cache-pass-contract)
        incremental-hashes
        (c2-incremental-hashes source-unit token-stream form-tree syntax-seeds
                               extension-invocations diagnostics)
        integrity-record
        (c2-reader-product-integrity-record-v3
         source-unit (:top-level-form-ids artifact) incremental-hashes
         (:literal-decoding-records artifact)
         (get-in artifact
                 [:semantic-error-deferment-record
                  :deferred-literal-records])
         decimal-projection-id)
        artifact-id (c2-reader-artifact-id artifact)
        reconstructed-source
        (c2-reader-artifact-source-text source-path artifact)
        accepted-reader-boundary
        (:uniform-reader-boundary artifact)
        envelope-descriptor
        (:authenticated-envelope-descriptor accepted-reader-boundary)
        envelope (:authenticated-envelope accepted-reader-boundary)
        descriptor-summary
        (:value
         (some #(when (= :reader-product-identities (:name %)) %)
               (:semantic-projections envelope-descriptor)))
        expected-uncredited
        (:uncredited-source-models c2-pass-cache-boundary-contract)
        boundary-projection-id
        (c2-pass-cache-boundary-projection-id artifact)
        checks
        [[:artifact-kind
          (= :uniform/stage0-c2-reader-document-artifact (:kind artifact))]
         [:task (= "P06-D081" (:task artifact))]
         [:document-set (= ["C2"] (:document-set artifact))]
         [:pass-contract (= expected-pass-contract (:pass artifact))]
         [:source-unit (= expected-source-unit source-unit)]
         [:source-text (= source-text reconstructed-source)]
         [:source-id
          (= (get-in key [:semantic-preimage :source-unit :source-id])
             (:source-id source-unit))]
         [:adapter-contract
          (= :uniform/sh03-to-c2-reader-products-v3
             (:adapter-contract accepted-reader-boundary))]
         [:decimal-projection-shape
          (sh03-reader-decimal-occurrence-projection-shape-valid?
           decimal-projection)]
         [:decimal-projection-id
          (= decimal-projection-id (:projection-id decimal-projection))]
         [:descriptor-projection-id
          (= decimal-projection-id
             (:decimal-occurrence-projection-id descriptor-summary))]
         [:boundary-shape
          (= #{:slice :owner :plan-binding :resolved-reader-result
               :adapter-contract :uncredited-source-models
               :semantic-value-table-id
               :decimal-occurrence-projection-id
               :authenticated-envelope-descriptor
               :authenticated-envelope :target-source-reread?
               :clojure-adapter-residual? :self-hosted?}
             (set (keys accepted-reader-boundary)))]
         [:boundary-slice (= :SH-03 (:slice accepted-reader-boundary))]
         [:boundary-owner (= :uniform-source (:owner accepted-reader-boundary))]
         [:current-plan-binding
          (= (:exact-sh03-binding current-binding)
             (:plan-binding accepted-reader-boundary))]
         [:plan-binding-id
          (= (get-in current-binding [:boundary-binding :plan-binding-id])
             (c2-pass-cache/canonical-content-id
              {:domain :uniform/c2-pass-cache-exact-sh03-plan-binding-v1
               :binding (:plan-binding accepted-reader-boundary)}))]
         [:resolved-reader-status
          (= :accepted
             (get-in accepted-reader-boundary
                     [:resolved-reader-result :status]))]
         [:uncredited-source-models
          (= expected-uncredited
             (:uncredited-source-models accepted-reader-boundary))]
         [:semantic-value-table-id
          (= (:semantic-value-table-id descriptor-summary)
             (:semantic-value-table-id accepted-reader-boundary))]
         [:no-target-source-reread
          (false? (:target-source-reread? accepted-reader-boundary))]
         [:clojure-adapter-residual
          (true? (:clojure-adapter-residual? accepted-reader-boundary))]
         [:not-self-hosted
          (false? (:self-hosted? accepted-reader-boundary))]
         [:no-reader-diagnostics (empty? diagnostics)]
         [:no-artifact-diagnostics (empty? (:diagnostics artifact))]
         [:incremental-hashes
          (= incremental-hashes (:incremental-reader-hashes artifact))]
         [:reader-product-integrity
          (= integrity-record (:reader-product-integrity artifact))]
         [:artifact-id (= artifact-id (:artifact-id artifact))]
         [:cache-entry
          (or (nil? entry)
              (and (= boundary-projection-id
                      (:boundary-projection-id entry))
                   (= (get-in incremental-hashes [:reader-diagnostics])
                      (:diagnostics entry))))]]]
    (apply p15-s23-stage2-sh02-descriptor-envelope-verify!
           (cond-> [envelope :c2-reader :uniform/sh03-reader-products envelope-descriptor source-path]
             envelope-options (conj envelope-options)))
    (when-not (every? second checks)
      (throw
       (ex-info
        "cached C2 artifact failed current compiler/pass/SH03 revalidation"
        {:id "C16-STALE"
         :stage :c2-reader
         :artifact-id (:artifact-id artifact)
         :cache-key (:semantic-key-id key)
         :failed-checks (mapv first (remove second checks))
         :release-authority? false
         :self-hosted? false})))
    (c2-reader-validate! source-path artifact)
    artifact)))

(defn- pinned-c2-reader-snapshot!
  [path source-bytes]
  (let [project-context (reader-project-context-for-source path)
        resolved (sh03-reader-resolved-result!
                  path source-bytes project-context standard-reader-options)
        result (:result resolved)
        _ (sh03-reader-raise-rejection!
           path source-bytes standard-reader-options project-context result)
        source-text (sh03-reader-strict-source-text!
                     path path source-bytes)
        products (sh03-reader-adapt-products!
                  path source-text source-bytes standard-reader-options
                  project-context resolved)]
    (compiler-c2-reader-source-artifact
     path source-text project-context products
     sh03-reader-internal-product-authority)))

(defn- compiler-c2-reader-file-artifact-uncached
  [path]
  (pinned-c2-reader-snapshot! path (sh03-reader-read-target-source-bytes! path)))

(defn- current-c2-reader-snapshot!
  [path reader-source-path bytes]
  (let [text (sh03-reader-strict-source-text! path path bytes)]
    (compiler-c2-reader-source-artifact
     path text (reader-project-context-for-source path) nil nil reader-source-path)))

(defn- read-file-with-reader-owner!
  "A development owner must construct fresh products from the selected source.
  Never pass it the private authority for precomputed pinned products."
  ([path reader-source-path]
   (if reader-source-path
     (current-c2-reader-snapshot! path reader-source-path (sh03-reader-read-target-source-bytes! path))
     (compiler-c2-reader-file-artifact-uncached path)))
  ([path reader-source-path bytes]
   (if reader-source-path
     (current-c2-reader-snapshot! path reader-source-path bytes)
     (pinned-c2-reader-snapshot! path bytes))))

(defn- cached-c2-reader-snapshot!
  [path cache-base reader-source-path snapshot]
  (let [current-binding (c2-pass-cache-current-binding! path reader-source-path)
        {:keys [key source-text source-unit]}
        (c2-pass-cache-key-context! path snapshot current-binding)
        store (c2-pass-cache/open-local-store cache-base)
        result
        (c2-pass-cache/lookup-or-compute!
         store key
         {:current-binding (:entry-binding current-binding)
          :artifact-id-of c2-reader-artifact-id
          :boundary-projection-id-of
          c2-pass-cache-boundary-projection-id
          :validate-artifact!
          (fn [artifact entry cache-key]
            (when reader-source-path
              (sh03-reader-invocation-source!
               path reader-source-path (:exact-sh03-binding current-binding)))
            (c2-pass-cache-revalidate-artifact!
             path source-text source-unit current-binding
             artifact entry cache-key
             (when reader-source-path {:source :development-current})))
          :compute! #(read-file-with-reader-owner! path reader-source-path (:bytes snapshot))})]
    {:kind :uniform/local-c2-pass-cache-result
     :stage :c2-reader
     :c2-reader-artifact (:artifact result)
     :cache-evidence (:cache-evidence result)
     :cache-contract (c2-pass-cache/cache-contract)
     :clojure-adapter-residual? true
     :self-hosted? false
     :release-authority? false
     :proof-authority? false
     :equivalence-authority? false}))

(defn- local-reader-cache-result!
  [path cache-base reader-source-path]
  (cached-c2-reader-snapshot! path cache-base reader-source-path
                              (c2-pass-cache/source-snapshot! path)))

(defn- current-reader-active-view!
  [path raw-c2-artifact]
  (let [source-text (c2-reader-artifact-source-text path raw-c2-artifact)]
    (active-c2-reader-view path source-text raw-c2-artifact)))

(defn- current-reader-result!
  [path result]
  (let [raw (:c2-reader-artifact result)]
    (assoc result
           :raw-c2-reader-artifact raw
           :c2-reader-artifact (current-reader-active-view! path raw))))

(defn- c2-dispatch-hint?
  "The seed lexer distinguishes dispatch tokens from strings and comments.
   Its output is never supplied to SH03 or used as selection evidence."
  [path bytes]
  (let [text (sh03-reader-strict-source-text! path path bytes)]
    (when (.contains ^String text "#?")
      (let [table (stage1-reader-table)
            dispatch? (fn [source]
                        (some #(contains? #{:reader-conditional-open :reader-splice-open} (:kind %))
                              (:tokens (stage1-reader-token-stream path source table
                                                                  standard-reader-options))))]
        (try
          (dispatch? text)
          (catch clojure.lang.ExceptionInfo error
            ;; A failure is not evidence of dispatch. Check only tokens
            ;; completed before the bad token, then let the chosen SH03
            ;; owner diagnose the original, unmodified byte snapshot.
            (let [data (ex-data error)
                  start (get-in data [:source-span :start :char])]
              (if (and (= :stage1-reader-execution (:diagnostic-family data))
                       (integer? start) (<= 0 start (count text)))
                (dispatch? (subs text 0 start))
                (throw error)))))))))

(defn- scoped-c2-reader-result!
  "Choose an owner over one byte snapshot. Only an authenticated selection
   may change the owner of a scoped command. Propagate every SH03 refusal."
  [path bytes read-raw!]
  (if (c2-dispatch-hint? path bytes)
    (let [result (current-reader-result! path (read-raw! sh03-reader-source-relative-path))]
      (if (get-in result [:c2-reader-artifact :reader-selection])
        result
        (read-raw! nil)))
    (read-raw! nil)))

(defn compiler-c2-reader-file-artifact-cached
  "Return the local persistent C2 pass-cache result for one source file.

  The envelope contains explicit hit/miss evidence. For selected R2
  source, the raw cached product is preserved separately and the returned C2
  artifact is its destination-bound active view. A validated hit does not
  execute the target reader. This local cache has no release, proof,
  equivalence, or self-hosting authority."
  [path cache-base]
  (if (reader-conditionals/current-request? path)
    (let [snapshot (c2-pass-cache/source-snapshot! path)]
      (scoped-c2-reader-result!
       path (:bytes snapshot) #(cached-c2-reader-snapshot! path cache-base % snapshot)))
    (local-reader-cache-result! path cache-base nil)))

(defn compiler-c2-reader-file-artifact-current
  "Read one source with the development-current SH03 owner and authenticate
   its active destination view when the source contains reader dispatch."
  [path]
  (current-reader-active-view!
   path
   (read-file-with-reader-owner! path sh03-reader-source-relative-path)))

(defn compiler-c2-reader-file-artifact-current-cached
  "Reuse or compute the raw C2 product with the development-current SH03
   owner, then derive the destination-bound active view after cache validation."
  [path cache-base]
  (current-reader-result!
   path (local-reader-cache-result! path cache-base sh03-reader-source-relative-path)))

(defn compiler-c2-reader-file-artifact
  "Compile one source file through the ordinary C2 reader path.

  For a scoped command with actual reader dispatch, use the development-current
  owner and return the authenticated active view. Otherwise preserve the pinned SH-03
  route and return its ordinary C2 artifact. Persistent local reuse is opt-in
  through compiler-c2-reader-file-artifact-cached and its explicit cache base."
  [path]
  (if (reader-conditionals/current-request? path)
    (let [bytes (sh03-reader-read-target-source-bytes! path)]
      (:c2-reader-artifact
       (scoped-c2-reader-result!
        path bytes (fn [owner] {:c2-reader-artifact (read-file-with-reader-owner! path owner bytes)}))))
    (read-file-with-reader-owner! path nil)))

(def c3-syntax-diagnostic-ids
  c3-syntax-diagnostics/c3-syntax-diagnostic-ids)

(def c3-syntax-governing-document
  c3-syntax-diagnostics/c3-syntax-governing-document)

(def c3-syntax-rejected-designs
  c3-syntax-diagnostics/c3-syntax-rejected-designs)

(def c3-syntax-override-diagnostics
  c3-syntax-diagnostics/c3-syntax-override-diagnostics)

(declare c3-syntax-source-overrides
         c3-syntax-overrides-from-forms
         c3-syntax-message
         c3-syntax-fail!
         c3-syntax-validate-overrides!)

(defn- c3-syntax-diagnostics-ops
  []
  {:fail! fail!
   :source-span source-span
   :c3-syntax-source-overrides c3-syntax-source-overrides
   :c3-syntax-overrides-from-forms c3-syntax-overrides-from-forms
   :c3-syntax-message c3-syntax-message
   :c3-syntax-fail! c3-syntax-fail!
   :c3-syntax-validate-overrides! c3-syntax-validate-overrides!
   :c3-syntax-diagnostic-ids c3-syntax-diagnostic-ids
   :c3-syntax-governing-document c3-syntax-governing-document
   :c3-syntax-rejected-designs c3-syntax-rejected-designs
   :c3-syntax-override-diagnostics c3-syntax-override-diagnostics})
