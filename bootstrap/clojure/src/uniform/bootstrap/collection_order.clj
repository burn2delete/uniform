(ns uniform.bootstrap.collection-order
  "L2/C6 ordered construction for the hosted seed. Only a completed value may
  be enumerated as a host map or set. The execution schedule is always a vector."
  (:require [clojure.walk :as walk]
            [uniform.bootstrap.occurrence-record :as records]
            [uniform.bootstrap.ordered-plan :as program]
            [uniform.bootstrap.quoted-datum :as quoted]
            [uniform.diagnostics :refer [fail!]]
            [uniform.digest :as digest]
            [uniform.macro-expansion.collection :as syntax]
            [uniform.pass-cache.canonical-encode :as codec]
            [uniform.reader :as reader]
            [uniform.reader.grammar :as grammar]))

(def builtins program/builtins)

(def contract
  {:format "uniform.collection-occurrences" :version "0.1"
   :rules "WP-S00" :static-equality "E0.obs.0.1"
   :reader :uniform/ordered-seed-reader-v1
   :reader-options {:read-eval false :literal-mode :stage0-preserve-host-numerics}
   :expansion :uniform.macro-expansion/v0.1
   :normalization :uniform/ordered-seed-headers-v1
   :execution :uniform/ordered-stage0-fold-v1
   :quoted-equality "D09.quoted-datum-equality"
   :producer :uniform/stage0-ordered-collections-v1})

(defn- invalid! [reason context]
  (fail! "C16-STALE" "Missing or inconsistent collection occurrence evidence"
         {:stage :stage0-ordered-collections :reason reason
          :source-span (:span context) :occurrence-id (:occurrence-id context)
          :remediation "Rebuild from the original source and macro dependencies."}))

(defn- role [op i]
  (case op
    :map-literal (if (even? i) :map-key :map-value)
    :set-literal :set-item
    :vector-literal :vector-item))

(defn- validate-edges! [op edges]
  (when-not (and (vector? edges)
                 (or (not= op :map-literal) (even? (count edges))))
    (invalid! :missing-or-unpaired-edges {}))
  (doseq [i (range (count edges))
          :let [edge (nth edges i)]]
    (when-not (and (= i (:ordinal edge))
                   (= (role op i) (:role edge))
                   (if (= op :map-literal)
                     (= (quot i 2) (:pair-ordinal edge))
                     (not (contains? edge :pair-ordinal)))
                   (some? (:occurrence-id edge))
                   (some? (:child-form-id edge))
                   (some? (:span edge)))
      (invalid! :invalid-edge edge)))
  (doseq [key [:occurrence-id :child-form-id]]
    (when-not (= (count edges) (count (into #{} (map key) edges)))
      (invalid! :duplicate-edge {})))
  edges)

(defn literal-op [form]
  (cond (map? form) :map-literal
        (set? form) :set-literal
        (vector? form) :vector-literal))

(defn- source-edges! [form]
  (let [edges (validate-edges! (literal-op form) (reader/ordered-occurrences form))]
    (doseq [edge edges]
      (when-not (contains? edge :value)
        (invalid! :missing-operand edge)))
    edges))

(defn- container-id [form edges]
  (or (:uniform.macro-expansion/node-id (meta form))
      (first (:occurrence-id (first edges)))
      (:uniform.reader/form-id (meta form))
      (invalid! :missing-container {})))

(def ^:dynamic *observe* nil)
(def ^:dynamic ^:private *frame* nil)

(defn with-invocation [f]
  (if (and *observe* (nil? *frame*))
    (binding [*frame* {:event (volatile! -1) :path [] :next-call (volatile! -1)}]
      (f))
    (f)))

(defn with-call [f]
  (cond
    (nil? *observe*) (f)
    (nil? *frame*) (with-invocation f)
    :else
    (binding [*frame* (-> *frame*
                          (update :path conj (vswap! (:next-call *frame*) inc))
                          (assoc :next-call (volatile! -1)))]
      (f))))

(defn- emit! [event id ordinal field value]
  (when *observe*
    (*observe* (cond-> {:event event :static-occurrence-id id :ordinal ordinal
                        :invocation-path (:path *frame*)
                        :event-ordinal (vswap! (:event *frame*) inc)}
                 field (assoc field value)))))

(defn- operand [evaluate edge child]
  (if-not *observe*
    (evaluate child)
    (let [[start normal] (case (:role edge)
                           :map-key [:key-start :key-normal]
                           :map-value [:value-start :value-normal]
                           :set-item [:member-start :member-normal]
                           :vector-item [:item-start :item-normal])
          id (:occurrence-id edge)
          i (:ordinal edge)]
      (emit! start id i nil nil)
      (let [v (try (evaluate child)
                   (catch Throwable e
                     ;; Trace transfers only when instrumented. A failing
                     ;; observer must never replace the operand's transfer.
                     (try (emit! :transfer id i :cause (ex-data e))
                          (finally (throw e)))))]
        (emit! normal id i :result v)
        v))))

(defn- fold [op container edges children evaluate]
  ;; No lazy or chunked map over expressions. assoc/conj are reached only
  ;; after the operand(s) complete, and keep the first equal representative.
  (let [pairs? (= op :map-literal)
        n (count edges)]
    (emit! :collection-enter container nil :entry-count (if pairs? (quot n 2) n))
    (loop [i 0 result (case op :map-literal {} :set-literal #{} :vector-literal [])]
      (if (= i n)
        (do (emit! :collection-normal container nil :result result)
            result)
        (let [x (operand evaluate (nth edges i) (nth children i))]
          (if pairs?
            (let [j (inc i)
                  y (operand evaluate (nth edges j) (nth children j))
                  committed (assoc result x y)]
              (when *observe*
                (emit! :pair-commit [container :entry (quot i 2)] (quot i 2) nil nil))
              (recur (inc j) committed))
            (recur (inc i) (conj result x))))))))

(defn evaluate-literal [form evaluate]
  (let [edges (source-edges! form)]
    (with-invocation
      #(fold (literal-op form) (container-id form edges) edges
             (mapv :value edges) evaluate))))

(defn- identity-value [x]
  ;; EDN has one ordinary machine-integer spelling. In-memory ordinals
  ;; produced by count/range can be Integer or Long. Strip only incidental
  ;; object metadata after the syntax sidecar has become explicit fields.
  (cond (instance? clojure.lang.IObj x) (with-meta x nil)
        (instance? Integer x) (long x)
        :else x))

(defn- canonical [f x]
  (binding [*print-meta* false *print-length* nil *print-level* nil
            *print-dup* false *print-readably* true *print-namespace-maps* false]
    (f (walk/postwalk identity-value x))))

(defn content-id [domain x]
  (canonical #(codec/content-id domain %) x))

(defn- operand-id [edge instruction]
  (content-id :uniform/collection-operand-v1 [(dissoc edge :operand-id) instruction]))

(defn lower-literal [form lower]
  (let [op (literal-op form)
        edges (source-edges! form)
        children (mapv #(lower (:value %)) edges)
        schedule (mapv (fn [edge child]
                         (let [ref (dissoc edge :value)]
                           (assoc ref :operand-id (operand-id ref child))))
                       edges children)]
    (merge {:op op :container-id (container-id form edges) :occurrences schedule}
           (if (= op :map-literal)
             {:entries (mapv (fn [[k v]] {:key k :value v}) (partition 2 children))}
             {:items children}))))

(defn- children! [{:keys [op entries items occurrences container-id] :as instruction}]
  (let [pairs? (= op :map-literal)]
    (when-not (and (some? container-id)
                   (= #{:op :occurrences :container-id (if pairs? :entries :items)}
                      (set (keys instruction)))
                   (if pairs?
                     (and (vector? entries)
                          (every? #(and (map? %) (= #{:key :value} (set (keys %)))) entries))
                     (vector? items)))
      (invalid! :invalid-container {}))
    (validate-edges! op occurrences)
    (let [children (if pairs? (into [] (mapcat (juxt :key :value)) entries) items)]
      (when-not (= (count occurrences) (count children))
        (invalid! :operand-count {}))
      (doseq [edge occurrences]
        (when-not (and (= [container-id (:ordinal edge)] (:occurrence-id edge))
                       (not (contains? edge :value))
                       (= (:operand-id edge)
                          (operand-id edge (nth children (:ordinal edge)))))
          (invalid! :detached-operand edge)))
      children)))

(defn- validate-instruction! [seen edges containers constants {:keys [op args body] :as instruction}]
  (let [children
        (case op
          (:literal :quote :local) []
          :quoted-datum (if (contains? constants (:datum-node-id instruction)) []
                            (invalid! :unknown-quoted-datum {}))
          (:println :builtin-call :function-call) args
          :do body
          :if ((juxt :test :then :else) instruction)
          :let (into (mapv :expr (:bindings instruction)) body)
          (:vector-literal :set-literal :map-literal)
          (let [id (:container-id instruction)
                refs (:occurrences instruction)
                xs (children! instruction)
                c (get containers id)
                attached (case (:kind c)
                           :map (into [] (mapcat (juxt :key :value)) (:entries c))
                           :set (:members c)
                           :vector (:items c)
                           (invalid! :unknown-container {}))]
            (when-not (and (= op ({:map :map-literal :set :set-literal
                                   :vector :vector-literal} (:kind c)))
                           (= (mapv :node-id attached) (mapv :child-form-id refs))
                           (= (mapv :occurrence-id attached) (mapv :occurrence-id refs)))
              (invalid! :schedule-disagrees-with-syntax {}))
            (when (contains? @seen id)
              (invalid! :repeated-container {}))
            (vswap! seen conj id)
            (doseq [edge refs]
              (when (contains? @edges (:child-form-id edge))
                (invalid! :repeated-child edge))
              (vswap! edges conj (:child-form-id edge)))
            xs)
          (invalid! :unknown-instruction {}))]
    (when-not (vector? children) (invalid! :invalid-children {}))
    (doseq [child children]
      (validate-instruction! seen edges containers constants child))))

(def plan-kind :uniform/stage0-hosted-core-compiled-plan)
(def plan-version 2)

(defn plan-id [plan]
  (content-id :uniform/stage0-plan-v2 (dissoc plan :plan-id)))

(defn- checked-request-id [request]
  (content-id :uniform/stage0-request-v2 request))

(defn- prepare!
  "Validate the complete tree before starting any effect. Integrity checks
  detect stale or damaged products. They do not authenticate a producer."
  [plan]
  (let [{:keys [request request-id occurrence-record]} plan]
    (when-not (and (= plan-kind (:kind plan))
                   (= 'main (:entrypoint plan))
                   (= plan-version (:schema-version plan) (:schema-version request))
                   (= contract (:contract request))
                   (= (:source plan) (:source request))
                   (= (:module plan) (:module request))
                   (= request-id (checked-request-id request))
                   (= (:occurrence-id request)
                      (content-id :uniform/stage0-expanded-v2 occurrence-record))
                   (= (:plan-id plan) (plan-id plan)))
      (invalid! :stale-plan {}))
    (records/validate! occurrence-record)
    (records/verify-binding! occurrence-record request content-id)
    (let [seen (volatile! #{}) edges (volatile! #{})
          constants (quoted/constants occurrence-record)
          containers (into {} (map (juxt :node-id identity)) (:containers occurrence-record))]
      (doseq [[_ function] (:functions plan)]
        (when-not (vector? (:instructions function))
          (invalid! :invalid-body {}))
        (doseq [instruction (:instructions function)]
          (validate-instruction! seen edges containers constants instruction)))
      (program/check-instructions! plan)
      constants)))

(defn validate-plan! [plan]
  (prepare! plan)
  plan)

(def ^:dynamic ^:private *validated-plan* nil)
(def ^:dynamic ^:private *constants* nil)

(defn constant! [id]
  (if (contains? *constants* id) (get *constants* id)
      (invalid! :unknown-quoted-datum {})))

(defn unordered-emitter-instruction
  "The archived Uniform assembler sorts Map and Set expressions. Its output
  is inspectable, but those two instructions lack a source schedule. Scan
  executable children only, including unreachable arms. Neither summary
  totals nor quoted data can confer or remove admission. Compiler artifact
  plans and C5 bundles are different products with their own owners."
  [plan]
  (when (= :uniform/stage2-hosted-core-compiled-plan (:kind plan))
    (loop [pending (seq (mapcat :instructions (vals (:functions plan))))]
      (when pending
        (let [{:keys [op args body bindings items] :as instruction} (first pending)]
          (if (#{:map-literal :set-literal} op)
            instruction
            (let [children
                  (case op
                    (:println :builtin-call :function-call :compiler-module-call :recur) args
                    :vector-literal items
                    :do body
                    :if [(:test instruction) (:then instruction) (:else instruction)]
                    (:let :loop) (concat (map :expr bindings) body)
                    :throw [(:value instruction)]
                    [])]
              (recur (seq (concat children (rest pending)))))))))))

(defn with-validated-plan [plan stage2-check f]
  (if (and (some? plan) (identical? plan *validated-plan*))
    (f)
    (let [constants (if (= :uniform/stage2-hosted-core-compiled-plan (:kind plan))
                      (do (when-not (stage2-check plan) (invalid! :unrecognized-stage2-plan {}))
                          (when-let [bad (unordered-emitter-instruction plan)]
                            (invalid! :missing-stage2-source-schedule {:op (:op bad)})))
                      (prepare! plan))]
      (binding [*validated-plan* plan *constants* constants]
        (with-invocation f)))))

(defn execute-literal [plan {:keys [op container-id occurrences] :as instruction} execute]
  (let [pairs? (= op :map-literal)
        children (if pairs?
                   (into [] (mapcat (juxt :key :value)) (:entries instruction))
                   (:items instruction))]
    (cond
      (and (identical? *validated-plan* plan)
           (= :uniform/stage2-hosted-core-compiled-plan (:kind plan)))
      ;; Only the inherently sequential Vector is admissible here.
      (if (= :vector-literal op)
        (mapv execute children)
        (invalid! :missing-stage2-source-schedule {:op op}))
      (and (some? plan) (identical? *validated-plan* plan))
      (fold op container-id occurrences children execute)
      :else (invalid! :unvalidated-execution {}))))

(def ^:dynamic ^:private *plan-cache* nil)
(def ^:dynamic *cache-event* nil)

(defn with-stage0-plan-cache
  "Opt in to reuse within one caller-controlled invocation. No process-wide
  cache, path lookup, or trust in caller-supplied content IDs."
  [f]
  (binding [*plan-cache* (atom {})] (grammar/with-scope f)))

(defn- syntax-input [form]
  (cond
    (seq? form) [:list (mapv syntax-input form)]
    (literal-op form)
    (let [edges (source-edges! form)]
      [(literal-op form) (container-id form edges)
       (mapv #(update % :value syntax-input) edges)])
    :else [:atom form]))

(defn module-policy [module]
  (select-keys module [:module :source-path :profile :target :effects
                       :capabilities :providers :exports :safety]))

(defn occurrence-record [module]
  (let [stream (:uniform.macro-expansion/ordered-occurrence-stream (meta (:forms module)))]
    (when-not (and stream (= (:module module) (:module stream)))
      (invalid! :missing-expansion {}))
    (program/check-forms! (records/from-stream stream content-id) (:forms module))))

(defn compile-plan [source-path source-text module produce]
  (let [record (occurrence-record module)
        syntax (mapv (juxt syntax-input syntax/canonical-syntax-form) (:forms module))
        input (dissoc module :forms :function-table)
        source-id (str "sha256:" (digest/sha256-hex source-text))
        request {:contract contract
                 :schema-version plan-version
                 :source {:path source-path :sha256 source-id}
                 :module (module-policy module)
                 :module-input-id (content-id :uniform/stage0-module-v2 input)
                 :syntax-id (content-id :uniform/stage0-syntax-v2 syntax)
                 :occurrence-id (content-id :uniform/stage0-expanded-v2 record)
                 :macro-environment-id (get-in record [:unit :macro-environment-sha256])}
        id (checked-request-id request)
        preimage (when *plan-cache*
                   (canonical codec/canonical-bytes
                              [request source-text input syntax record
                               (:uniform.macro-expansion/ordered-occurrence-stream
                                (meta (:forms module)))]))
        cached (when *plan-cache* (get @*plan-cache* id))]
    (when-not (= source-id (str "sha256:" (get-in record [:unit :source-sha256])))
      (invalid! :source-mismatch {}))
    (if cached
      (do
        (when-not (and (= request (get-in cached [:plan :request]))
                       (java.util.Arrays/equals ^bytes preimage ^bytes (:preimage cached)))
          (invalid! :request-mismatch {}))
        (validate-plan! (:plan cached))
        (when *cache-event* (*cache-event* {:status :hit :key id}))
        (:plan cached))
      (let [base (assoc (produce) :schema-version plan-version
                       :request request :request-id id :occurrence-record record)
            plan (assoc base :plan-id (plan-id base))]
        (validate-plan! plan)
        (when *plan-cache* (swap! *plan-cache* assoc id {:plan plan :preimage preimage}))
        (when *cache-event* (*cache-event* {:status :miss :key id}))
        plan))))
