(ns uniform.bootstrap.occurrence-record
  "Logical syntax evidence for the ordered seed. All identities are scoped
  to one immutable unit. Never recover a schedule from a completed value."
  (:require [uniform.diagnostics :refer [fail!]]
            [uniform.digest :as digest]))

(def equality
  {:runtime-baseline "E0.U.stage0@735e10aafc837e9f708cca4ef65ac34ec92badbe"
   :observed-congruence "E0.obs.0.1"
   :quoted-datum "D09.quoted-datum-equality"})

(defn- invalid! [reason site]
  (fail! "C16-STALE" "Detached ordered syntax or expansion evidence"
         {:stage :stage0-ordered-syntax :reason reason :site site
          :remediation "Re-expand the authorized source unit."}))

(defn- index! [key rows]
  (when-not (vector? rows) (invalid! :expected-vector key))
  (reduce (fn [m row]
            (let [id (get row key)]
              (when (or (nil? id) (contains? m id))
                (invalid! :invalid-or-repeated-id key))
              (assoc m id row)))
          {} rows))

(defn- edges [{:keys [kind children entries members items]}]
  (case kind
    :atom []
    :form children
    :map (into [] (mapcat (juxt :key :value)) entries)
    :vector items
    :set members
    (invalid! :unknown-kind kind)))

(defn- edge-role [kind i]
  (case kind
    :form (if (zero? i) :operator :operand)
    :map (if (even? i) :key :value)
    :set :member
    :vector :item))

(defn- extent [node] (:span (peek (:origins node))))

(defn- span? [{:keys [module-uri start-byte end-byte-exclusive] :as span}]
  (and (map? span) (= #{:module-uri :start-byte :end-byte-exclusive} (set (keys span)))
       (string? module-uri)
       (re-matches #"(module|expanded|intrinsic):[^/\\:\s]+" module-uri)
       (integer? start-byte) (integer? end-byte-exclusive)
       (<= 0 start-byte) (< start-byte end-byte-exclusive)))

(defn- verify-path! [uri calls {:keys [id expansion-path origins]}]
  (when-not (and (vector? expansion-path) (vector? origins) (seq origins)
                 (= (count origins) (inc (* 2 (count expansion-path))))
                 (= uri (get-in (peek origins) [:span :module-uri]))
                 (= (peek expansion-path) (:parent-expansion-id (peek origins)))
                 (every? #(and (map? %) (= #{:kind :span :parent-expansion-id}
                                             (set (keys %)))) origins)
                 (= (count expansion-path) (count (set expansion-path)))
                 (every? #(span? (:span %)) origins)
                 (= :source (:kind (peek origins))))
    (invalid! :origin id))
  (doseq [[i x] (map-indexed vector expansion-path)]
    (let [call (get calls x)
          site (get origins (* 2 i))
          definition (get origins (inc (* 2 i)))]
      (when-not (and call
                     (= (get expansion-path (dec i)) (:parent-expansion-id call))
                     (= [:macro-call :macro-definition] (mapv :kind [site definition]))
                     (= (:call-site-span call) (:span site))
                     (= (:definition-site-span call) (:span definition))
                     (= x (:parent-expansion-id site) (:parent-expansion-id definition)))
        (invalid! :invalid-ancestry id))))
  (when-not (every? #(= :source (:kind %)) (drop (* 2 (count expansion-path)) origins))
    (invalid! :origin-order id)))

(defn- forest-order! [roots nodes containers]
  (loop [pending (seq roots) seen #{} order []]
    (if (seq pending)
      (let [id (first pending) node (get nodes id)]
        (when (or (nil? node) (contains? seen id))
          (invalid! :dangling-shared-or-cyclic id))
        (recur (concat (map :node-id (edges (get containers id node))) (next pending))
               (conj seen id) (conj order id)))
      (if (= seen (set (keys nodes)))
        order
        (invalid! :detached-node nil)))))

(declare span-pair hex)

(defn- check-container! [nodes {:keys [node-id kind entries span] :as c}]
  (let [field ({:map :entries :set :members :vector :items} kind)]
    (when-not (and field (= #{:node-id :kind :span field} (set (keys c)))
                   (vector? (get c field))
                   (= kind (:kind (get nodes node-id)))
                   (= span (extent (get nodes node-id))))
      (invalid! :container-shape node-id)))
  (doseq [[i e] (map-indexed vector entries)]
    (when-not (and (= i (:ordinal e)) (= [node-id :entry i] (:entry-id e))
                   (= (span-pair (:key e) (:value e) span) (:span e))
                   (= #{:entry-id :ordinal :span :key :value} (set (keys e))))
      (invalid! :map-entry node-id))))

(defn- atom-type [x]
  (cond (nil? x) :nil (boolean? x) :boolean (keyword? x) :keyword
        (symbol? x) :symbol (string? x) :string (char? x) :character
        (integer? x) :integer (number? x) :number :else :tagged-literal))

(defn- node-shape? [{:keys [kind literal-type literal-value] :as node}]
  (let [common #{:id :kind :origins :expansion-path}]
    (case kind
      :atom (and (= (conj common :literal-type :literal-value) (set (keys node)))
                 (= literal-type (atom-type literal-value)) (not (coll? literal-value)))
      :form (= (conj common :children) (set (keys node)))
      (:map :set :vector) (= common (set (keys node)))
      false)))

(defn- call-shape? [unit {:keys [macro-name definition-node-id definition-unit-sha256
                                 call-site-span definition-site-span output-node-ids] :as call}]
  (and (= #{:id :parent-expansion-id :macro-name :definition-unit-sha256
            :definition-node-id :call-site-span :definition-site-span :output-node-ids}
          (set (keys call)))
       (vector? output-node-ids)
       (string? macro-name) (re-matches #"[^/\s]+/[^/\s]+" macro-name)
       (span? call-site-span) (= (:module-uri unit) (:module-uri call-site-span))
       (span? definition-site-span)
       (= [definition-unit-sha256 (symbol macro-name) (:start-byte definition-site-span)]
          definition-node-id)
       (if (= (:module-uri unit) (:module-uri definition-site-span))
         (= (:source-sha256 unit) definition-unit-sha256)
         (let [s (str macro-name " stage0-builtin")]
           (and (contains? #{"uniform.core/defn" "uniform.core/when" "uniform.core/->"} macro-name)
                (= definition-unit-sha256 (digest/sha256-hex s))
                (= definition-site-span {:module-uri (str "intrinsic:" definition-unit-sha256)
                                          :start-byte 0 :end-byte-exclusive (count s)}))))))

(defn validate!
  "Check the chosen forest independently of instruction reachability.
  The roots include unselected branches and the contents of inert quotes."
  [record]
  (let [{:keys [expanded-root-node-ids unit expansions]} record
        nodes (index! :id (:nodes record))
        containers (index! :node-id (:containers record))
        calls (index! :id expansions)]
    (when-not (and (= #{:format :version :contract :unit :expanded-root-node-ids :expansions
                        :equality :nodes :containers} (set (keys record)))
                   (= #{:module-uri :edition :source-sha256 :expanded-sha256 :macro-environment-sha256}
                      (set (keys unit)))
                   (= "uniform.collection-occurrences" (:format record))
                   (= "0.1" (:version record)) (= "WP-S00" (:contract record))
                   (= equality (:equality record))
                   (= "uniform.foundation.0" (:edition unit))
                   (every? #(let [s (get unit %)]
                              (and (string? s) (re-matches #"[a-f0-9]{64}" s)))
                           [:source-sha256 :expanded-sha256 :macro-environment-sha256])
                   (vector? expanded-root-node-ids)
                   (= (set (keys containers))
                      (into #{} (keep (fn [[id node]]
                                        (when (#{:map :set :vector} (:kind node)) id)))
                            nodes)))
      (invalid! :record-shape nil))
    (doseq [c (vals containers)] (check-container! nodes c))
    (doseq [[id {:keys [kind] :as node}] nodes]
      (when-not (node-shape? node) (invalid! :node-shape id))
      (verify-path! (:module-uri unit) calls node)
      (let [children (edges (get containers id node))]
        (when-not (vector? children) (invalid! :child-vector id))
        (doseq [[i e] (map-indexed vector children)]
          (when-not (and (= #{:occurrence-id :ordinal :role :node-id :span} (set (keys e)))
                         (= i (:ordinal e)) (= [id i] (:occurrence-id e))
                         (= (edge-role kind i) (:role e))
                         (= (:span e) (extent (get nodes (:node-id e)))))
            (invalid! :detached-edge [id i])))))
    (let [order (forest-order! expanded-root-node-ids nodes containers)
          outputs (group-by #(peek (:expansion-path (get nodes %))) order)]
      (doseq [[id call] calls]
        (when-not (and (call-shape? unit call)
                       (= (get outputs id []) (:output-node-ids call)))
          (invalid! :macro-output id))
        (loop [x id seen #{}]
          (when x
            (when (or (seen x) (not (contains? calls x))) (invalid! :expansion-cycle x))
            (recur (:parent-expansion-id (get calls x)) (conj seen x))))))
    record))

(defn- hex [s]
  (if (and (string? s) (.startsWith ^String s "sha256:")) (subs s 7) s))

(defn verify-binding!
  "Check the producer request against the same logical source, dependency
  revision and ordered expansion used by the record."
  [{:keys [unit nodes containers expanded-root-node-ids] :as record} request content-id]
  (when-not (and (= (str "module:" (get-in request [:module :module])) (:module-uri unit))
                 (= (str "sha256:" (:source-sha256 unit)) (get-in request [:source :sha256]))
                 (= (:macro-environment-sha256 unit) (:macro-environment-id request))
                 (= (:expanded-sha256 unit)
                    (hex (content-id :uniform/expanded-forest-v1
                                     [expanded-root-node-ids nodes containers]))))
    (invalid! :unit-binding nil))
  record)

(defn- logical-span [uri {:keys [byte-start byte-end]}]
  (let [span {:module-uri uri :start-byte byte-start :end-byte-exclusive byte-end}]
    (when-not (span? span) (invalid! :unknown-byte-span span))
    span))

(defn- origin [kind span parent]
  {:kind kind :span span :parent-expansion-id parent})

(defn- span-pair [k v outer]
  (let [a (:span k) b (:span v)]
    (if (and (= (:module-uri a) (:module-uri b))
             (<= (:end-byte-exclusive a) (:start-byte b)))
      (assoc a :end-byte-exclusive (:end-byte-exclusive b))
      outer)))

(defn- call-record [uri sha {:keys [expansion-id parent-expansion-id macro
                                    macro-version definition-span call-span
                                    output-node-ids]}]
  ;; Intrinsics have no Uniform source body. Point to the exact entry in the
  ;; versioned seed registry, never a fabricated location in the caller.
  (let [intrinsic? (and (= "stage0-builtin" macro-version)
                        (contains? '#{uniform.core/defn uniform.core/when uniform.core/->}
                                   macro)
                        (nil? definition-span))
        entry (str macro " " macro-version)
        def-sha (if intrinsic? (digest/sha256-hex entry) sha)
        definition-site (if intrinsic?
                          {:module-uri (str "intrinsic:" def-sha)
                           :start-byte 0 :end-byte-exclusive (count entry)}
                          (logical-span uri definition-span))]
    {:id expansion-id :parent-expansion-id parent-expansion-id
     :macro-name (str macro) :definition-unit-sha256 def-sha
     :definition-node-id [def-sha macro (:start-byte definition-site)]
     :call-site-span (logical-span uri call-span)
     :definition-site-span definition-site :output-node-ids output-node-ids}))

(defn- node-origins [uri calls {:keys [expansion-path span]}]
  (let [pairs (mapcat (fn [id]
                        (let [call (get calls id)]
                          [(origin :macro-call (:call-site-span call) id)
                           (origin :macro-definition (:definition-site-span call) id)]))
                      expansion-path)]
    (conj (vec pairs) (origin :source (logical-span uri span) (peek expansion-path)))))

(defn- logical-edge [uri parent kind i e]
  (let [r (edge-role kind i)]
    (when-not (and (= i (:ordinal e)) (= [parent i] (:occurrence-id e))
                   (= (:role e) (get {:key :map-key :value :map-value
                                       :member :set-item :item :vector-item} r r))
                   (= (:child-node-id e) (:child-form-id e)))
      (invalid! :source-edge [parent i]))
    {:occurrence-id [parent i] :ordinal i :role r
     :node-id (:child-node-id e) :span (logical-span uri (:span e))}))

(defn- expression [uri calls {:keys [id kind expansion-path direct-expansion-id
                                     children literal-value] :as n}]
  (when-not (and (vector? children) (= direct-expansion-id (peek expansion-path)))
    (invalid! :generated-id id))
  (let [node-kind (case kind :list :form (:map :set :vector) kind :atom)
        node {:id id :kind node-kind :origins (node-origins uri calls n)
              :expansion-path expansion-path}
        es (mapv #(logical-edge uri id node-kind %1 %2) (range) children)
        span (extent node)
        container {:node-id id :kind node-kind :span span}]
    (case node-kind
      :form [(assoc node :children es)]
      :atom [(assoc node :literal-type (if (integer? literal-value) :integer kind)
                          :literal-value literal-value)]
      :vector [node (assoc container :items es)]
      :set [node (assoc container :members es)]
      :map
      (do
        (when (odd? (count es)) (invalid! :unpaired-children id))
        [node (assoc container :entries
                     (mapv (fn [i [k v]]
                             {:entry-id [id :entry i] :ordinal i
                              :span (span-pair k v span) :key k :value v})
                           (range) (partition 2 es)))]))))

(defn from-stream
  "Project seed expansion output onto logical nodes, edges and containers.
  The expansion hash names a typed ordered forest, not a printed host value."
  [stream content-id]
  (when-not (and (= :uniform.collection-occurrences/v0.1 (:schema stream))
                 (= :uniform.macro-expansion/v0.1 (:expansion-algorithm stream)))
    (invalid! :unsupported-expansion nil))
  (let [uri (str "module:" (:module stream))
        sha (hex (:source-sha256 stream))
        calls (mapv #(call-record uri sha %) (:expansions stream))
        call-index (index! :id calls)
        products (mapv #(expression uri call-index %) (:nodes stream))
        nodes (mapv first products)
        containers (into [] (keep second) products)]
    (validate!
     {:format "uniform.collection-occurrences" :version "0.1" :contract "WP-S00"
      :equality equality
      :unit {:edition "uniform.foundation.0" :module-uri uri :source-sha256 sha
             :macro-environment-sha256 (hex (:macro-environment-sha256 stream))
             :expanded-sha256 (hex (content-id :uniform/expanded-forest-v1
                                               [(:roots stream) nodes containers]))}
      :expanded-root-node-ids (:roots stream) :expansions calls
      :nodes nodes :containers containers})))
