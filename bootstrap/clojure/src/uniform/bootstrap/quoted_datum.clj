(ns uniform.bootstrap.quoted-datum
  "Inert seed conversion. Preserve the distinction between list and vector
  keys without changing the equality used for evaluated collection literals."
  (:require [uniform.diagnostics :refer [fail!]]
            [uniform.macro-expansion.collection :as syntax]
            [uniform.pass-cache.canonical-encode :as codec]
            [uniform.reader :as reader]))

(defn- invalid! [reason]
  (fail! "C16-STALE" "Missing or malformed quoted datum"
         {:stage :stage0-quoted-datum :reason reason}))

(defn- complete-key [x]
  (cond
    (map? x) [:map (into {} (map (fn [[k v]] [(complete-key k) (complete-key v)])) x)]
    (set? x) [:set (into #{} (map complete-key) x)]
    (vector? x) [:vector (mapv complete-key x)]
    (seq? x) [:list (mapv complete-key x)]
    :else (syntax/quoted-datum-key x)))

(defn- key-encoding [x]
  ;; These are comparison keys for complete inert values. They never supply
  ;; the order in which a source or expansion visits its operands.
  (binding [*print-length* nil *print-level* nil *print-dup* false
            *print-meta* false *print-readably* true *print-namespace-maps* false]
    (codec/canonical-bytes (complete-key x))))

(defn- compare-keys [x y]
  (java.util.Arrays/compareUnsigned ^bytes (key-encoding x) ^bytes (key-encoding y)))

(defn carrier-kind
  "The readable printer may snapshot these two concrete carriers with the
  exact seed comparator. It must never run a caller-supplied comparator."
  [value]
  (let [kind (cond (identical? clojure.lang.PersistentTreeMap (class value)) :map
                   (identical? clojure.lang.PersistentTreeSet (class value)) :set)]
    (when (and kind (identical? compare-keys (.comparator ^clojure.lang.Sorted value)))
      kind)))

(defn empty-snapshot [value fallback]
  (case (carrier-kind value)
    :map (sorted-map-by compare-keys)
    :set (sorted-set-by compare-keys)
    fallback))

(defn- repeated! [kind prior edge]
  (fail! "C16-STALE" "Repeated datum in an inert collection"
         {:stage :stage0-quoted-datum
          :reason (if (= kind :map) :repeated-key :repeated-member)
          :source-span (:span edge)
          :first-span (:span prior) :repeated-span (:span edge)
          :first-occurrence-id (:occurrence-id prior)
          :repeated-occurrence-id (:occurrence-id edge)
          :first-origins (:origins prior) :repeated-origins (:origins edge)
          :related [{:source-span (:span prior) :message "First occurrence"}]}))

(defn- materialize [kind edges resolve-child]
  (case kind
    :form (apply list (mapv resolve-child edges))
    :vector (mapv resolve-child edges)
    (:set :map)
    ;; Finish each child key (or member), then check it before touching
    ;; its value or any later child. A recursive mapv here can report a
    ;; later nested conflict instead of this pair's earlier duplicate.
    (let [pairs? (= kind :map)]
      (loop [remaining (seq edges)
             seen (sorted-map-by compare-keys)
             result (if pairs? (sorted-map-by compare-keys) (sorted-set-by compare-keys))]
        (if (nil? remaining)
          result
          (let [edge (first remaining)
                k (resolve-child edge)]
            (when-let [prior (get seen k)] (repeated! kind prior edge))
            (when (and pairs? (nil? (next remaining))) (invalid! :unpaired-key))
            (recur (if pairs? (nnext remaining) (next remaining))
                   (assoc seen k edge)
                   (if pairs?
                     (assoc result k (resolve-child (second remaining)))
                     (conj result k)))))))
    (invalid! :unknown-node)))

(defn convert [form]
  (if (coll? form)
    (let [kind (cond (seq? form) :form (vector? form) :vector
                     (set? form) :set (map? form) :map)
          edges (reader/ordered-occurrences form)]
      (when-not (and kind edges) (invalid! :missing-occurrences))
      (materialize kind edges (comp convert :value)))
    form))

(defn lower [form]
  (let [datum (second form)]
    (if (coll? datum)
      (let [id (:child-form-id (second (reader/ordered-occurrences form)))]
        (when-not id (invalid! :missing-node))
        ;; A host EDN set cannot round-trip equal-sequential list/vector
        ;; members. Refer to the original ordered forest instead.
        {:op :quoted-datum :datum-node-id id})
      {:op :quote :value datum})))

(defn constants
  "Materialize inert aggregate constants once at verified-plan entry.
  Validate their root against the actual quote form in the ordered forest."
  [{:keys [nodes containers]}]
  (let [by-id (into {} (map (juxt :id identity)) nodes)
        table (into {} (map (juxt :node-id identity)) containers)]
    (letfn [(value [id]
              (let [{:keys [kind literal-value children]} (by-id id)
                    c (table id)]
                (if (= kind :atom)
                  literal-value
                  (let [edges (case kind
                                :form children
                                :vector (:items c)
                                :set (:members c)
                                :map (mapcat (juxt :key :value) (:entries c))
                                (invalid! :unknown-node))]
                    (materialize kind
                                 (map #(assoc % :origins (:origins (by-id (:node-id %)))) edges)
                                 (comp value :node-id))))))]
      (into {}
            (for [{:keys [kind children]} nodes
                  :when (and (= kind :form)
                             (= 2 (count children))
                             (= 'quote (:literal-value (by-id (:node-id (first children))))))
                  :let [id (:node-id (second children))]
                  :when (not= :atom (:kind (by-id id)))]
              [id (value id)])))))
