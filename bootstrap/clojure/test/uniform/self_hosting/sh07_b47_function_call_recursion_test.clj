(ns uniform.self-hosting.sh07-b47-function-call-recursion-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]))

(deftest sh07-b47-streamed-mir-digest-preserves-canonical-printer-bytes
  (let [value {:reader/text (str (char 0x03a9) (String. (Character/toChars 0x1f680)))
               :reader/nodes [{:node/id 1 :node/name (with-meta 'reader/node {:fixture true})}
                              {:node/id 2 :node/children (list 4 3 2)}]
               :reader/imports #{:reader/local :reader/canonical}
               :reader/canonical-key-collision
               (array-map #{1} :set-key [1] :vector-key)}]
    (doseq [namespace-maps? [false true]
            print-meta? [false true]
            print-length [nil 2]
            print-level [nil 3]
            print-dup? [false true]]
      (binding [*print-namespace-maps* namespace-maps?
                *print-meta* print-meta?
                *print-length* print-length
                *print-level* print-level
                *print-dup* print-dup?]
        (is (= (str "sha256:"
                    (bootstrap/sha256-hex
                     (pr-str (bootstrap/c-backend-canonical-value value))))
               (bootstrap/p15-s23-c11-mir-digest value)))))))

(deftest sh07-b47-exact-comparison-shares-unchanged-core-data
  (let [normalize bootstrap/sh07-core-exact-comparison-value
        stable {:node/id 7 :node/children [:left :right]}
        unchanged [stable stable]
        scaled [:uniform/exact-big-decimal "120" 2]
        input (with-meta {:nodes (with-meta [stable 1.20M] {:fixture true})}
                {:fixture true})
        normalized (normalize input)]
    (is (identical? unchanged (normalize unchanged)))
    (is (identical? stable (get-in normalized [:nodes 0])))
    (is (= {:nodes [stable scaled]} normalized))
    (is (nil? (meta normalized)))
    (is (nil? (meta (:nodes normalized))))
    (is (not= (normalize 1.2M) (normalize 1.20M)))
    (is (= {scaled :last} (normalize (array-map 1.20M :first scaled :last))))
    (is (= {:decimal scaled} (normalize (sorted-map :decimal 1.20M))))))

(defn- repository-root
  []
  (let [resource
        (io/resource
         "uniform/self_hosting/sh07_b47_function_call_recursion_test.clj")]
    (when-not resource
      (throw
       (ex-info
        "SH-07-B47 function/call test source is not on the classpath"
        {:id "SH07-B47-TEST-SOURCE"})))
    (loop [candidate (.getParent (.toPath (io/file (.toURI resource))))]
      (cond
        (nil? candidate)
        (throw
         (ex-info
          "Repository root could not be located"
          {:id "SH07-B47-REPOSITORY-ROOT"}))

        (.isFile (.toFile (.resolve candidate "deps.edn")))
        candidate

        :else
        (recur (.getParent candidate))))))

(def ^:private root (delay (repository-root)))
(def ^:private fixture-root
  (str "bootstrap/clojure/fixtures/self-hosting/sh-07/"
       "b47-function-call-recursion/accepted"))
(def ^:private basename "function-call-recursion")
(def ^:private extensions [".uform"])
(def ^:private expected-function-names
  '#{ordered-target acyclic-caller self-recursive-call
     self-recursive-recur mutual-left mutual-right
     namespace-target lexical-shadow-call})
(def ^:private function-record-keys
  #{:ordinal :function-core-node-id :function-form-id :function-syntax-id
    :body-core-node-id :parameter-binding-ids :fixed-arity
    :definition-kind :definition-binding-id :definition-core-node-id
    :definition-name})
(def ^:private call-edge-keys
  #{:ordinal :call-core-node-id
    :caller-function-syntax-id :caller-function-core-node-id
    :callee-binding-id :callee-definition-syntax-id
    :callee-function-syntax-id :callee-function-core-node-id
    :argument-core-node-ids :ordered-evaluation-node-ids
    :evaluation-order :classification})
(def ^:private recursion-component-keys
  #{:ordinal :kind :function-syntax-ids :function-core-node-ids
    :internal-call-edge-ordinals})
(def ^:private zero-id
  (str "sha256:" (apply str (repeat 64 "0"))))

(defn- path
  [relative]
  (str (.resolve @root relative)))

(defn- fixture-path
  [extension]
  (path (str fixture-root "/" basename extension)))

(defn- source-bytes
  [source-path]
  (java.nio.file.Files/readAllBytes (.toPath (io/file source-path))))

(defn- required-var
  [symbol]
  (or (ns-resolve 'uniform.bootstrap symbol)
      (throw
       (ex-info
        "Required SH-07-B47 coordinator adapter is absent"
        {:id "SH07-B47-ADAPTER-ABSENT"
         :symbol symbol
         :required-signatures
         {'sh07-core-file-artifact '[source-path]
          'sh07-core-artifact-identity-input '[artifact]
          'sh07-core-verification-checks
          '[artifact expected upstream-verification]}}))))

(def ^:private artifacts (atom {}))

(defn- file-artifact
  [extension]
  (or (get @artifacts extension)
      (let [artifact
            ((required-var 'sh07-core-file-artifact)
             (fixture-path extension))]
        (swap! artifacts assoc extension artifact)
        artifact)))

(defn- core
  [artifact]
  (get-in artifact [:uniform-core-boundary :canonical-core-artifact]))

(defn- request
  [artifact]
  (get-in artifact [:uniform-core-boundary :authenticated-core-request]))

(defn- identity-input
  [artifact]
  ((required-var 'sh07-core-artifact-identity-input) artifact))

(defn- required-product
  [artifact product]
  (let [value (get (core artifact) product ::absent)]
    (when (= ::absent value)
      (throw
       (ex-info
        "Required SH-07-B47 canonical-core product is absent"
        {:id "SH07-B47-PRODUCT-ABSENT"
         :product product
         :required-products
         [:function-records :call-edges :recursion-components]})))
    (when-not (vector? value)
      (throw
       (ex-info
        "Required SH-07-B47 canonical-core product is not a vector"
        {:id "SH07-B47-PRODUCT-SHAPE"
         :product product
         :actual-type (some-> value class .getName)})))
    value))

(defn- exactly-once-index
  [records key-name]
  (let [index (into {} (map (juxt key-name identity)) records)]
    (when-not (= (count records) (count index))
      (throw
       (ex-info
        "SH-07-B47 product identifiers are ambiguous"
        {:id "SH07-B47-AMBIGUOUS-INDEX"
         :key key-name
         :record-count (count records)
         :unique-count (count index)})))
    index))

(defn- function-by-name
  [artifact]
  (let [records (required-product artifact :function-records)
        index (into {} (map (juxt :definition-name identity)) records)]
    (when-not (= (count records) (count index))
      (throw
       (ex-info
        "Named SH-07-B47 functions are not unique"
        {:id "SH07-B47-AMBIGUOUS-FUNCTION-NAME"})))
    index))

(defn- call-edge-name-view
  [artifact]
  (let [functions (required-product artifact :function-records)
        by-core (into {} (map (juxt :function-core-node-id
                                    :definition-name)
                              functions))
        by-syntax (into {} (map (juxt :function-syntax-id
                                      :definition-name)
                                functions))]
    (mapv
     (fn [edge]
       {:ordinal (:ordinal edge)
        :caller (get by-core (:caller-function-core-node-id edge))
        :callee (get by-syntax (:callee-function-syntax-id edge))
        :classification (:classification edge)})
     (required-product artifact :call-edges))))

(defn- component-name-view
  [artifact]
  (let [functions (required-product artifact :function-records)
        by-syntax (into {} (map (juxt :function-syntax-id
                                      :definition-name)
                                functions))]
    (mapv
     (fn [component]
       {:kind (:kind component)
        :functions (mapv by-syntax (:function-syntax-ids component))
        :internal-call-edge-ordinals
        (:internal-call-edge-ordinals component)})
     (required-product artifact :recursion-components))))

(defn- failed-verification-checks
  [altered expected]
  (set
   (for [[check passed?]
         ((required-var 'sh07-core-verification-checks)
          altered expected {:status :passed})
         :when (not (true? passed?))]
     check)))

(defn- update-product
  [artifact product update-function]
  (update-in artifact
             [:uniform-core-boundary :canonical-core-artifact product]
             update-function))

(defn- execute-core
  [function arguments]
  (bootstrap/sh07-core-execute!
   (fixture-path ".uform") function arguments))

(defn- coordinated-call-and-edge-substitution
  [carrier]
  (let [replacement-call (get-in carrier [:calls 1])
        replacement-edge (get-in carrier [:call-edges 1])
        call-fields
        (select-keys
         replacement-call
         [:operator-node-id :operator-binding-id
          :argument-node-ids :ordered-evaluation-node-ids])
        edge-fields
        (select-keys
         replacement-edge
         [:callee-binding-id :callee-definition-syntax-id
          :callee-function-syntax-id :callee-function-core-node-id
          :argument-core-node-ids :ordered-evaluation-node-ids])]
    (-> carrier
        (update-in [:calls 0] merge call-fields)
        (update-in [:call-edges 0] merge edge-fields))))

(defn- two-i64-current-core [extension]
  ;; The existing canonical producer, not the fused main-only C6 family.
  (let [source-path (path (str fixture-root "/two-i64-local-call" extension))
        stage (fn [label operation]
                (println (pr-str {:two-i64-source-stage label :event :begin}))
                (let [start (System/nanoTime) value (operation)]
                  (println (pr-str {:two-i64-source-stage label :event :complete
                                    :elapsed-ms (quot (- (System/nanoTime) start) 1000000)}))
                  value))
        reader-path (path "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
        syntax-path (path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        invocation {:reader-source-path reader-path
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                              :source-path syntax-path}
                    :macro-source-mode :development-current}
        reader-invocation (dissoc invocation :macro-source-mode)
        syntax (stage :c3 #(bootstrap/compiler-c3-syntax-source-artifact
                           source-path (slurp source-path)
                           (bootstrap/reader-project-context-for-source source-path)
                           nil nil reader-path reader-invocation))
        expanded (stage :sh05 #(bootstrap/sh05-macro-artifact-from-c3-artifact
                                source-path syntax reader-invocation :development-current))
        resolved (stage :sh06 #(bootstrap/sh06-resolution-artifact-from-sh05-artifact
                                source-path expanded
                                {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
                                reader-path invocation))
        artifact (stage :sh07 #(bootstrap/sh07-core-from-resolution-artifact resolved invocation))
        report (stage :fresh-sh07-verification #(bootstrap/sh07-core-artifact-verification artifact invocation))]
    {:artifact artifact :report report :resolved resolved :source-path source-path
     :invocation invocation}))

(defn- assert-two-i64-canonical-call [extension mutation-checks?]
  ;; These are resolved source declarations, not C7 compatibility or C10 proof.
  (let [{:keys [artifact report resolved source-path invocation]} (two-i64-current-core extension)
        product (core artifact) input (request artifact)
        functions (function-by-name artifact)
        callee (get functions 'identity-i64) caller (get functions 'forward-i64)
        nodes (exactly-once-index (:nodes product) :node-id)
        bindings (exactly-once-index (:binding-table input) :binding-id)
        forms (exactly-once-index (:forms input) :form-id)
        call (first (:calls product)) edge (first (:call-edges product))
        operator (get nodes (:operator-node-id call))
        argument (get nodes (first (:argument-node-ids call)))
        callee-parameter (first (:parameter-binding-ids callee))
        caller-parameter (first (:parameter-binding-ids caller))]
    (is (= :accepted (:status artifact)))
    (is (= :passed (:status report)) (pr-str (:failed-checks report)))
    (is (= '#{identity-i64 forward-i64} (set (keys functions))))
    (is (= [2 1 1] [(count (:function-records product)) (count (:calls product)) (count (:call-edges product))]))
    (is (= [] (:recursion-components product)))
    (is (= source-path (get-in artifact [:provenance :source-path])
           (get-in product [:provenance :actual-source-path])))
    (is (= {:C7 :pending :C8 :pending :C9 :pending :C10 :pending}
           (get-in artifact [:execution-boundary :downstream-fact-statuses])))
    (is (= [:meta :jvm [] [] :safe]
           ((juxt :profile :target :effects :capabilities :safety) (:module product))))
    (doseq [function [callee caller]]
      (let [signature (:signature function) parameter (first (:parameters signature))
            result (:return signature) fn-node (get nodes (:function-core-node-id function))]
        (is (= 1 (:fixed-arity function) (count (:parameter-binding-ids function))))
        (is (= signature (get-in fn-node [:attributes :signature])))
        (is (= :sh07-atomic-function-signature-v1 (:rule-version signature)))
        (is (= [:uniform.type/i64 :uniform.type/i64] [(:type-id parameter) (:type-id result)]))
        (is (= [0] (:parameter-source-child-indexes signature)))
        (doseq [declaration [parameter result]]
          (is (= [:core :type 'uniform.core 'I64]
                 ((juxt :binding-class :kind :namespace :name) (get bindings (:type-binding-id declaration)))))
          (is (= 'I64 (:value (get forms (:type-form-id declaration)))))
          (is (= (:type-syntax-id declaration) (:syntax-id (get forms (:type-form-id declaration))))))
        (is (= (:function-syntax-id function) (get-in fn-node [:source :syntax-id])))
        (is (= (:function-form-id function) (get-in fn-node [:source :form-id])))))
    (is (not= callee-parameter caller-parameter))
    (is (= ['x 'y] (mapv #(get-in bindings [% :name]) [callee-parameter caller-parameter])))
    (is (= [:reference :operator 'identity-i64]
           [(:core-form operator) (get-in operator [:attributes :position]) (get-in operator [:attributes :symbol])]))
    (is (= [(:definition-binding-id callee)] (:resolved-binding-ids operator)))
    (is (= [(:definition-binding-id callee) (:operator-binding-id call) (:callee-binding-id edge)]
           (repeat 3 (:definition-binding-id callee))))
    (is (= :reference (:core-form argument)))
    (is (= [caller-parameter] (:resolved-binding-ids argument)))
    (is (= caller-parameter (get-in argument [:attributes :binding-id])))
    (is (= 'y (get-in argument [:attributes :symbol])))
    (is (= [(:operator-node-id call) (:node-id argument)] (:ordered-evaluation-node-ids call)
           (:ordered-evaluation-node-ids edge)))
    (is (= [(:node-id argument)] (:argument-node-ids call) (:argument-core-node-ids edge)))
    (is (= :operator-then-arguments (:evaluation-order call) (:evaluation-order edge)))
    (is (= :local-function (:classification edge)))
    (is (= (:function-core-node-id caller) (:caller-function-core-node-id edge)))
    (is (= (:function-syntax-id caller) (:caller-function-syntax-id edge)))
    (is (= (:function-core-node-id callee) (:callee-function-core-node-id edge)))
    (is (= (:function-syntax-id callee) (:callee-function-syntax-id edge)))
    (is (= (:definition-syntax-id (get bindings (:definition-binding-id callee)))
           (:callee-definition-syntax-id edge)))
    (doseq [node [operator argument (get nodes (:core-node-id call))]]
      (is (= (get-in node [:source :syntax-id]) (:syntax-id (get forms (get-in node [:source :form-id]))))))
    (is (= (slurp (path (str fixture-root "/two-i64-local-call.uform")))
           (slurp (path (str fixture-root "/two-i64-local-call.qst")))))
    (println (pr-str {:two-i64-canonical extension :artifact-id (:artifact-id artifact)
                      :function-names (mapv :definition-name (:function-records product))
                      :call-count (count (:calls product)) :fresh-status (:status report)}))
    (when mutation-checks?
      ;; Original development session builds its own expected Core and verifies
      ;; the actual resolver parent; candidates never replace those products.
      (let [session (bootstrap/sh07-core-verification-session resolved invocation)
            verify #(bootstrap/sh07-core-artifact-verification-against-expected % session)
            caller-index (:ordinal caller)
            operator-index (first (keep-indexed #(when (= (:node-id operator) (:node-id %2)) %1) (:nodes product)))
            call-index (first (keep-indexed #(when (= (:core-node-id call) (:node-id %2)) %1) (:nodes product)))
            mutations
            [#(update-product % :function-records (fn [rows] (assoc-in rows [caller-index :parameter-binding-ids] [])))
             #(update-product % :function-records (fn [rows] (assoc-in rows [caller-index :parameter-binding-ids] [callee-parameter])))
             #(update-product % :function-records (fn [rows] (assoc-in rows [caller-index :signature :return :type-id] :uniform.type/bool)))
             #(update-product % :calls (fn [rows] (assoc-in rows [0 :argument-node-ids] [])))
             #(update-product % :calls (fn [rows] (assoc-in rows [0 :ordered-evaluation-node-ids] (vec (reverse (:ordered-evaluation-node-ids call))))))
             #(update-product % :nodes (fn [rows] (assoc-in rows [operator-index :source :syntax-id] (get-in argument [:source :syntax-id]))))
             #(update-product % :call-edges (fn [rows] (assoc-in rows [0 :callee-function-core-node-id] (:function-core-node-id caller))))
             #(-> %
                  (update-product :calls (fn [rows] (assoc-in rows [0 :operator-binding-id] (:definition-binding-id caller))))
                  (update-product :nodes (fn [rows] (assoc-in rows [call-index :resolved-binding-ids] [(:definition-binding-id caller)])))
                  (update-product :call-edges (fn [rows] (update rows 0 merge
                    {:callee-binding-id (:definition-binding-id caller)
                     :callee-definition-syntax-id (:definition-syntax-id (get bindings (:definition-binding-id caller)))
                     :callee-function-syntax-id (:function-syntax-id caller)
                     :callee-function-core-node-id (:function-core-node-id caller)}))))]]
        (is (= :ready (:status session)))
        (is (= :passed (:status (verify artifact))))
        (doseq [mutate mutations]
          (let [candidate (mutate artifact) rejected (verify candidate)]
            (is (not= artifact candidate))
            (is (= :failed (:status rejected)))
            (is (seq (:failed-checks rejected)))))
        (is (= :failed (:status (bootstrap/sh07-core-artifact-verification-against-expected
                                 artifact (assoc session :expected-artifact-id zero-id)))))))))

(deftest sh07-b47-two-i64-call-current-uniform-composition
  (assert-two-i64-canonical-call ".uform" true))

(deftest sh07-b47-two-i64-call-current-qst-composition
  (assert-two-i64-canonical-call ".qst" false))

(deftest sh07-b47-two-i64-call-paired-bytes-and-seed-parser
  ;; Cheap seed-parser parity is not a second current-reader/Core execution.
  (let [paths (mapv #(path (str fixture-root "/two-i64-local-call" %)) extensions)
        texts (mapv slurp paths)
        forms (mapv bootstrap/read-forms paths texts)]
    (is (= (seq (source-bytes (first paths))) (seq (source-bytes (second paths)))))
    (is (= (first forms) (second forms)))
    (is (= '[(defn ^I64 identity-i64 [^I64 x] x)
             (defn ^I64 forward-i64 [^I64 y] (identity-i64 y))]
           (vec (rest (first forms)))))))

(defn- duplicate-call-and-edge-substitution
  [carrier]
  (let [replacement-call (get-in carrier [:calls 1])
        replacement-edge
        (assoc (get-in carrier [:call-edges 1]) :ordinal 0)]
    (-> carrier
        (assoc-in [:calls 0] replacement-call)
        (assoc-in [:call-edges 0] replacement-edge))))

(deftest sh07-b47-atomic-signature-lowering-development-kernel
  ;; Normalized graphs execute the current Uniform lowering pass. Source
  ;; authentication and C7 legality are separate composition obligations.
  (let [plan (:plan (bootstrap/sh07-core-current-binding!))
        invoke #(bootstrap/p15-s23-stage2-runtime-execute-function
                 {:engine :uniform-sh07-development-fixture :compiler-artifact-plan? true} plan %1 %2)
        sha #(str "sha256:" (format "%064x" %))
        counter (atom 0) forms (atom {})]
    (letfn [(make! [value]
              (let [m (meta value)
                    t (or (:type m) (:tag m))]
                (if t
                  (let [stripped (with-meta value nil)
                        t-form (make! t)
                        target-form (make! stripped)
                        n (swap! counter inc)
                        form {:form-id (sha n) :syntax-id (sha (+ n 1000)) :value stripped
                              :kind :metadata-wrapper
                              :child-form-ids [(:form-id t-form) (:form-id target-form)]
                              :scope-id (sha 5000) :metadata (or m {:type t})
                              :origin-chain [] :generated-origin []}]
                    (swap! forms assoc (:form-id form) form)
                    (swap! forms assoc-in [(:form-id t-form) :parent-form-id] (:form-id form))
                    (swap! forms assoc-in [(:form-id target-form) :parent-form-id] (:form-id form))
                    form)
                  (let [children (mapv make! (if (coll? value) (vec value) []))
                        n (swap! counter inc)
                        form {:form-id (sha n) :syntax-id (sha (+ n 1000)) :value value
                              :kind (cond (vector? value) :vector (seq? value) :list
                                          (symbol? value) :symbol (keyword? value) :keyword :else :integer)
                              :child-form-ids (mapv :form-id children) :scope-id (sha 5000)
                              :metadata {} :origin-chain [] :generated-origin []}]
                    (swap! forms assoc (:form-id form) form)
                    (doseq [child children] (swap! forms assoc-in [(:form-id child) :parent-form-id] (:form-id form)))
                    form))))
            (input [form]
              (let [param-slot (get @forms (get (:child-form-ids form) 1))
                    parameters (if (= :metadata-wrapper (:kind param-slot))
                                 (get @forms (second (:child-form-ids param-slot)))
                                 param-slot)
                    paths (bootstrap/sh07-core-parameter-binding-paths (:value parameters) [])
                    locals (mapv (fn [ordinal entry]
                                   (let [slot (get @forms (get (:child-form-ids parameters) (first (:path entry))))
                                         parameter (if (= :metadata-wrapper (:kind slot))
                                                     (get @forms (second (:child-form-ids slot)))
                                                     slot)]
                                     {:binding-id (sha (+ 5002 ordinal)) :binding-class :lexical :kind :local :name (:name entry)
                                      :scope-id (sha 5000) :definition-syntax-id (:syntax-id parameter)})) (range) paths)
                    cores [{:binding-id (sha 5001) :binding-class :core :kind :type :name 'I64
                            :namespace 'uniform.core :definition-syntax-id (sha 6000)}
                           {:binding-id (sha 5101) :binding-class :core :kind :type :name 'Bool
                            :namespace 'uniform.core :definition-syntax-id (sha 6100)}
                           {:binding-id (sha 5201) :binding-class :core :kind :type :name 'List
                            :namespace 'uniform.core :definition-syntax-id (sha 6200)}
                           {:binding-id (sha 5301) :binding-class :core :kind :type :name 'Vector
                            :namespace 'uniform.core :definition-syntax-id (sha 6300)}
                           {:binding-id (sha 5401) :binding-class :core :kind :type :name 'Map
                            :namespace 'uniform.core :definition-syntax-id (sha 6400)}]
                    by-name (into {} (map (juxt :name identity) (into locals cores)))
                    resolutions (into {} (for [value (vals @forms)
                                               :let [symbol (:value value)
                                                     name (if (and (symbol? symbol) (= "uniform.core" (namespace symbol)))
                                                            (clojure.core/symbol (clojure.core/name symbol)) symbol)]
                                               :when (contains? by-name name)
                                               :let [binding (get by-name name) core? (= :core (:binding-class binding))]]
                                           [(:syntax-id value)
                                            {:symbol (:value value) :binding-id (:binding-id binding)
                                             :position (if core? :type :expression)
                                             :resolution-order (if (and (symbol? symbol) (namespace symbol)) :fully-qualified-namespace-binding
                                                                 (if core? :profile-allowed-core-binding :local-lexical-binding))}]))]
                {:module {:namespace 'demo.signature :profile :meta :target :jvm :effects #{} :capabilities #{} :safety :safe}
                 :lineage {:authenticated-sh06-artifact-id (sha 6001) :sh06-semantic-projection-id (sha 6002)}
                 :internal-indexes {:forms {:by-id @forms :by-syntax (into {} (map (juxt :syntax-id identity) (vals @forms)))}
                                    :bindings {:by-id (into {} (map (juxt :binding-id identity) (into locals cores)))
                                               :by-definition (into {} (map (juxt :definition-syntax-id identity) locals))}
                                    :resolutions {:by-reference resolutions}}}))]
      (let [form (make! '(fn ^{:type I64} [^I64 x] x)) request (input form)
            header (invoke 'sh07-function-header [request form])
            lowered (invoke 'sh07-lower-fn [request (invoke 'sh07-empty-state []) form])
            node (last (get-in lowered [:state :nodes])) signature (get-in node [:attributes :signature])]
        (is (= :accepted (:status header)))
        (is (= 2 (:body-index header)))
        (is (= :accepted (:status lowered)) (pr-str lowered))
        (is (= :sh07-atomic-function-signature-v1 (:lowering-rule-version node)))
        (is (= 1 (get-in node [:attributes :fixed-arity])))
        (is (= '[x] (get-in node [:attributes :parameters])))
        (is (= [0] (:parameter-source-child-indexes signature)))
        (is (= :uniform.type/i64 (get-in signature [:parameters 0 :type-id]) (get-in signature [:return :type-id])))
        (is (= [(sha 5002)] (:resolved-binding-ids node)))
        (is (true? (invoke 'sh07-signature-valid? [signature 1])))
        (is (true? (invoke 'sh07-function-node-signature-valid? [node])))
        (let [record (first (invoke 'sh07-build-function-records [(:state lowered)]))
              key [(:node-id node) nil] indexes {:functions {key record}}
              param-slot (get @forms (get (:child-form-ids form) 1))
              parameter-vector (get @forms (second (:child-form-ids param-slot)))
              marker (get @forms (get (:child-form-ids parameter-vector) 0))
              type-form (get @forms (first (:child-form-ids marker)))]
          (is (true? (invoke 'sh07-source-core-map-declaration-join? [request marker form node indexes :function-type-marker])))
          (is (true? (invoke 'sh07-source-core-map-declaration-join? [request type-form form node indexes :function-type-declaration])))
          (is (false? (invoke 'sh07-source-core-map-declaration-join? [request marker form node indexes :function-type-declaration])))
          (is (false? (invoke 'sh07-source-core-map-parameter-join? [request type-form form node indexes :parameter])))
          (let [forged-signature (assoc-in signature [:parameters 0 :type-binding-id] (sha 8888))]
            (is (false? (invoke 'sh07-source-core-map-declaration-join?
                                [request type-form form (assoc-in node [:attributes :signature] forged-signature)
                                 (assoc-in indexes [:functions key :signature] forged-signature) :function-type-declaration])))))
        (doseq [bad [0 nil {} []]]
          (is (false? (invoke 'sh07-function-node-signature-valid? [(assoc-in node [:attributes :parameters] bad)]))))
        (doseq [mutant [(assoc signature :rule-version nil) (assoc signature :parameters [])
                        (assoc-in signature [:parameters 0 :type-id] :uniform.type/integer)]]
          (is (false? (invoke 'sh07-signature-valid? [mutant 1])))))
      (let [form (make! '(fn [^I64 x ^Bool y z] x))
            lowered (invoke 'sh07-lower-fn [(input form) (invoke 'sh07-empty-state []) form])
            node (last (get-in lowered [:state :nodes])) signature (get-in node [:attributes :signature])
            parameters (get @forms (get (:child-form-ids form) 1))]
        (is (= :accepted (:status lowered)))
        (is (= '[x y z] (get-in node [:attributes :parameters])))
        (is (= [(sha 5002) (sha 5003) (sha 5004)] (:resolved-binding-ids node)))
        (is (= [0 1 2] (:parameter-source-child-indexes signature)))
        (is (= [:uniform.type/i64 :uniform.type/bool nil] (mapv :type-id (:parameters signature))))
        (is (= [0 1 nil] (mapv :source-child-index (:parameters signature))))
        (is (= [:parameter-vector :function-type-marker :function-type-declaration :parameter
                :function-type-marker :function-type-declaration :parameter :parameter]
               (mapv second (invoke 'sh07-source-core-parameter-events [(input form) (:form-id parameters)])))))
      (let [form (make! '(fn ^{:type List} [^List items] items))
            lowered (invoke 'sh07-lower-fn [(input form) (invoke 'sh07-empty-state []) form])
            signature (get-in (last (get-in lowered [:state :nodes])) [:attributes :signature])]
        (is (= :accepted (:status lowered)))
        (is (= :uniform.type/list (get-in signature [:parameters 0 :type-id]) (get-in signature [:return :type-id])))
        (is (true? (invoke 'sh07-signature-valid? [signature 1])))
        (is (nil? (invoke 'sh07-atomic-type-id ['List]))))
      (doseq [value ['(fn ^{:type Map} [^Map packet] packet)
                     '(fn ^{:type uniform.core/Map} [^uniform.core/Map packet] packet)]]
        (let [form (make! value) request (input form)
              lowered (invoke 'sh07-lower-fn [request (invoke 'sh07-empty-state []) form])
              node (last (get-in lowered [:state :nodes])) signature (get-in node [:attributes :signature])
              record (first (invoke 'sh07-build-function-records [(:state lowered)]))
              indexes {:functions {[(:node-id node) nil] record}}
              param-slot (get @forms (get (:child-form-ids form) 1))
              parameter-vector (get @forms (second (:child-form-ids param-slot)))
              marker (get @forms (get (:child-form-ids parameter-vector) 0))
              type-form (get @forms (first (:child-form-ids marker)))]
          (is (= :accepted (:status lowered)) (pr-str lowered))
          (is (= :uniform.type/map (get-in signature [:parameters 0 :type-id]) (get-in signature [:return :type-id])))
          (is (= 'Map (get-in signature [:parameters 0 :type-symbol]) (get-in signature [:return :type-symbol])))
          (is (true? (invoke 'sh07-signature-valid? [signature 1])))
          (is (true? (invoke 'sh07-source-core-map-declaration-join? [request type-form form node indexes :function-type-declaration])))
          (is (nil? (invoke 'sh07-atomic-type-id ['Map])))
          (is (= :rejected (:status (invoke 'sh07-function-header
                                           [(assoc-in request [:internal-indexes :bindings :by-id (sha 5401) :kind] :var) form]))))))
      (doseq [value ['(fn [^{:type (List I64)} parts] parts)
                     '(fn [^{:type (uniform.core/List uniform.core/Bool)} parts] parts)]]
        (let [form (make! value) request (input form)
              lowered (invoke 'sh07-lower-fn [request (invoke 'sh07-empty-state []) form])
              node (last (get-in lowered [:state :nodes])) signature (get-in node [:attributes :signature])
              declaration (get-in signature [:parameters 0])
              record (first (invoke 'sh07-build-function-records [(:state lowered)]))
              indexes {:functions {[(:node-id node) nil] record}}
              parameter-vector (get @forms (get (:child-form-ids form) 1))
              marker (get @forms (get (:child-form-ids parameter-vector) 0))
              type-form (get @forms (first (:child-form-ids marker)))]
          (is (= :accepted (:status lowered)) (pr-str lowered))
          (is (= :sh07-list-parameter-declaration-v1 (:rule-version declaration)))
          (is (= {:kind :uniform.type/list :shape :homogeneous
                  :element-type (if (= 'I64 (:element-symbol declaration)) :uniform.type/i64 :uniform.type/bool)}
                 (:type-id declaration)))
          (is (= (:form-id type-form) (:type-form-id declaration)))
          (is (true? (invoke 'sh07-signature-valid? [signature 1])))
          (is (false? (invoke 'sh07-type-declaration-valid? [declaration])))
          (doseq [id (into [(:form-id type-form)] (:child-form-ids type-form))]
            (is (true? (invoke 'sh07-source-core-map-declaration-join?
                              [request (get @forms id) form node indexes :function-type-declaration]))))
          (doseq [field [:constructor-form-id :constructor-syntax-id :element-form-id :element-syntax-id :element-binding-id]]
            (let [bad (assoc declaration field (sha 8888))
                  changed (assoc-in node [:attributes :signature :parameters 0] bad)
                  changed-indexes (assoc-in indexes [:functions [(:node-id node) nil] :signature :parameters 0] bad)]
              (is (false? (invoke 'sh07-source-core-map-declaration-join?
                                 [request type-form form changed changed-indexes :function-type-declaration])))))
          (is (false? (get (last (invoke 'sh07-source-core-parameter-events [request (:form-id parameter-vector)])) 2)))
          (is (= (mapv #(vector % :function-type-declaration (:form-id form)) (:child-form-ids type-form))
                 (invoke 'sh07-source-core-intent-children [request type-form :function-type-declaration (:form-id form)])))))
      (doseq [value ['(fn ^{:type (List I64)} [] 0)
                     '(fn ^{:type (List I64)} [^{:type (List I64)} parts] parts)
                     '(fn ^{:type (uniform.core/List uniform.core/Bool)} [^List parts] parts)]]
        (let [form (make! value) request (input form)
              lowered (invoke 'sh07-lower-fn [request (invoke 'sh07-empty-state []) form])
              node (last (get-in lowered [:state :nodes])) signature (get-in node [:attributes :signature])
              declaration (:return signature)
              record (first (invoke 'sh07-build-function-records [(:state lowered)]))
              indexes {:functions {[(:node-id node) nil] record}}
              marker (get @forms (get (:child-form-ids form) 1))
              type-form (get @forms (first (:child-form-ids marker)))]
          (is (= :accepted (:status lowered)) (pr-str lowered))
          (is (= :sh07-list-return-declaration-v1 (:rule-version declaration)))
          (is (= 1 (:source-child-index declaration)))
          (is (= 2 (:body-source-child-index signature)))
          (is (true? (invoke 'sh07-return-type-declaration-valid? [declaration])))
          (is (true? (invoke 'sh07-signature-valid? [signature (count (:parameters signature))])))
          (is (= [(:constructor-reference-symbol declaration) (:element-reference-symbol declaration)]
                 (mapv #(get-in @forms [% :value]) (:child-form-ids type-form))))
          (doseq [id (into [(:form-id type-form)] (:child-form-ids type-form))]
            (is (true? (invoke 'sh07-source-core-map-declaration-join?
                              [request (get @forms id) form node indexes :function-type-declaration]))))
          (is (true? (get (second (invoke 'sh07-source-core-return-events [request form])) 2)))
          (doseq [field [:constructor-form-id :constructor-syntax-id :element-form-id :element-syntax-id :element-binding-id
                         :constructor-reference-symbol :element-reference-symbol]]
            (let [bad (assoc declaration field (if (contains? #{:constructor-reference-symbol :element-reference-symbol} field) 'Wrong (sha 8888)))
                  changed (assoc-in node [:attributes :signature :return] bad)
                  changed-indexes (assoc-in indexes [:functions [(:node-id node) nil] :signature :return] bad)]
              (is (false? (invoke 'sh07-source-core-map-declaration-join?
                                 [request type-form form changed changed-indexes :function-type-declaration])))))))
      (doseq [value ['(fn [^{:type (List)} parts] parts) '(fn [^{:type (List I64 Bool)} parts] parts)
                     '(fn [^{:type (List (List I64))} parts] parts) '(fn [^{:type (I64 Bool)} parts] parts)
                     '(fn [^{:type (List List)} parts] parts) '(fn ^{:type (Vector I64)} [] 0)
                     '(fn ^{:type (List)} [] 0) '(fn ^{:type (List I64 Bool)} [] 0)
                     '(fn ^{:type (List (List I64))} [] 0)]]
        (let [form (make! value) result (invoke 'sh07-lower-fn [(input form) (invoke 'sh07-empty-state []) form])]
          (is (= :rejected (:status result)))
          (is (= "C6-LOWERING-GAP" (:rule result)))))
      (doseq [[value reason actual supported]
              [['(fn 0) :fn-multiple-body-or-shape 2 3]
               ['(fn 0 1) :fn-parameter-vector-required nil nil]
               ['(fn [] 1 2) :fn-multiple-body-or-shape 4 3]]]
        (let [form (make! value) header (invoke 'sh07-function-header [(input form) form])]
          (is (= :rejected (:status header)))
          (is (= reason (get-in header [:facts :reason])))
          (when actual
            (is (= actual (get-in header [:facts :actual-child-count])))
            (is (= supported (get-in header [:facts :supported-child-count]))))))
      (doseq [value ['(fn [^{:type (Vector I64)} x] x)]]
        (let [form (make! value) result (invoke 'sh07-lower-fn [(input form) (invoke 'sh07-empty-state []) form])]
          (is (= :rejected (:status result)))
          (is (= "C6-LOWERING-GAP" (:rule result))))))))

(deftest sh07-b47-list-parameter-reference-projection-development-kernel
  ;; Normalized inputs exercise both retained adapters and their bijection.
  ;; These bindings are DATA, not authenticated C5 source authority.
  (let [source "<homogeneous-list-projection-kernel>" revision :normalized-list-projection
        hash bootstrap/reader-canonical-hash]
    (letfn [(input [form]
              (let [root (bootstrap/sh07-core-root-syntax-id revision 0 form)
                    syntax {:syntax/id root :sh07/root-syntax-id root :form form :span {:source source}}
                    request (bootstrap/sh06-resolution-analysis-inputs {} {:expanded-syntax-stream [syntax]} {})
                    locals (vec (for [scope (:lexical-scopes request) binding (:bindings scope)]
                                  (assoc binding :binding-id (:binding-syntax-id binding) :binding-class :lexical
                                                 :definition-syntax-id (:binding-syntax-id binding) :scope-id (:scope-id scope))))
                    local-by-name (into {} (map (juxt :name identity) locals))
                    cores (vec (distinct (for [reference (:references request)
                                               :when (or (= :type (:position reference))
                                                         (not (contains? local-by-name (:symbol reference))))]
                                           {:binding-id (hash {:kind (:position reference) :name (:name reference)})
                                            :name (:name reference) :namespace 'uniform.core :binding-class :core
                                            :kind (if (= :type (:position reference)) :type :var)})))
                    by-name (into {} (map (juxt (juxt :name :kind) identity) cores))
                    resolutions (mapv (fn [reference]
                                        (let [binding (if (= :type (:position reference))
                                                        (get by-name [(:name reference) :type])
                                                        (or (get local-by-name (:symbol reference)) (get by-name [(:name reference) :var])))]
                                          (assoc reference :binding-id (:binding-id binding)
                                                           :resolution-order (if (= :lexical (:binding-class binding)) :local-lexical-binding
                                                                               (if (:qualifier reference) :fully-qualified-namespace-binding :profile-allowed-core-binding)))))
                                      (:references request))
                    tree (bootstrap/sh07-core-build-form-tree source revision {:records {} :next (atom {})} syntax nil)]
                {:syntax syntax :tree tree :request request
                 :resolved {:module-contract {:namespace 'normalized.projection} :binding-table (into locals cores)
                            :resolution-table resolutions :alias-table []}}))
            (project [{:keys [syntax tree request resolved]}]
              (bootstrap/sh07-core-resolution-projection! source revision [syntax] [tree] [] request resolved))]
      (doseq [form ['(fn ^{:type String} [^{:type (List String)} parts ^String text] parts)
                     '(fn ^{:type String} [^{:type (uniform.core/List uniform.core/String)} parts ^String text] parts)
                     '(fn named ^{:type String} [^{:type (List String)} parts ^String text] parts)]]
        (let [data (input form) projected (project data)
              references (get-in data [:request :references]) resolutions (:resolution-table projected)
              forms (into {} (map (juxt :syntax-id identity) (:forms projected)))
              applications (filter #(= :list (:kind %)) (:forms projected))
              application (first (filter #(= 2 (count (:child-form-ids %))) applications))
              by-form (into {} (map (juxt :form-id identity) (:forms projected)))]
          (is (= (mapv (juxt :symbol :position) references) (mapv (juxt :symbol :position) resolutions)))
          (is (= [:operator :type :type :type :type :expression] (mapv :position resolutions)))
          (is (= (count references) (count (set (map :reference-syntax-id resolutions)))))
          (is (every? #(contains? forms (:reference-syntax-id %)) resolutions))
          (is (some? (:scope-id application)))
          (is (= [(:scope-id application) (:scope-id application)]
                 (mapv #(get-in by-form [% :scope-id]) (:child-form-ids application))))
          (doseq [changed [(assoc-in data [:request :references 1 :position] :operator)
                           (update-in data [:request :references] #(assoc % 1 (get % 2) 2 (get % 1)))
                           (update-in data [:resolved :resolution-table] pop)]]
            (let [failure (try (project changed) nil (catch clojure.lang.ExceptionInfo error (ex-data error)))]
              (is (= "C6-VERIFY" (:id failure)))
              (is (contains? #{:sh06-reference-projection-mismatch :sh06-resolution-projection-incomplete} (:reason failure)))))))
      (doseq [[form expected]
              [['(fn ^{:type (List String)} [parts] parts)
                '[[fn :operator] [List :type] [String :type] [parts :expression]]]
               ['(fn ^{:type (List String)} [^{:type (List String)} parts ^String text] parts)
                '[[fn :operator] [List :type] [String :type] [List :type] [String :type] [String :type] [parts :expression]]]
               ['(fn named ^{:type (uniform.core/List uniform.core/String)} [^{:type (List String)} parts] parts)
                '[[fn :operator] [uniform.core/List :type] [uniform.core/String :type] [List :type] [String :type] [parts :expression]]]
               ['(fn named ^{:type (List String)} [parts] parts)
                '[[fn :operator] [List :type] [String :type] [parts :expression]]]]]
        (let [data (input form) projected (project data) resolutions (:resolution-table projected)
              by-form (into {} (map (juxt :form-id identity) (:forms projected)))
              applications (filter #(= :list (:kind %)) (:forms projected))
              param-list? (some #(not (symbol? %)) (mapcat (fn [c] (when (seq? (:type (meta c))) [1])) form))
              application (first (filter #(= 2 (count (:child-form-ids %))) applications))
              child-ids (:child-form-ids application)
              child-syntax-ids (mapv #(get-in by-form [% :syntax-id]) child-ids)
              type-resolutions (filterv #(contains? (set child-syntax-ids) (:reference-syntax-id %)) resolutions)]
          (is (= expected (mapv (juxt :symbol :position) resolutions)))
          (is (= (mapv (juxt :symbol :position) (get-in data [:request :references]))
                 (mapv (juxt :symbol :position) resolutions)))
          (is (= 2 (count child-ids) (count type-resolutions)))
          (is (= (mapv #(get-in by-form [% :syntax-id]) child-ids) (mapv :reference-syntax-id type-resolutions)))
          (is (some? (:scope-id application)))
          (is (= [(:scope-id application) (:scope-id application)] (mapv #(get-in by-form [% :scope-id]) child-ids)))
          (doseq [changed [(assoc-in data [:request :references 1 :position] :operator)
                           (update-in data [:request :references] #(assoc % 1 (get % 2) 2 (get % 1)))
                           (update-in data [:resolved :resolution-table] pop)]]
            (let [failure (try (project changed) nil (catch clojure.lang.ExceptionInfo error (ex-data error)))]
              (is (= "C6-VERIFY" (:id failure)))
              (is (contains? #{:sh06-reference-projection-mismatch :sh06-resolution-projection-incomplete} (:reason failure)))))))
      (let [data (input '(fn ^{:type (List String)} [parts] parts)) projected (project data)
            c5-fields #{:syntax-id :symbol :position :semantic-span :source-span :resolution-order :binding-id}
            c5-rows (mapv #(select-keys % c5-fields) (get-in data [:resolved :resolution-table]))
            c6-rows (:resolution-table projected)]
        ;; C5 resolution.uform's closed row schema uses :syntax-id. The C6
        ;; projection uses :reference-syntax-id; its install checks every C5
        ;; raw/resolved ID against the occurrence before consuming that row.
        (is (every? #(= c5-fields (set (keys %))) c5-rows))
        (is (every? #(and (string? (:syntax-id %)) (not (contains? % :reference-syntax-id))) c5-rows))
        (is (= (count c5-rows) (count (set (map :syntax-id c5-rows)))
               (count c6-rows) (count (set (map :reference-syntax-id c6-rows)))))
        (is (= 1 (count (set (map :reference-syntax-id c5-rows)))))
        (is (> (count c5-rows) 1))
        (is (= (mapv (juxt :symbol :position) c5-rows) (mapv (juxt :symbol :position) c6-rows)))
        (let [duplicate (get-in data [:request :references 1 :syntax-id])
              changed (-> data (assoc-in [:request :references 2 :syntax-id] duplicate)
                               (assoc-in [:resolved :resolution-table 2 :syntax-id] duplicate))
              failure (try (project changed) nil (catch clojure.lang.ExceptionInfo error (ex-data error)))]
          (is (= "C6-VERIFY" (:id failure)))
          (is (= :sh06-reference-projection-mismatch (:reason failure)))))
      (let [data (input '(fn ^String [^List parts ^String text] parts))
            projected (project data)]
        (is (= '[[fn :operator] [String :type] [List :type] [String :type] [parts :expression]]
               (mapv (juxt :symbol :position) (:resolution-table projected))))
        (is (= (mapv (juxt :symbol :position) (get-in data [:request :references]))
               (mapv (juxt :symbol :position) (:resolution-table projected)))))
      (doseq [form ['(fn ^String [^{:type (List)} parts] parts)
                     '(fn ^String [^{:type (List String Bool)} parts] parts)
                     '(fn ^String [^{:type (List (List String))} parts] parts)
                     '(fn ^{:type (List)} [parts] parts)
                     '(fn ^{:type (List String Bool)} [parts] parts)
                     '(fn ^{:type (List (List String))} [parts] parts)]]
        (let [data (input form) projected (project data)]
          (is (= (mapv (juxt :symbol :position) (get-in data [:request :references]))
                 (mapv (juxt :symbol :position) (:resolution-table projected))))
          (is (= (let [m (meta (nth form 1))]
                   (if (= 'String (or (:type m) (:tag m))) '[[fn :operator] [String :type] [parts :expression]]
                       '[[fn :operator] [parts :expression]]))
                 (mapv (juxt :symbol :position) (:resolution-table projected)))))))))

(deftest sh07-b47-atomic-signature-source-shape-rejections
  (doseq [basename ["function-annotation-dangling" "function-annotation-duplicate" "function-annotation-composite"]]
    (let [relative (str "bootstrap/clojure/fixtures/self-hosting/sh-08/rejected/" basename)
          source-path (path (str relative ".uform"))
          result (try {:value (bootstrap/sh07-core-file-artifact source-path)}
                   (catch clojure.lang.ExceptionInfo error {:data (ex-data error)})
                   (catch Throwable error {:host-error (.getName (class error))}))
          data (:data result) diagnostic (or (:diagnostic data) data)]
      (is (nil? (:host-error result)) (pr-str result))
      (is (= "C6-LOWERING-GAP" (:rule diagnostic)))
      (is (= :core-lowering (:stage diagnostic)))
      (is (= (if (= basename "function-annotation-composite") :unsupported-atomic-type-annotation
                 :atomic-type-annotation-required) (get-in diagnostic [:facts :reason])))
      (is (= source-path (get-in diagnostic [:source-span :source])))
      (is (true? (get-in diagnostic [:facts :fail-closed])))
      (is (= (slurp source-path) (slurp (path (str relative ".qst"))))))))

(deftest sh07-b47-fixtures-are-paired-path-neutral-and-deterministic
  (let [uniform-path (fixture-path ".uform")
        qst-path (fixture-path ".qst")]
    (is (= (seq (source-bytes uniform-path))
           (seq (source-bytes qst-path))))
    (let [uniform (file-artifact ".uform")
          qst (file-artifact ".qst")
          repeated
          ((required-var 'sh07-core-file-artifact) uniform-path)]
      (is (= :accepted (:status uniform) (:status qst)))
      (is (= "SH-07-B47" (:task uniform) (:task qst)))
      (is (= :c6-uniform-core-lowering-b47
             (get-in uniform [:pass :name])
             (get-in qst [:pass :name])))
      (is (= :sh07-b15-keyword-map-lookup
             (get-in uniform
                     [:uniform-core-boundary
                      :authenticated-core-request :scope])
             (get-in qst
                     [:uniform-core-boundary
                      :authenticated-core-request :scope])))
      (is (= uniform repeated))
      (is (= (:artifact-id uniform) (:artifact-id qst)))
      (is (= (identity-input uniform) (identity-input qst)))
      (doseq [product [:function-records :call-edges
                       :recursion-components]]
        (is (= (required-product uniform product)
               (required-product qst product)))
        (is (= (required-product uniform product)
               (get (identity-input uniform) product))))
      (is (= uniform-path (get-in uniform [:provenance :source-path])))
      (is (= qst-path (get-in qst [:provenance :source-path])))
      (is (not= (get-in uniform [:provenance :source-path])
                (get-in qst [:provenance :source-path]))))))

(deftest sh07-b47-bound-diagnostics-are-versioned-and-path-neutral
  (let [uniform (file-artifact ".uform")
        qst (file-artifact ".qst")
        build
        (fn [artifact]
          (execute-core
           'sh07-diagnostic
           [(request artifact) "C6-VERIFY" nil
            {:reason :function-record-bound}]))
        uniform-diagnostic (build uniform)
        qst-diagnostic (build qst)]
    (is (= :uniform/sh07-b47-c6-diagnostic-v16
           (get-in uniform-diagnostic [:request :preimage :domain])
           (get-in qst-diagnostic [:request :preimage :domain])))
    (is (= :sh07-b47-function-call-recursion-products
           (get-in uniform-diagnostic [:diagnostic :lowering-rule])
           (get-in qst-diagnostic [:diagnostic :lowering-rule])))
    (is (= (get-in uniform-diagnostic [:request :preimage])
           (get-in qst-diagnostic [:request :preimage])))
    (is (= (bootstrap/reader-canonical-hash
            (get-in uniform-diagnostic [:request :preimage]))
           (bootstrap/reader-canonical-hash
            (get-in qst-diagnostic [:request :preimage]))))
    (is (= (fixture-path ".uform")
           (get-in uniform-diagnostic
                   [:diagnostic :source-span :source])))
    (is (= (fixture-path ".qst")
           (get-in qst-diagnostic
                   [:diagnostic :source-span :source])))))

(deftest sh07-b47-function-and-call-products-are-exact-and-linked
  (let [artifact (file-artifact ".uform")
        core-artifact (core artifact)
        functions (required-product artifact :function-records)
        call-edges (required-product artifact :call-edges)
        nodes (exactly-once-index (:nodes core-artifact) :node-id)
        bindings (exactly-once-index (:binding-table (request artifact))
                                     :binding-id)
        calls (exactly-once-index (:calls core-artifact) :core-node-id)
        by-name (function-by-name artifact)]
    (is (= expected-function-names (set (keys by-name))))
    (is (= (vec (range (count functions))) (mapv :ordinal functions)))
    (is (= (vec (range (count call-edges))) (mapv :ordinal call-edges)))
    (doseq [function functions]
      (is (= function-record-keys (set (keys function))))
      (is (= :named-top-level (:definition-kind function)))
      (is (contains? expected-function-names (:definition-name function)))
      (is (= (:fixed-arity function)
             (count (:parameter-binding-ids function))))
      (is (every? bindings (:parameter-binding-ids function)))
      (is (= :fn
             (get-in nodes [(:function-core-node-id function)
                            :core-form])))
      (is (contains? nodes (:body-core-node-id function)))
      (is (= (:function-form-id function)
             (get-in nodes [(:function-core-node-id function)
                            :source :form-id])))
      (is (= (:function-syntax-id function)
             (get-in nodes [(:function-core-node-id function)
                            :source :syntax-id])))
      (is (contains? bindings (:definition-binding-id function))))
    (doseq [edge call-edges]
      (let [call (get calls (:call-core-node-id edge))]
        (is (= call-edge-keys (set (keys edge))))
        (is (= :operator-then-arguments (:evaluation-order edge)))
        (is (= (:argument-node-ids call)
               (:argument-core-node-ids edge)))
        (is (= (:ordered-evaluation-node-ids call)
               (:ordered-evaluation-node-ids edge)))
        (is (= (:callee-binding-id edge)
               (:operator-binding-id call)))
        (is (contains? bindings (:callee-binding-id edge)))
        (is (contains? nodes (:call-core-node-id edge)))
        (is (contains? #{:local-function :nonlocal-or-nonfunction}
                       (:classification edge)))
        (when (= :local-function (:classification edge))
          (is (contains? nodes (:callee-function-core-node-id edge))))))))

(deftest sh07-b47-call-graph-binds-recursion-shadowing-and-order
  (let [artifact (file-artifact ".uform")
        by-name (function-by-name artifact)
        edges (call-edge-name-view artifact)
        edge-by-caller (group-by :caller edges)
        components (component-name-view artifact)
        component-by-kind (group-by :kind components)
        mutual-left (get by-name 'mutual-left)
        mutual-right (get by-name 'mutual-right)
        shadow-edge (first (get edge-by-caller 'lexical-shadow-call))
        raw-shadow-edge
        (nth (required-product artifact :call-edges)
             (:ordinal shadow-edge))
        bindings (exactly-once-index (:binding-table (request artifact))
                                     :binding-id)
        ordered-edge (first (get edge-by-caller 'acyclic-caller))
        raw-ordered-edge
        (nth (required-product artifact :call-edges)
             (:ordinal ordered-edge))
        recur-function (get by-name 'self-recursive-recur)
        recur-target
        (first
         (filter #(= (:function-core-node-id recur-function)
                     (:owner-core-node-id %))
                 (:recur-targets (core artifact))))]
    (testing "acyclic and forward local calls preserve callee identity"
      (is (= ['ordered-target]
             (mapv :callee (get edge-by-caller 'acyclic-caller))))
      (is (= ['mutual-right]
             (mapv :callee (get edge-by-caller 'mutual-left))))
      (is (= ['mutual-left]
             (mapv :callee (get edge-by-caller 'mutual-right))))
      (is (< (:ordinal mutual-left) (:ordinal mutual-right))
          "mutual-left calls a function defined later in source order"))
    (testing "ordinary self-call and recur remain distinct products"
      (is (= ['self-recursive-call]
             (mapv :callee (get edge-by-caller 'self-recursive-call))))
      (is (nil? (get edge-by-caller 'self-recursive-recur)))
      (is (= :function (:target-kind recur-target)))
      (is (= 1 (:arity recur-target)))
      (is (= 1
             (count
              (filter #(= (:target-id recur-target) (:target-id %))
                      (:recur-transfers (core artifact)))))))
    (testing "recursion components contain only cyclic local call edges"
      (is (= 1 (count (get component-by-kind :self-recursive))))
      (is (= ['self-recursive-call]
             (:functions
              (first (get component-by-kind :self-recursive)))))
      (is (= 1 (count (get component-by-kind :mutually-recursive))))
      (is (= #{'mutual-left 'mutual-right}
             (set
              (:functions
               (first (get component-by-kind :mutually-recursive))))))
      (is (not-any? #{'self-recursive-recur 'acyclic-caller}
                    (mapcat :functions components))))
    (testing "lexical operator shadowing cannot become a local function edge"
      (is (= :nonlocal-or-nonfunction (:classification shadow-edge)))
      (is (nil? (:callee-function-syntax-id raw-shadow-edge)))
      (is (nil? (:callee-function-core-node-id raw-shadow-edge)))
      (is (= :lexical
             (get-in bindings
                     [(:callee-binding-id raw-shadow-edge)
                      :binding-class]))))
    (testing "argument and evaluation order are exact"
      (is (= 3 (count (:argument-core-node-ids raw-ordered-edge))))
      (is (= 4 (count (:ordered-evaluation-node-ids raw-ordered-edge))))
      (is (= (:argument-core-node-ids raw-ordered-edge)
             (subvec (:ordered-evaluation-node-ids raw-ordered-edge) 1))))))

(deftest sh07-b47-products-replay-and-alterations-fail-closed
  (let [artifact (file-artifact ".uform")
        functions (required-product artifact :function-records)
        call-edges (required-product artifact :call-edges)
        components (required-product artifact :recursion-components)
        mutual-index
        (first
         (keep-indexed
          (fn [index component]
            (when (= :mutually-recursive (:kind component)) index))
          components))
        alterations
        {"function arity"
         (update-product
          artifact :function-records
          #(update-in % [0 :fixed-arity] inc))

         "call callee"
         (update-product
          artifact :call-edges
          #(assoc-in % [0 :callee-binding-id] zero-id))

         "recursion member order"
         (update-product
          artifact :recursion-components
          #(update-in % [mutual-index :function-syntax-ids]
                      (comp vec reverse)))}]
    (is (seq functions))
    (is (seq call-edges))
    (is (some? mutual-index))
    (doseq [[label altered] alterations]
      (testing label
        (is (not= artifact altered))
        (let [failed (failed-verification-checks altered artifact)]
          (is (seq failed)
              "Every B47 product alteration must fail replay.")
          (is (contains? failed :canonical-core-replays?)))))))

(deftest sh07-b47-owning-verifiers-reject-internally-valid-substitutions
  (let [artifact (file-artifact ".uform")
        boundary (:uniform-core-boundary artifact)
        request (:authenticated-core-request boundary)
        raw (:raw-template-result boundary)
        template (:core-template raw)
        resolved (:canonical-core-artifact boundary)
        digests (:resolved-digests boundary)
        raw-functions (:function-records template)
        raw-edges (:call-edges template)
        raw-components (:recursion-components template)
        resolved-functions (:function-records resolved)
        resolved-edges (:call-edges resolved)
        resolved-components (:recursion-components resolved)
        replacement-raw-node
        (first
         (remove
          #{(get-in raw-functions [0 :body-core-node-id])}
          (mapv :node-id (:nodes template))))
        replacement-resolved-node
        (first
         (remove
          #{(get-in resolved-functions [0 :body-core-node-id])}
          (mapv :node-id (:nodes resolved))))
        mutual-index
        (first
         (keep-indexed
          (fn [index component]
            (when (= :mutually-recursive (:kind component)) index))
          raw-components))
        outside-edge-ordinal
        (first
         (remove
          (set
           (get-in raw-components
                   [mutual-index :internal-call-edge-ordinals]))
          (mapv :ordinal raw-edges)))
        raw-alterations
        [(assoc-in template
                   [:function-records 0 :body-core-node-id]
                   replacement-raw-node)
         (assoc-in template
                   [:call-edges 0 :call-core-node-id]
                   (get-in raw-edges [1 :call-core-node-id]))
         (assoc-in template
                   [:recursion-components mutual-index
                    :internal-call-edge-ordinals 0]
                   outside-edge-ordinal)
         (assoc-in template
                   [:identity-preimage :function-records 0
                    :body-core-node-id]
                   replacement-raw-node)
         (coordinated-call-and-edge-substitution template)
         (duplicate-call-and-edge-substitution template)]
        altered-resolved
        [(assoc-in resolved
                   [:function-records 0 :body-core-node-id]
                   replacement-resolved-node)
         (assoc-in resolved
                   [:call-edges 0 :call-core-node-id]
                   (get-in resolved-edges [1 :call-core-node-id]))
         (assoc-in resolved
                   [:recursion-components mutual-index
                   :internal-call-edge-ordinals 0]
                   outside-edge-ordinal)
         (coordinated-call-and-edge-substitution resolved)
         (duplicate-call-and-edge-substitution resolved)]]
    (is (some? replacement-raw-node))
    (is (some? replacement-resolved-node))
    (is (integer? mutual-index))
    (is (integer? outside-edge-ordinal))
    (is (true?
         (execute-core
          'sh07-function-products-coherent?
          [(:nodes resolved) (:definitions resolved)
           (:binding-table request) (:calls resolved)
           resolved-functions resolved-edges resolved-components])))
    (doseq [candidate altered-resolved]
      (is (false?
           (execute-core
            'sh07-function-products-coherent?
            [(:nodes candidate) (:definitions candidate)
             (:binding-table request)
             (:calls candidate) (:function-records candidate)
             (:call-edges candidate) (:recursion-components candidate)]))))
    (doseq [candidate raw-alterations]
      (is (= {:status :rejected
              :reason :function-product-coherence}
             (execute-core
              'sh07-resolve-core-template [candidate digests]))))
    (doseq [candidate raw-alterations]
      (is (= :rejected
             (:status
              (execute-core
               'sh07-verify-core-template
               [request candidate (:digest-requests raw)])))))
    (doseq [candidate altered-resolved]
      (is (= :rejected
             (:status
              (execute-core
               'sh07-verify-core-resolved
               [request candidate (:digest-requests raw) digests])))))))
