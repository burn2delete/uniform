(ns uniform.reader.conditionals.proof-bridge
  "Translate actual C2 reader products and selection receipts to Lean JSON.

  This adapter has no role in production compilation. It is used by the
  per-build implementation correspondence check only."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- form-number [form-id]
  (let [text (cond
               (string? form-id) form-id
               (and (keyword? form-id) (nil? (namespace form-id))) (name form-id)
               (and (symbol? form-id) (nil? (namespace form-id))) (name form-id)
               :else nil)
        [_ digits] (or (when text (re-matches #"form/([0-9]+)" text))
                       (when text (re-matches #"form-([0-9]+)" text)))]
    (when-not digits
      (throw (ex-info "reader conditional proof input has a malformed form ID"
                      {:form-id form-id})))
    (bigint digits)))

(defn- byte-span [record]
  (let [span (:span record)
        start (or (:byte-start span) (get-in span [:start :byte]))
        stop (or (:byte-end span) (get-in span [:end :byte]))]
    (when-not (and (integer? start) (integer? stop) (<= start stop))
      (throw (ex-info "reader conditional proof input has an invalid byte span"
                      {:form-id (:form-id record) :span span})))
    {:start (bigint start) :stop (bigint stop)}))

(defn- sha256-text [text]
  (when-not (string? text)
    (throw (ex-info "reader conditional proof input requires the exact source text" {})))
  (let [digest (.digest (java.security.MessageDigest/getInstance "SHA-256")
                        (.getBytes ^String text java.nio.charset.StandardCharsets/UTF_8))
        unsigned (java.math.BigInteger. 1 digest)]
    (str "sha256:" (format "%064x" unsigned))))

(defn- digest-id? [value]
  (and (string? value) (re-matches #"sha256:[0-9a-f]{64}" value)))

(defn- raw-text [record]
  (let [raw (:raw record)]
    (cond
      (string? raw) raw
      (and (map? raw) (string? (:text raw))) (:text raw)
      (and (map? raw) (sequential? (:unicode-scalars raw)))
      (let [builder (StringBuilder.)]
        (doseq [scalar (:unicode-scalars raw)]
          (when-not (and (integer? scalar) (<= 0 scalar 1114111)
                         (not (<= 55296 scalar 57343)))
            (throw (ex-info "reader raw spelling has an invalid Unicode scalar"
                            {:form-id (:form-id record) :scalar scalar})))
          (.appendCodePoint builder (int scalar)))
        (.toString builder))
      :else
      (throw (ex-info "reader conditional proof input is missing raw spelling"
                      {:form-id (:form-id record) :raw raw})))))

(defn- c2-record-index [records]
  (let [indexed (into {} (map (juxt :form-id identity)) records)]
    (when-not (= (count records) (count indexed))
      (throw (ex-info "reader occurrence table repeats a form ID" {})))
    indexed))

(defn- root-form-ids [products]
  (or (:root-form-ids products) (:top-level-form-ids products)))

(defn- check-annotation! [index wrapper]
  ;; Structural equality of the occurrence trees does not compare the
  ;; metadata attached to a host value. Check that bridge separately.
  (let [[a t] (:children wrapper)
        annotation (index a)
        target (:value (index t))
        value (:value annotation)
        fields (case (:kind annotation)
                 :keyword {value true}
                 (:symbol :list) {:type value}
                 :map (apply hash-map (map #(:value (index %)) (:children annotation)))
                 nil)]
    (when-not (and (= 2 (count (:children wrapper)))
                   (map? fields) (= target (:value wrapper))
                   (= (merge (meta target) fields) (meta (:value wrapper))))
      (throw (ex-info "Selected metadata does not correspond to its two active children"
                      {:reason :selected-annotation-mismatch :form-id (:form-id wrapper)})))))

(defn- c2-form-node [index form-id expected-parent active selected?]
  (let [record (get index form-id)]
    (when-not record
      (throw (ex-info "reader occurrence table has a missing child"
                      {:form-id form-id})))
    (when (contains? active form-id)
      (throw (ex-info "reader occurrence table contains a child cycle"
                      {:form-id form-id})))
    (when-not (= expected-parent (:parent-form-id record))
      (throw (ex-info "reader occurrence parent does not match its ordered child edge"
                      {:form-id form-id
                       :expected-parent expected-parent
                       :actual-parent (:parent-form-id record)})))
    (when (and selected? (= :metadata-wrapper (:kind record)))
      (check-annotation! index record))
    (let [kind (:kind record)
          children (mapv #(c2-form-node index % form-id (conj active form-id) selected?)
                         (:children record))
          id (form-number form-id)
          raw (raw-text record)
          span (byte-span record)
          text (str/trim raw)
          node
          (cond
            (contains? #{:reader-conditional :reader-splice} kind)
            (do
              (when selected?
                (throw (ex-info "selected reader view retains a conditional node"
                                {:form-id form-id})))
              (when-not (= 1 (count children))
                (throw (ex-info "reader conditional must have one raw pair-list child"
                                {:form-id form-id :children (count children)})))
              {:tag "conditional" :splice (= kind :reader-splice)
               :pairs (first children)})

            (contains? #{:list :vector :map :set} kind)
            {:tag "collection" :kind (name kind) :children children}

            (contains? #{:abbreviation :metadata-wrapper} kind)
            {:tag "abbreviation"
             :kind (if (= kind :metadata-wrapper)
                     "metadata-wrapper"
                     (let [abbrev (:abbrev record)]
                       (if (keyword? abbrev) (name abbrev) (str abbrev))))
             :children children}

            (= kind :tagged-literal)
            {:tag "abbreviation" :kind "tagged-literal" :children children}

            (= kind :keyword)
            {:tag "keyword" :text (if (str/starts-with? text ":") (subs text 1) text)}

            (= kind :symbol)
            {:tag "symbol" :text text}

            (contains? #{:nil :boolean :integer :ratio :decimal :string :character} kind)
            {:tag "atom" :text text}

            :else
            (throw (ex-info "reader occurrence table contains an unsupported C2 form kind"
                            {:form-id form-id :kind kind})))]
      (if selected?
        {:sourceId id :span span :raw raw :node node}
        {:id id :span span :raw raw :node node}))))

(defn- selected-form [index form-id active]
  (c2-form-node index form-id nil active true))

(defn- roots [index root-ids form-fn]
  (mapv #(form-fn index % #{}) root-ids))

(defn- json-string [value]
  (let [builder (StringBuilder.)]
    (.append builder "\"")
    (doseq [character value]
      (let [code (int character)]
        (.append builder
                 (case character
                   \" "\\\""
                   \\ "\\\\"
                   \backspace "\\b"
                   \formfeed "\\f"
                   \newline "\\n"
                   \return "\\r"
                   \tab "\\t"
                   (if (< code 32)
                     (format "\\u%04x" code)
                     (str character))))))
    (.append builder "\"")
    (.toString builder)))

(defn- json-key [key]
  (cond
    (keyword? key) (if-let [space (namespace key)]
                     (str space "/" (name key))
                     (name key))
    (string? key) key
    (symbol? key) (str key)
    :else (str key)))

(defn- json-value [value]
  (cond
    (nil? value) "null"
    (true? value) "true"
    (false? value) "false"
    (string? value) (json-string value)
    (keyword? value) (json-string (json-key value))
    (symbol? value) (json-string (str value))
    (integer? value) (str value)
    (map? value) (str "{" (str/join "," (for [[key item] value]
                                             (str (json-string (json-key key)) ":"
                                                  (json-value item)))) "}")
    (set? value) (json-value (vec (sort-by pr-str value)))
    (sequential? value) (str "[" (str/join "," (map json-value value)) "]")
    :else (throw (ex-info "value is outside the translation-check JSON domain"
                          {:class (class value) :value value}))))

(defn- id-list [values]
  (mapv form-number values))

(defn- ordered-record-ids [index]
  (mapv (comp form-number key)
        (sort-by (comp form-number key) index)))

(defn- occurrence-rows [index]
  (mapv (fn [[form-id record]]
          {:id (form-number form-id)
           :parent (when-let [parent (:parent-form-id record)] (form-number parent))
           :children (id-list (:children record))})
        (sort-by (comp form-number key) index)))

(defn- selection-decision [decision]
  {:formId (form-number (:form-id decision))
   :selectorId (form-number (:selector-id decision))
   :sourceIndex (:index decision)
   :branchId (form-number (:branch-id decision))
   :splice (boolean (:splice? decision))
   :insertedIds (id-list (:inserted decision))
   :span (let [span (:span decision)]
           {:start (or (:byte-start span) (get-in span [:start :byte]))
            :stop (or (:byte-end span) (get-in span [:end :byte]))})})

(defn- registry-json [registry]
  {:schemaVersion (:schema-version registry)
   :revision (:revision registry)
   :platforms
   (mapv (fn [[platform spec]]
           {:name (json-key platform)
            :dimension (json-key (:dimension spec))
            :scheme (json-key (:scheme spec))})
         (sort-by (comp json-key key) (:platforms registry)))
   :backends
   (mapv (fn [[backend spec]]
           {:name (json-key backend)
            :selectors (mapv json-key (sort-by json-key (:selectors spec)))
            :platforms (mapv json-key (sort-by json-key (:platforms spec)))})
         (sort-by (comp json-key key) (:backends registry)))})

(defn- descriptor-json [descriptor registry-revision]
  (let [platforms (:platforms descriptor)
        locked (if (contains? descriptor :locked?)
                 (:locked? descriptor)
                 (:locked descriptor))]
    {:registryRevision (str (or (:registry descriptor)
                                registry-revision))
     :target (json-key (:target descriptor))
     :platforms (mapv (fn [[platform version]]
                        [(json-key platform)
                         (cond
                           (nil? version) nil
                           (string? version) version
                           (and (integer? version) (not (neg? version))) (str version)
                           :else (throw (ex-info "descriptor version is not a normalized decimal string"
                                                 {:platform platform :version version})))])
                      (sort-by (comp json-key key) platforms))
     :locked (boolean locked)}))

(defn- replay-active-c2-identities [original selected]
  (let [receipt (:reader-selection selected)
        selected-products (:selected-products selected)
        reader-canonical-hash (requiring-resolve 'uniform.bootstrap/reader-canonical-hash)
        c2-reader-artifact-id (requiring-resolve 'uniform.bootstrap/c2-reader-artifact-id)
        c2-form-hash-input (requiring-resolve 'uniform.bootstrap/c2-form-hash-input)
        c2-syntax-seed-hash-input
        (requiring-resolve 'uniform.bootstrap/c2-syntax-seed-hash-input)
        c2-path-neutral-span (requiring-resolve 'uniform.bootstrap/c2-path-neutral-span)
        raw-artifact-id (c2-reader-artifact-id original)
        selected-projection-id
        (reader-canonical-hash
         {:domain :uniform/c2-reader-selected-products-v1
          :root-form-ids (:root-form-ids selected-products)
          :form-tree (c2-form-hash-input (:form-tree selected-products))
          :syntax-seed-stream
          (c2-syntax-seed-hash-input (:syntax-seed-stream selected-products))})
        receipt-for-identity
        (-> receipt
            (dissoc :identity)
            (update :decisions
                    (fn [decisions]
                      (mapv (fn [decision]
                              (update decision :span c2-path-neutral-span))
                            decisions))))
        selection-identity
        (reader-canonical-hash
         {:domain :uniform/c2-reader-selection-receipt-v1
          :receipt receipt-for-identity})
        active-artifact-id
        (reader-canonical-hash
         {:domain :uniform/c2-reader-active-view-v1
          :source-artifact-id raw-artifact-id
          :reader-selection-id selection-identity})]
    {:raw-artifact-id raw-artifact-id
     :active-artifact-id active-artifact-id
     :source-artifact-id raw-artifact-id
     :selection-identity selection-identity
     :selected-projection-id selected-projection-id}))

(defn- active-c2-identities-match? [original selected]
  (let [receipt (:reader-selection selected)
        expected (replay-active-c2-identities original selected)]
    (= {:raw-artifact-id (:artifact-id original)
        :active-artifact-id (:artifact-id selected)
        :source-artifact-id (:source-artifact-id receipt)
        :selection-identity (:identity receipt)
        :selected-projection-id (:selected-projection-id receipt)}
       expected)))

(defn- different-valid-digest [digest]
  (let [zeros (str "sha256:" (apply str (repeat 64 "0")))
        ones (str "sha256:" (apply str (repeat 64 "1")))]
    (if (= digest zeros) ones zeros)))

(defn- diagnostic-json [{:keys [id facts source-span span]}]
  (let [descriptor (:descriptor facts)
        dispatch (:conditional-span facts)]
    ;; Keep facts from the production refusal separate from the independently
    ;; supplied build descriptor. Lean checks both when selection fails.
    {:code id
     :span (byte-span {:form-id "diagnostic" :span (or source-span span)})
     :descriptor (when (map? descriptor) (descriptor-json descriptor nil))
     :conditionalSpan (when dispatch
                        (byte-span {:form-id "conditional" :span dispatch}))
     :platform (when (keyword? (:platform facts)) (json-key (:platform facts)))}))

(defn- authenticated-active-c2-receipt [original selected]
  (when (= :uniform/stage0-c2-reader-active-view (:kind selected))
    (let [receipt (:reader-selection selected)
          raw-artifact-id (:artifact-id original)
          active-artifact-id (:artifact-id selected)
          source-artifact-id (:source-artifact-id receipt)
          selection-identity (:identity receipt)
          selected-projection-id (:selected-projection-id receipt)
          altered-active-artifact-id (different-valid-digest active-artifact-id)]
      (when-not (and (= original (:full-c2-artifact selected))
                     (= raw-artifact-id source-artifact-id)
                     (every? digest-id? [raw-artifact-id active-artifact-id
                                         source-artifact-id selection-identity
                                         selected-projection-id])
                     (= (:form-tree selected)
                        (get-in selected [:selected-products :form-tree]))
                     (= (:top-level-form-ids selected)
                        (get-in selected [:selected-products :root-form-ids]))
                     (active-c2-identities-match? original selected)
                     (digest-id? altered-active-artifact-id)
                     (not (active-c2-identities-match?
                           original (assoc selected :artifact-id altered-active-artifact-id))))
        (throw (ex-info "authenticated SH03 active C2 receipt does not bind its raw and selected products"
                        {:raw-artifact-id raw-artifact-id
                         :active-artifact-id active-artifact-id
                         :altered-active-artifact-id altered-active-artifact-id
                         :source-artifact-id source-artifact-id
                         :selection-identity selection-identity
                         :selected-projection-id selected-projection-id})))
      {:rawArtifactId raw-artifact-id
       :activeArtifactId active-artifact-id
       :sourceArtifactId source-artifact-id
       :selectionIdentity selection-identity
       :selectedProjectionId selected-projection-id})))

(defn selection-input
  "Build the independently checkable envelope from one raw/selected C2 pair.

  `original` is the complete C2 product and `selected` is the
  product returned by Uniform's production reader selection path. `registry`
  is the exact EDN registry consumed by the production call.
  `descriptor` is the normalized destination supplied to that invocation and
  is checked against the descriptor carried by the production receipt.
  `source-text` is the exact text passed to the production invocation. Its
  digest is checked against both the source unit and selection receipt."
  [{:keys [original selected registry backend mode source-text source-digest descriptor]}]
  (let [receipt (:reader-selection selected)
        source-index (c2-record-index (:form-tree original))
        selected-index (c2-record-index (:form-tree selected))
        original-roots (root-form-ids original)
        selected-roots (root-form-ids selected)
        raw-roots (roots source-index original-roots
                         (fn [index form-id active]
                           (c2-form-node index form-id nil active false)))
        selected-forms (roots selected-index selected-roots selected-form)
        reader-revision (:reader-revision receipt)
        registry-revision (:revision registry)
        receipt-descriptor (:descriptor receipt)
        invocation-descriptor-json (when (map? descriptor)
                                     (descriptor-json descriptor registry-revision))
        receipt-descriptor-json (when (map? receipt-descriptor)
                                  (descriptor-json receipt-descriptor registry-revision))
        source-unit (or (:source-unit-record original) (:source-unit original))
        source-id (:source-id source-unit)
        computed-digest (sha256-text source-text)
        implementation-identities (:owner-identities receipt)]
    (when-not (and (map? descriptor)
                   (map? receipt-descriptor)
                   (= descriptor receipt-descriptor)
                   (= registry-revision (:registry descriptor)
                      (:registry receipt-descriptor) (:registry-revision receipt))
                   (= invocation-descriptor-json receipt-descriptor-json))
      (throw (ex-info "selection receipt descriptor differs from the supplied build destination"
                      {:reason :descriptor-mismatch
                       :invocation-descriptor descriptor
                       :receipt-descriptor receipt-descriptor})))
    (when-not (and receipt
                   (= computed-digest source-digest (:bytes-hash source-unit)
                      (:source-hash receipt))
                   (= registry-revision (:registry receipt-descriptor) (:registry-revision receipt))
                   (string? source-id) (re-matches #"sha256:[0-9a-f]{64}" source-id)
                   (contains? #{:r2 "r2"} reader-revision) (string? registry-revision)
                   (map? receipt-descriptor)
                   (map? implementation-identities)
                   (every? (fn [key]
                             (let [value (get implementation-identities key)]
                               (and (string? value)
                                    (re-matches #"sha256:[0-9a-f]{64}" value))))
                           [:registry-id :selectors-id :projection-id]))
      (throw (ex-info "selection correspondence input is missing an identity"
                      {:reader-revision reader-revision
                       :registry-revision registry-revision
                       :source-id source-id
                       :source-digest source-digest
                       :computed-digest computed-digest
                       :receipt-source-hash (:source-hash receipt)
                       :implementation-identities implementation-identities})))
    {:schemaVersion 1
     :sourceId source-id
     :sourceDigest computed-digest
     :readerRevision (json-key reader-revision)
     :registry (registry-json registry)
     :registryRevision (str registry-revision)
     :backend (json-key backend)
     :mode (json-key mode)
     :descriptor invocation-descriptor-json
     :implementationIdentities implementation-identities
     :outcome "accepted"
     :actualDiagnostic nil
     :activeC2Diagnostic nil
     :actualAuthority {:selectedTarget (json-key (:target descriptor))
                       :declaredTargets (mapv json-key
                                              (sort-by json-key (:declared-targets receipt)))
                       :portable (boolean (:portable? receipt))}
     :rawForms raw-roots
     :rawOccurrenceIds (ordered-record-ids source-index)
     :actualForms selected-forms
     :actualRootIds (id-list selected-roots)
     :actualRows (occurrence-rows selected-index)
     :actualOccurrenceIds (ordered-record-ids selected-index)
     :selectedOccurrenceIds (id-list (:selected-occurrences receipt))
     :decisions (mapv selection-decision (:decisions receipt))
     :activeC2Receipt (authenticated-active-c2-receipt original selected)}))

(defn rejection-input
  "Build a proof envelope for a production reader refusal.

  `diagnostic` is the ExceptionInfo ex-data captured from the actual Uniform
  selector path. The raw form tree comes from the production lossless C2 view,
  which preserves every source occurrence without interposing on selection.
  `active-c2-diagnostic` is captured independently from the authenticated
  development-current SH03 C2 entrypoint, which may refuse before it can return
  a selected C2 product."
  [{:keys [original registry backend mode source-text source-digest descriptor
           implementation-identities diagnostic active-c2-diagnostic]}]
  (let [source-index (c2-record-index (:form-tree original))
        root-ids (:root-form-ids original)
        raw-roots (roots source-index root-ids
                         (fn [index form-id active]
                           (c2-form-node index form-id nil active false)))
        source-unit (or (:source-unit-record original) (:source-unit original))
        source-id (:source-id source-unit)
        computed-digest (sha256-text source-text)
        actual-diagnostic (diagnostic-json diagnostic)
        active-diagnostic (when active-c2-diagnostic
                            (diagnostic-json active-c2-diagnostic))
        code (:code actual-diagnostic)]
    (when-not (and (= computed-digest source-digest (:bytes-hash source-unit))
                   (= (:revision registry) (:registry descriptor))
                   (string? source-id) (re-matches #"sha256:[0-9a-f]{64}" source-id)
                   (string? code) (re-matches #"(?:RC-[A-Z-]+|C2-METADATA)" code)
                   (map? descriptor) (map? implementation-identities))
      (throw (ex-info "reader rejection correspondence input is missing an identity"
                      {:source-id source-id :source-digest source-digest
                       :computed-digest computed-digest :diagnostic diagnostic})))
    {:schemaVersion 1
     :sourceId source-id
     :sourceDigest computed-digest
     :readerRevision "r2"
     :registry (registry-json registry)
     :registryRevision (:revision registry)
     :backend (json-key backend)
     :mode (json-key mode)
     :descriptor (descriptor-json descriptor (:revision registry))
     :implementationIdentities implementation-identities
     :outcome "rejected"
     :actualDiagnostic actual-diagnostic
     :activeC2Diagnostic active-diagnostic
     :actualAuthority nil
     :rawForms raw-roots
     :rawOccurrenceIds (ordered-record-ids source-index)
     :actualForms []
     :actualRootIds []
     :actualRows []
     :actualOccurrenceIds []
     :selectedOccurrenceIds []
     :activeC2Receipt nil
     :decisions []}))

(defn selection-input-json
  [input]
  (json-value input))

(defn write-selection-input!
  [path input]
  (spit (io/file path) (selection-input-json input) :encoding "UTF-8")
  path)

(defn read-registry [path]
  (edn/read-string {:readers {} :default (fn [tag value]
                                           (throw (ex-info "tagged EDN is not valid in the platform registry"
                                                           {:tag tag :value value})))}
                   (slurp path :encoding "UTF-8")))
