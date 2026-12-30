(ns uniform.reader.forms-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as b]
            [uniform.reader :as reader]))

(defn- operations []
  {:digest-var #'b/sha256-hex :pipeline-fail-var #'b/stage1-reader-pipeline-fail!
   :line-starts-var #'b/line-start-indices :token-index-var #'b/stage1-reader-token-index
   :span-var #'b/stage1-reader-span :canonical-hash-var #'b/reader-canonical-hash
   :decode-atom-var #'b/stage1-reader-decode-atom :fail-var #'b/stage1-reader-fail!
   :read-tagged-var #'edn/read-string :form-kind-var #'b/form-kind})

(defn- parse [path text table tokens]
  (reader/build-compatibility-forms path text table tokens (operations)))

(defn- tokenize [path text table retain]
  (b/stage1-reader-token-stream path text table {:retain-comments retain}))

(defn- rejection [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo ex ex)))

(deftest refusal-owner-is-captured-before-tagged-cause-message
  (let [path "owner.uform" text "#uuid \"invalid\"" table (b/stage1-reader-table)
        tokens (tokenize path text table false)
        cause (proxy [Exception] []
                (getMessage []
                  (alter-var-root #'b/stage1-reader-fail!
                                  (constantly (fn [& _] (throw (ex-info "later owner" {:selected :later})))))
                  "tagged cause"))]
    (with-redefs [edn/read-string (fn [& _] (throw cause))
                  b/stage1-reader-fail! (fn [& _] (throw (ex-info "original owner" {:selected :original})))]
      (is (= :original (:selected (ex-data (rejection #(parse path text table tokens)))))))))

(deftest form-builder-contract-declares-ports-and-no-authentication
  (let [contract (:uniform/namespace-contract (meta #'reader/build-compatibility-forms))
        api (get-in contract [:public-api 'build-compatibility-forms])]
    (is (= :hosted-native-token-stream-form-construction (:contract-boundary api)))
    (is (= '([source-path source-text table token-stream operations]) (:arglists api)))
    (is (= (set (keys (operations))) (set (:operation-inputs api))))
    (is (= :none (:admission api)))
    (is (false? (:authenticates-inputs? api)))
    (is (false? (:native-join-checks-authenticate? api)))
    (is (false? (:opens-source? api)))
    (is (false? (:callback-type-checks? api)))
    (is (= 'uniform.reader.forms-test (:test-owner api)))
    (is (= ['clojure.core] (get-in contract [:dependency-direction :requires])))))

(deftest actual-paired-source-preserves-records-raw-slices-and-flat-links
  (let [table (b/stage1-reader-table)]
    (doseq [extension [".uform"] retain [false true]]
      (let [path (str "bootstrap/clojure/fixtures/accepted/surface-syntax" extension)
            text (slurp path) tokens (tokenize path text table retain)
            result (parse path text table tokens)
            by-id (into {} (map (juxt :form-id identity) (:form-tree result)))]
        (is (= result (b/stage1-reader-products-from-token-stream path text table tokens)))
        (is (= result (parse path text table tokens)))
        (is (= #{:records :form-tree :root-form-ids :parsed-values} (set (keys result))))
        (is (= (:root-form-ids result) (mapv :form-id (:records result))))
        (is (= (:parsed-values result) (mapv :form (:records result))))
        (is (= {:doc "metadata survives reading"} (b/source-metadata (second (:parsed-values result)))))
        (is (= (count (:form-tree result)) (count by-id)))
        (doseq [{:keys [form-id children parent-form-id raw span origin] :as node} (:form-tree result)]
          (is (= path (:source span)))
          (is (= raw (subs text (get-in span [:start :char]) (get-in span [:end :char]))))
          (is (= {:kind :source :reader :stage1-token-parser} origin))
          (is (not (contains? node :reader-operations)))
          (doseq [child children]
            (is (contains? by-id child))
            (is (= form-id (:parent-form-id (by-id child)))))
          (when parent-form-id (is (some #{form-id} (:children (by-id parent-form-id))))))))))

(deftest metadata-generated-origins-tagged-values-and-deferral-survive
  (let [path "forms.uform" table (b/stage1-reader-table)
        flags {:doc "kept" :ai/human-review true :unsafe-island true :runtime-checked true}
        text (str "^{:doc \"kept\" :ai/human-review true :unsafe-island true :runtime-checked true} "
                  "(def v {:ratio 1/0}) '(x) `(a ~x ~@xs) @v "
                  "#uuid \"00000000-0000-0000-0000-000000000000\" #inst \"2020-01-01\"")
        result (parse path text table (tokenize path text table true))
        tree (:form-tree result) generated (filter :generated-origin tree)]
    (is (= 6 (count (:parsed-values result))))
    (is (= flags (b/source-metadata (first (:parsed-values result)))))
    (is (= flags (:metadata (first tree))))
    (is (= #{:metadata :quote :syntax-quote :unquote :splice-unquote :deref}
           (set (map :abbrev generated))))
    (doseq [node generated]
      (is (= path (get-in node [:surface-span :source])))
      (is (= (:abbrev node) (get-in node [:generated-origin 0 :reason])))
      (is (some #{(get-in node [:generated-origin 0 :child-form-id])} (:children node))))
    (is (some #(and (= "1/0" (:raw %)) (= :deferred (get-in % [:value :semantic-validation]))) tree))
    (is (instance? java.util.UUID (nth (:parsed-values result) 4)))
    (is (instance? java.util.Date (nth (:parsed-values result) 5)))))

(deftest reader-conditionals-keep-argument-lists-splice-children-and-spans
  (let [path "conditional-forms.uform"
        table (b/stage1-reader-table)
        text "#?(:jvm [1 2] :default []) #?@(:jvm [3 4]) {:k 0 #?@(:jvm [5 6])} #{#?(:jvm :x) #?(:jvm :x)} #{[#?(:jvm :x) #?(:jvm :x)]}"
        result (parse path text table (tokenize path text table true))
        tree (:form-tree result)
        by-id (into {} (map (juxt :form-id identity)) tree)
        [conditional splice pending-map pending-set nested-set] (:records result)
        conditional-node (by-id (:form-id conditional))
        splice-node (by-id (:form-id splice))
        argument-list (by-id (first (:children conditional-node)))
        splice-list (by-id (first (:children splice-node)))
        map-node (by-id (:form-id pending-map))
        set-node (by-id (:form-id pending-set))
        nested-set-node (by-id (:form-id nested-set))
        rehydrated-map (reader/rehydrate-ordered-form-tree tree (:form-id pending-map))
        rehydrated-set (reader/rehydrate-ordered-form-tree tree (:form-id pending-set))
        rehydrated-nested-set (reader/rehydrate-ordered-form-tree tree (:form-id nested-set))]
    (is (= [:reader-conditional :reader-splice :map :set]
           (mapv :kind [conditional-node splice-node map-node set-node])))
    (is (= 1 (count (:children conditional-node))))
    (is (= 1 (count (:children splice-node))))
    (is (= :list (:kind argument-list) (:kind splice-list)))
    (is (= 4 (count (:children argument-list))))
    (is (= 2 (count (:children splice-list))))
    (is (= [:reader-conditional-argument] (mapv :role (:ordered-occurrences conditional-node))))
    (is (= [:reader-splice-argument] (mapv :role (:ordered-occurrences splice-node))))
    (is (= 3 (count (:children map-node))))
    (is (= {:kind :map :entries [:k 0 {:kind :reader-splice
                                       :arguments '(:jvm [5 6])}]}
           (:value map-node)))
    (is (= 2 (count (:children set-node))))
    (is (= 2 (count (:entries (:value set-node)))))
    (is (= {:kind :map :entries [:k 0 {:kind :reader-splice :arguments '(:jvm [5 6])}]}
           rehydrated-map))
    (is (= 2 (count (:entries rehydrated-set))))
    (is (= 1 (count (:children nested-set-node))))
    (let [nested-vector (first rehydrated-nested-set)]
      (is (vector? nested-vector))
      (is (= 2 (count nested-vector)))
      (is (= [:reader-conditional :reader-conditional] (mapv :kind nested-vector))))
    (doseq [node [conditional-node splice-node map-node set-node nested-set-node]]
      (is (= path (get-in node [:span :source])))
      (is (= (:raw node)
             (subs text (get-in node [:span :start :char])
                   (get-in node [:span :end :char])))))))

(deftest selected-metadata-is-rebuilt-from-selected-child
  (let [span {:source "selected-metadata.uform"}
        wrapper {:form-id :wrapper :kind :metadata-wrapper
                 :children [:metadata :target]
                 :metadata {:kind :reader-conditional :arguments :raw}
                 :ordered-occurrences [] :span span}
        metadata-node {:form-id :metadata :kind :map :value {:k :right}
                       :children [:key :right] :span span}
        nodes {:metadata metadata-node
               :key {:form-id :key :kind :keyword :value :k :span span}
               :right {:form-id :right :kind :keyword :value :right :span span}
               :target {:form-id :target :kind :symbol :value 'f :span span}}
        selected (reader/project-selected-node wrapper [:metadata :target] nodes)
        invalid-node {:form-id :invalid :kind :integer :value 17 :children [] :span span}
        invalid (rejection
                 #(reader/project-selected-node
                   (assoc wrapper :children [:invalid :target])
                   [:invalid :target]
                   (assoc nodes :invalid invalid-node)))
        bad-key-node {:form-id :bad-key :kind :integer :value 17 :span span}
        bad-key (rejection
                 #(reader/project-selected-node
                   (assoc wrapper :children [:metadata :target])
                   [:metadata :target]
                   (assoc nodes
                          :metadata {:form-id :metadata :kind :map
                                     :value {17 :right}
                                     :children [:bad-key :right] :span span}
                          :bad-key bad-key-node)))
        reserved-node {:form-id :metadata :kind :map
                       :value {:uniform.reader/form-id :forged}
                       :children [:reserved :forged] :span span}
        reserved (rejection
                  #(reader/project-selected-node
                    (assoc wrapper :children [:metadata :target])
                    [:metadata :target]
                    (assoc nodes
                           :metadata reserved-node
                           :reserved {:form-id :reserved :kind :keyword
                                      :value :uniform.reader/form-id :span span}
                           :forged {:form-id :forged :kind :keyword
                                    :value :forged :span span})))]
    (is (= {:k :right} (:metadata selected)))
    (is (= {:k :right} (meta (:value selected))))
    (is (= "C2-METADATA" (:id (ex-data invalid))))
    (is (= :invalid (:form-id (ex-data invalid))))
    (is (= "C2-METADATA" (:id (ex-data bad-key))))
    (is (= :bad-key (:form-id (ex-data bad-key))))
    (is (= "C2-METADATA" (:id (ex-data reserved))))
    (is (= :reserved-reader-field
           (get-in (ex-data reserved) [:facts :metadata-kind])))
    (is (= :uniform.reader/form-id
           (get-in (ex-data reserved) [:facts :reserved-field])))))

(deftest reader-conditional-lexing-does-not-hide-malformed-inactive-forms
  (let [table (b/stage1-reader-table)
        source "#?(:jvm 1 :default \"unterminated)"
        error (rejection #(tokenize "inactive-malformed.uform" source table {}))]
    (is (= "STAGE1READER003" (:id (ex-data error))))))

(deftest collection-occurrences-preserve-source-order-and-duplicates
  (let [table (b/stage1-reader-table)
        path "occurrences.uform"
        text "{:k 1 :k 2} #{[:a] [:a]} [1 2] (f 1 2)"
        result (parse path text table (tokenize path text table true))
        [map-form set-form vector-form list-form] (:parsed-values result)
        map-edges (reader/ordered-occurrences map-form)
        set-edges (reader/ordered-occurrences set-form)]
    (is (= [:map-key :map-value :map-key :map-value] (mapv :role map-edges)))
    (is (= [0 0 1 1] (mapv :pair-ordinal map-edges)))
    (is (= [:k 1 :k 2] (mapv :value map-edges)))
    (is (= 4 (count map-edges)))
    (is (= 2 (count set-edges)))
    (is (= [:set-item :set-item] (mapv :role set-edges)))
    (is (= 1 (count set-form)))
    (is (= 2 (count (reader/ordered-occurrences vector-form))))
    (is (= [:operator :operand :operand]
           (mapv :role (reader/ordered-occurrences list-form))))
    (doseq [edge (concat map-edges set-edges)]
      (is (some? (:child-form-id edge)))
      (is (= path (get-in edge [:span :source])))
      (is (keyword? (first (:occurrence-id edge))))
      (is (= (:ordinal edge) (second (:occurrence-id edge)))))))

(deftest reader-sidecar-metadata-is-hidden-and-cannot-be-forged
  (let [table (b/stage1-reader-table)
        path "reserved-reader-metadata.uform"
        result (parse path "^{:doc \"kept\"} [1]" table
                      (tokenize path "^{:doc \"kept\"} [1]" table true))
        form (first (:parsed-values result))]
    (is (= {:doc "kept"} (b/source-metadata form)))
    (doseq [field [:uniform.reader/form-id :uniform.reader/ordered-occurrences
                   :uniform.macro-expansion/node-id
                   :uniform.macro-expansion/ordered-occurrence-stream
                   :uniform.macro-expansion/expansion-records
                   :uniform.macro-expansion/argument-occurrences]]
      (let [text (str "^{" field " :forged} [1]")
            failure (ex-data (rejection #(parse path text table
                                              (tokenize path text table true))))]
        (is (= "C2-METADATA" (:id failure)))
        (is (= field (get-in failure [:facts :reserved-field])))))))

(deftest rehydrated-form-tree-restores-nested-occurrence-values
  (let [table (b/stage1-reader-table)
        path "nested-occurrences.uform"
        result (parse path "{[:key] #{:x :x}}" table
                      (tokenize path "{[:key] #{:x :x}}" table true))
        root-id (first (:root-form-ids result))
        form (reader/rehydrate-ordered-form-tree (:form-tree result) root-id)
        nested-set (:value (second (reader/ordered-occurrences form)))]
    (is (= [:map-key :map-value] (mapv :role (reader/ordered-occurrences form))))
    (is (set? nested-set))
    (is (= 1 (count nested-set)))
    (is (= [:x :x] (mapv :value (reader/ordered-occurrences nested-set))))
    (is (= root-id (:uniform.reader/form-id (meta form))))))

(deftest authenticated-carrier-cleanup-removes-only-reader-metadata
  (let [child (with-meta [:child]
                {:doc "child docs"
                 :uniform.reader/form-id :reader-child
                 :uniform.reader/ordered-occurrences [{:value :internal}]
                 :user/payload (with-meta #{:nested}
                                 {:uniform.reader/form-id :nested-id
                                  :note "keep nested user metadata"})})
        source (with-meta {:entry child}
                 {:doc "root docs"
                  :uniform.reader/form-id :reader-root
                  :uniform.reader/ordered-occurrences [{:value child}]
                  :user/review :preserve})
        cleaned (reader/strip-reader-internal-metadata source)
        cleaned-child (:entry cleaned)
        reader-only (with-meta [0]
                      {:uniform.reader/form-id :reader-only
                       :uniform.reader/ordered-occurrences []})
        cleaned-reader-only (reader/strip-reader-internal-metadata reader-only)
        ordinary-metadata (with-meta [1] {:doc "ordinary metadata"})
        cleaned-ordinary (reader/strip-reader-internal-metadata ordinary-metadata)]
    (is (= {:doc "root docs" :user/review :preserve} (meta cleaned)))
    (is (= {:doc "child docs"
            :user/payload (with-meta #{:nested}
                            {:note "keep nested user metadata"})}
           (meta cleaned-child)))
    (is (= :preserve (:user/review (meta cleaned))))
    (is (= [:child] cleaned-child))
    (is (= #{:nested} (:user/payload (meta cleaned-child))))
    (is (= {:note "keep nested user metadata"}
           (meta (:user/payload (meta cleaned-child)))))
    (is (nil? (reader/ordered-occurrences cleaned)))
    (is (nil? (:uniform.reader/form-id (meta cleaned-child))))
    (is (nil? (meta cleaned-reader-only)))
    (doseq [form ['token {:literal :value} #{:literal} [] '(:literal)]]
      (let [marked (with-meta form {:uniform.reader/form-id :internal
                                    :uniform.macro-expansion/node-id :expanded})]
        (is (nil? (meta (reader/strip-reader-internal-metadata marked)))))
      (is (= {} (meta (reader/strip-reader-internal-metadata (with-meta form {}))))))
    (is (= {:status :passed}
           (b/p15-s23-trusted-carrier-validation cleaned-reader-only :default-only)))
    (is (= {:doc "ordinary metadata"} (meta cleaned-ordinary)))
    (is (= {:status :rejected :reason :carrier-metadata
            :class "clojure.lang.PersistentVector"}
           (select-keys
            (b/p15-s23-trusted-carrier-validation cleaned-ordinary :default-only)
            [:status :reason :class])))))

(deftest empty-collections-and-quoted-nested-collections-retain-identities
  (let [table (b/stage1-reader-table)
        empty-result (parse "empty.uform" "{} #{} [] ()" table
                            (tokenize "empty.uform" "{} #{} [] ()" table true))
        empty-forms (:parsed-values empty-result)
        quote-text "'{:k #{:x :x} :k2 1 :k2 2}"
        quote-result (parse "quoted.uform" quote-text table
                            (tokenize "quoted.uform" quote-text table true))
        quoted (reader/rehydrate-ordered-form-tree
                (:form-tree quote-result) (first (:root-form-ids quote-result)))
        quoted-map (second quoted)
        nested-set (:value (second (reader/ordered-occurrences quoted-map)))]
    (doseq [form empty-forms]
      (is (keyword? (:uniform.reader/form-id (meta form))))
      (is (= [] (reader/ordered-occurrences form))))
    (is (= 'quote (first quoted)))
    (is (= 6 (count (reader/ordered-occurrences quoted-map))))
    (is (= 2 (count (reader/ordered-occurrences nested-set))))))

(deftest stage0-source-reader-preserves-duplicate-collection-occurrences
  (let [path "stage0-occurrences.uform"
        records (b/read-source-form-records path "{:k 1 :k 2} #{:x :x}")
        map-form (:form (first records))
        set-form (:form (second records))]
    (is (= 4 (count (reader/ordered-occurrences map-form))))
    (is (= 2 (count (reader/ordered-occurrences set-form))))
    (is (= 2 (get map-form :k)))
    (is (= 1 (count set-form)))
    (is (= :map-key (-> map-form reader/ordered-occurrences first :role)))
    (is (= :set-item (-> set-form reader/ordered-occurrences first :role)))
    (is (keyword? (:uniform.reader/form-id (meta map-form))))))

(deftest stage0-numeric-representation-remains-host-compatible
  (let [path "stage0-numeric-compat.uform"
        text (str "9223372036854775807 -9223372036854775808 "
                  "9223372036854775808 9223372036854775807N "
                  "1.25M 1.25 1/2 1/0")
        read-values #(mapv :form (b/read-source-form-records path text))
        cold (read-values)
        warm (read-values)]
    (is (= cold warm))
    (is (instance? Long (nth cold 0)))
    (is (instance? Long (nth cold 1)))
    (is (instance? clojure.lang.BigInt (nth cold 2)))
    (is (instance? clojure.lang.BigInt (nth cold 3)))
    (is (= 1.25M (nth cold 4)))
    (is (instance? java.math.BigDecimal (nth cold 4)))
    (is (instance? Double (nth cold 5)))
    (is (ratio? (nth cold 6)))
    (is (= :deferred (get-in (nth cold 7) [:semantic-validation]))))
  (let [table (b/stage1-reader-table)]
    (doseq [text ["9223372036854775807N" "1.25M"]]
      (let [failure (ex-data (rejection #(tokenize "strict-c2.uform" text table false)))]
        (is (= "STAGE1READER007" (:id failure)))))))

(deftest frozen-stage1-table-uses-the-explicit-host-oracle-boundary
  (let [host-calls (atom [])
        original-host-reader b/read-source-form-records-host-oracle]
    (with-redefs [b/read-source-form-records
                  (fn [& _] (throw (AssertionError. "public source callback is not an input here")))
                  b/read-source-form-records-host-oracle
                  (fn [path text]
                    (swap! host-calls conj path)
                    (original-host-reader path text))]
      (is (map? (b/stage1-reader-table)))
      (is (some #{b/stage1-reader-source-path} @host-calls)))))

(deftest actual-form-errors-retain-the-owning-diagnostic-and-provenance
  (let [table (b/stage1-reader-table)]
    (doseq [[text expected] [["]" "STAGE1READER001"] ["([)]" "STAGE1READER001"]
                           ["(" "STAGE1READER002"] ["{:a 1 :b}" "STAGE1READER005"]
                           ["^:a 1" "C2-METADATA"] ["^1 x" "C2-METADATA"]
                           ["^:a" "C2-METADATA"] ["'" "C2-ABBREV"]
                           ["#inst" "STAGE1READER004"] ["#uuid \"invalid\"" "STAGE1READER004"]]
            extension [".uform"]]
      (let [path (str "malformed" extension) tokens (tokenize path text table true)
            direct (rejection #(parse path text table tokens))
            facade (rejection #(b/stage1-reader-products-from-token-stream path text table tokens))]
        (is (= expected (:id (ex-data direct))))
        (is (= (ex-data direct) (ex-data facade)))
        (is (= path (get-in (ex-data direct) [:source-span :source])))
        (is (keyword? (:token-id (ex-data direct))))))))

(deftest existing-native-join-refusals-precede-form-construction
  (let [path "join.uform" text "1 2" table (b/stage1-reader-table)
        tokens (tokenize path text table false)
        alterations [[:kind (assoc tokens :kind :wrong)] [:source-path (assoc tokens :source-path "wrong")]
                     [:source-id (assoc tokens :source-id "wrong")] [:reader-table-id (assoc tokens :reader-table-id "wrong")]
                     [:tokens (update tokens :token-count inc)]]
        unexpected (fn [& _] (throw (AssertionError. "No context or parse after join refusal")))]
    (with-redefs [b/line-start-indices unexpected b/stage1-reader-token-index unexpected b/form-kind unexpected]
      (doseq [[field altered] alterations]
        (let [failure (ex-data (rejection #(parse path text table altered)))]
          (is (= "STAGE1PIPE004" (:id failure)))
          (is (= field (first (:missing-fields failure)))))))))

(deftest lazy-index-and-owner-roots-remain-late-at-original-expression-positions
  (let [path "late.uform" text "1 2" table (b/stage1-reader-table)
        tokens (tokenize path text table false) ports (operations) events (atom [])
        digest (var-get #'b/sha256-hex) starts (var-get #'b/line-start-indices)
        index (var-get #'b/stage1-reader-token-index) hash (var-get #'b/reader-canonical-hash)
        kind (var-get #'b/form-kind)]
    (with-redefs [b/sha256-hex (fn [s]
                               (swap! events conj (cond (= s text) :source-digest
                                                       (= s (pr-str table)) :table-digest
                                                       :else :trivia-digest))
                               (digest s))
                  b/line-start-indices
                  (fn [s]
                    (swap! events conj :line-starts)
                    (alter-var-root #'b/stage1-reader-token-index
                                    (constantly (fn [ts]
                                                  (swap! events conj :late-index)
                                                  (alter-var-root #'b/reader-canonical-hash
                                                                  (constantly (fn [v] (swap! events conj :late-hash) (hash v))))
                                                  (index ts))))
                    (starts s))
                  b/stage1-reader-token-index (fn [& _] (throw (AssertionError. "Early token index")))
                  b/reader-canonical-hash (fn [& _] (throw (AssertionError. "Early trivia hash")))
                  b/form-kind (fn [v] (swap! events conj :kind)
                                (alter-var-root #'b/form-kind (constantly (fn [x] (swap! events conj :late-kind) (kind x))))
                                (kind v))]
      (is (= [1N 2N] (:parsed-values (reader/build-compatibility-forms path text table tokens ports))))
      (is (= [:source-digest :table-digest :line-starts :late-index
              :late-hash :trivia-digest :kind :late-hash :trivia-digest :late-kind]
             @events)))))

(deftest token-index-is-delayed-on-empty-input-and-forced-once-per-product
  (let [path "index.uform" table (b/stage1-reader-table) index (var-get #'b/stage1-reader-token-index)
        empty-tokens (tokenize path "" table true) tokens (tokenize path "1 2" table true) calls (atom 0)]
    (with-redefs [b/stage1-reader-token-index (fn [ts] (swap! calls inc) (index ts))]
      (is (= [] (:parsed-values (parse path "" table empty-tokens))))
      (is (zero? @calls))
      (is (= [1N 2N] (:parsed-values (parse path "1 2" table tokens))))
      (is (= 1 @calls))
      (parse path "1 2" table tokens)
      (is (= 2 @calls)))))

(deftest returning-pipeline-failures-preserve-all-ordered-native-checks
  (let [path "checks.uform" text "1" table (b/stage1-reader-table)
        tokens (-> (tokenize path text table false)
                   (assoc :kind :wrong :source-path "wrong" :source-id "wrong" :reader-table-id "wrong")
                   (update :token-count inc))
        calls (atom [])]
    (with-redefs [b/stage1-reader-pipeline-fail!
                  (fn [_ _ _ data]
                    (swap! calls conj [:first (:missing-fields data)])
                    (alter-var-root #'b/stage1-reader-pipeline-fail!
                                    (constantly (fn [_ _ _ later] (swap! calls conj [:later (:missing-fields later)]) nil)))
                    nil)]
      (is (= [1N] (:parsed-values (parse path text table tokens))))
      (is (= [[:first [:kind]] [:later [:source-path]] [:later [:source-id]]
              [:later [:reader-table-id]] [:later [:tokens :token-count]]]
             @calls)))))

(deftest owner-exception-identity-and-tagged-decoder-containment-stay-intact
  (let [path "owners.uform" table (b/stage1-reader-table) sentinel (ex-info "owner sentinel" {:owner :forms})
        list-tokens (tokenize path "(1)" table false)
        atom-tokens (update-in (tokenize path "1" table false) [:tokens 0] dissoc :decoded)
        tag-tokens (tokenize path "#uuid \"invalid\"" table false)]
    (with-redefs [b/stage1-reader-span (fn [& _] (throw sentinel))]
      (is (identical? sentinel (rejection #(parse path "(1)" table list-tokens)))))
    (with-redefs [b/stage1-reader-decode-atom (fn [& _] (throw sentinel))]
      (is (identical? sentinel (rejection #(parse path "1" table atom-tokens)))))
    (with-redefs [b/stage1-reader-fail! (fn [& _] (throw sentinel))]
      (is (identical? sentinel (rejection #(parse path "(" table (tokenize path "(" table false))))))
    (with-redefs [edn/read-string (fn [& _] (throw sentinel))]
      (let [failure (rejection #(parse path "#uuid \"invalid\"" table tag-tokens))]
        (is (not (identical? sentinel failure)))
        (is (= "STAGE1READER004" (:id (ex-data failure))))
        (is (= "owner sentinel" (:cause-message (ex-data failure))))))))

(deftest native-joins-do-not-authenticate-token-semantics-or-discover-inputs
  (let [path "supplied.uform" text "1" table (b/stage1-reader-table)
        tokens (assoc-in (tokenize path text table false) [:tokens 0 :decoded] 'forged)
        ports (assoc (operations) :nodes (atom {:forged true}) :read-form (fn [& _] (throw (AssertionError. "Not an owner port"))))
        unexpected (fn [& _] (throw (AssertionError. "No source discovery")))]
    (with-redefs [b/stage1-reader-table unexpected b/read-source-form-records unexpected
                  b/reader-project-context-for-source unexpected]
      (let [result (reader/build-compatibility-forms path text table tokens ports)]
        (is (= ['forged] (:parsed-values result)))
        (is (= :integer (get-in result [:form-tree 0 :kind])))
        (is (= #{:records :form-tree :root-form-ids :parsed-values} (set (keys result))))))))

(deftest compatibility-form-facade-retains-its-public-arity
  (is (= '([source-path source-text table token-stream])
         (:arglists (meta #'b/stage1-reader-products-from-token-stream)))))

(deftest ordered-location-index-is-scoped-and-observationally-identical
  (let [path "ordered-locations.uform"
        calls (atom [])
        measure b/utf8-byte-count]
    (doseq [text ["; title\r\n{:a 0 :b 1}\r[:x :y]\n#{:z}"
                  "\n\n    [1\t2]\n\n"
                  "; 𝄞\r\n{:a \"é\" :b \"😀\"}\r[:x]\n"]]
      (let [normal (b/read-source-form-records path text)
            _ (reset! calls [])
            bypass (with-redefs [b/utf8-byte-count
                                 (fn [s] (swap! calls conj s) (measure s))]
                     (b/read-source-form-records path text))
            edges #(mapcat :ordered-occurrences %)]
        (is (= normal bypass))
        (is (= (map :span (edges normal)) (map :span (edges bypass))))
        (is (seq (edges normal)))
        (is (some #(and (pos? (count %)) (< (count %) (count text))) @calls))
        (is (nil? @(ns-resolve 'uniform.bootstrap '*ordered-ascii-locations*)))))))
