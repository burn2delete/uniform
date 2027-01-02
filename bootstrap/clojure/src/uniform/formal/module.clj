(ns uniform.formal.module
  "M1 explicit terms and M6 source imports for the standalone proof facet.
  The seed decodes syntax and binds inputs. Only kernel.uform checks proofs."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [uniform.bootstrap :as bootstrap]
            [uniform.digest :as digest]
            [uniform.reader :as reader]
            [uniform.source-unit :as source-unit])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]))

(def kernel-id :uniform.proof/explicit-v1)
(def policy {:profile :formal :target :proof-kernel :safety :safe
             :facets #{:uniform.facet.proof} :effects #{} :capabilities #{}})

(defn fail!
  ([id msg] (fail! id msg {}))
  ([id msg data]
   (throw (ex-info msg (merge {:id id :message msg :profile :formal :target :proof-kernel
                               :provider-id kernel-id :stage :formal-replay} data)))))

(defn- expect! [ok message]
  (when-not ok (fail! "P12-PROOF" message)))

(defn sha [text] (str "sha256:" (digest/sha256-hex text)))

(defn read-text! [path]
  (try
    (Files/readString (.toPath (io/file path)) StandardCharsets/UTF_8)
    (catch java.io.IOException _
      (fail! "P12-PROOF" "Expected a readable UTF-8 file" {:source-span {:source path}}))))

(defn- at [record f]
  (try (f (:form record))
       (catch clojure.lang.ExceptionInfo e
         (throw (ex-info (ex-message e) (assoc (ex-data e) :source-span (:span record)) e)))))

(defn- literal! [form]
  ;; Preserve the C2 occurrence check before maps/sets can lose duplicates.
  (expect! (every? #{:uniform.reader/form-id :uniform.reader/ordered-occurrences}
                   (keys (meta form)))
           "Proof source cannot carry reader metadata")
  (when (coll? form)
    (let [items (reader/ordered-occurrences form)]
      (expect! (= (count items) (* (if (map? form) 2 1) (count form)))
               "Duplicate map key or set element")
      (doseq [{:keys [value origin]} items]
        (expect! (= :source (:kind origin)) "A proof must use explicit source forms")
        (literal! value)))))

(defn- clause [acc item]
  (let [[k v & tail] (when (seq? item) item)]
    (expect! (and (keyword? k) (next item) (not (contains? acc k)))
             "Expected a unique namespace clause")
    (if (= k :requires)
      (assoc acc k (vec (rest item)))
      (do (expect! (empty? tail) "Unexpected namespace clause operands")
          (assoc acc k v)))))

(defn- header [form role]
  (expect! (and (seq? form) (= 'ns (first form)) (simple-symbol? (second form)))
           "Expected an explicit proof namespace")
  (let [clauses (reduce clause {} (drop 2 form))
        extra (apply dissoc clauses (keys policy))
        base (select-keys clauses (keys policy))]
    (when-not (= base policy)
      (fail! (cond
               (not= :safe (:safety base)) "P12-UNSAFE"
               (not= #{} (:effects base)) "P12-EFFECT"
               :else "L14-PROFILE")
             "Expected the safe, pure, formal proof-kernel policy"))
    (expect! (= (set (keys (dissoc extra :requires)))
                (if (= role :library) #{:exports} #{:metadata}))
             "Unexpected or missing proof namespace clause")
    (let [metadata (:metadata clauses)]
      (case role
        :proof (expect! (and (not (:requires extra)) (map? metadata)
                             (= #{:request-sha256} (set (keys metadata)))
                             (string? (:request-sha256 metadata))
                             (re-matches #"sha256:[a-f0-9]{64}" (:request-sha256 metadata)))
                        "The proof must cite the caller's request digest")
        :request (when-not (and (map? metadata)
                                (= #{:assumptions :libraries} (set (keys metadata)))
                                (map? (:libraries metadata))
                                (vector? (:assumptions metadata))
                                (empty? (:assumptions metadata)))
                   (fail! "P12-ASSUMPTION" "List exact library digests and an empty assumption vector"))
        :library (expect! (and (vector? (:exports extra)) (seq (:exports extra))
                               (every? simple-symbol? (:exports extra)))
                          "A proof library must list its exports")))
    (assoc extra :module (second form))))

(defn read-source!
  "Read one immutable source snapshot with the current Uniform reader."
  [role path text]
  (expect! (source-unit/uniform-source? path) "Expected a .uform path")
  ;; Only digest strings occur in this grammar. Even empty reader metadata
  ;; or a dropped conditional could otherwise disappear before validation.
  (when (some #(re-find #"#\?|\^" (first (str/split % #";" 2))) (str/split-lines text))
    (fail! "P12-PROOF" "Proof sources exclude reader conditionals and reader metadata"))
  (let [[ns-record & records :as all] (bootstrap/read-source-form-records path text)]
    (doseq [record all] (at record literal!))
    (expect! (seq records) "Expected a namespace and at least one declaration")
    (assoc (at ns-record #(header % role))
           :role role :sha256 (sha text) :records (vec records) :source path)))

;; The surface grammar uses explicit, ordered binders. Arrow parameters are
;; anonymous. No name in a term can refer to an anonymous parameter.
(declare term)

(defn- binders [locals v]
  (expect! (and (vector? v) (even? (count v))) "Expected [name type ...]")
  (reduce (fn [[out scope] [name ty]]
            (expect! (and (simple-symbol? name) (not-any? #(= name (:name %)) out))
                     "Expected a distinct binder name")
            [(conj out {:name name :type (term scope ty)}) (conj scope name)])
          [[] locals] (partition 2 v)))

(defn- bind [op params body]
  (reduce (fn [out {:keys [name type]}]
            (assoc {:op op :param name :domain type}
                   (if (= :pi op) :codomain :body) out))
          body (rseq params)))

(defn- branch [locals form]
  (expect! (and (vector? form) (= 2 (count form)) (seq? (first form))
                (seq (first form)) (every? simple-symbol? (first form)))
           "Expected [(constructor fields ...) body]")
  (let [[[ctor & params] body] form]
    {:ctor ctor :params (vec params) :body (term (into locals params) body)}))

(defn- app [f x] {:op :app :fn f :arg x})

(defn- term [locals form]
  (cond
    (= form 'Prop) {:op :sort :level 0}
    (= form 'Type) {:op :sort :level 1}
    (simple-symbol? form)
    (do (when (contains? #{'_ 'sorry 'admit 'hole 'oracle} form)
          (fail! "P12-ASSUMPTION" "A hole or oracle cannot supply a term"))
        {:op (if (locals form) :var :const) :name form})

    (and (seq? form) (seq form))
    (let [[head a b & more] form]
      (case head
        Type (if (and (= 2 (count form)) (integer? a) (zero? a))
               {:op :sort :level 1}
               (fail! "P12-UNIVERSE" "Only Type 0 is supported"))
        (fn forall Pi)
        (do (expect! (and (= 3 (count form)) (vector? a) (seq a)) "Expected binders and one body")
            (let [[params scope] (binders locals a)]
              (bind (if (= 'fn head) :lam :pi) params (term scope b))))
        ->
        (do (expect! (<= 3 (count form)) "An arrow requires a domain and range")
            (bind :pi (mapv #(hash-map :name '_ :type (term locals %)) (butlast (rest form)))
                  (term locals (last form))))
        match
        (do (expect! (and (= :motive b) (seq more)) "An explicit match motive is required")
            {:op :match :scrutinee (term locals a) :motive (term locals (first more))
             :cases (mapv #(branch locals %) (rest more))})
        (do (expect! (or (next form) (and (simple-symbol? head) (not (locals head))
                                          (not (#{'Prop 'Type} head))))
                     "Only a constant can use the nullary form")
            (reduce app (map #(term locals %) form)))))
    :else (fail! "P12-PROOF" "Unsupported proof term")))

(defn- inductive [[_ name parameters & options]]
  (let [[params scope] (binders #{} parameters)
        indexed? (= :indices (first options))
        [indices _] (binders scope (if indexed? (second options) []))
        [marker sort & ctors] (if indexed? (drop 2 options) options)]
    (expect! (= :sort marker) "Expected [:indices binders] :sort universe")
    {:kind :inductive :name name :params params :indices indices :sort (term #{} sort)
     :ctors (mapv (fn [form]
                    (expect! (and (seq? form) (simple-symbol? (first form))) "Expected a constructor")
                    (let [[ctor v & args] form
                          [fields local] (binders scope v)]
                      {:name ctor :fields fields :result-indices (mapv #(term local %) args)}))
                  ctors)}))

(defn- recursive [[_ name parameters options ret body :as form] proof?]
  (expect! (and (= 6 (count form)) (map? options) (= #{:decreasing} (set (keys options)))
                (simple-symbol? (:decreasing options)))
           "Expected a recursive declaration with one decreasing argument")
  (let [[params scope] (binders #{} parameters)]
    {:kind (if proof? :induction :defrec) :name name :params params
     :decreasing (:decreasing options) :return (term scope ret) :body (term scope body)}))

(defn- tactic! [message]
  (fail! "P12-TACTIC" message))

;; The M2/M8 shortcuts only construct candidate terms. Even a closed decide
;; must exhibit a reflexivity witness and pass conversion in kernel.uform.
(defn- reflexivity [goal]
  (if (= {:op :const :name 'Eq} (get-in goal [:fn :fn :fn]))
    (-> (term #{} 'refl) (app (get-in goal [:fn :fn :arg])) (app (get-in goal [:fn :arg])))
    (tactic! "Expected an explicit equality")))

(defn- script [ty steps]
  (loop [goal ty params [] remaining steps]
    (let [[step & more] remaining
          [op & args] (if (seq? step) step [step])
          names (set (map :name params))]
      (cond
        (#{'intro 'intros} op)
        (do
          (when-not (and (seq args) (or (= op 'intros) (= 1 (count args)))
                         (every? simple-symbol? args))
            (tactic! "Expected explicit introduction names"))
          (let [[body binders]
                (reduce (fn [[target out] name]
                          (when-not (and (= :pi (:op target))
                                         (or (= '_ (:param target)) (= name (:param target)))
                                         (not-any? #(= name (:name %)) out))
                            (tactic! "Introduce distinct binders in statement order"))
                          [(:codomain target) (conj out {:name name :type (:domain target)})])
                        [goal params] args)]
            (recur body binders more)))

        more (tactic! "Unexpected tactics after the final step")

        :else
        (bind :lam params
              (cond
                (and (= op 'exact) (= 1 (count args))) (term names (first args))
                (= step 'assumption)
                (if-let [witness (some #(when (= goal (:type %)) (:name %)) params)]
                  (term names witness)
                  (tactic! "No hypothesis has the required type"))
                (= step 'rfl) (reflexivity goal)
                (and (= step 'decide) (empty? params)) (reflexivity goal)
                :else (tactic! "Unsupported tactic or unsolved goal")))))))

(defn- declaration [role form]
  (expect! (and (seq? form) (simple-symbol? (second form))) "Expected a named declaration")
  (let [[op name ty body] form
        proof? (= role :proof)]
    (when (or (and proof? (not (#{'defthm 'deflemma 'defrec} op)))
              (and (= role :request) (not (#{'def 'defrec 'definductive 'claim} op)))
              (and (= role :library) (= op 'claim)))
      (fail! "P12-ASSUMPTION" "This declaration is not allowed in this input"))
    (case op
      definductive (inductive form)
      defrec (recursive form proof?)
      claim (do (expect! (= 3 (count form)) "Expected one requested proposition")
                {:name name :type (term #{} ty)})
      (def defthm deflemma)
      (do (expect! (= 4 (count form)) "Expected a type and one explicit body")
          (let [type-term (term #{} ty)]
            {:kind (if (= op 'def) :def :thm) :name name :type type-term
             :value (if (and (not= op 'def) (seq? body) (= 'by (first body)))
                      (script type-term (rest body))
                      (term #{} body))}))
      (fail! "P12-ASSUMPTION" "Unsupported declaration, axiom or certificate"))))

;; Libraries are explicit source inputs. No search paths, cached environments
;; or imported certificates. The request locks all bytes, including transitive
;; libraries. Earlier dependencies are replayed first in an empty signature.
(defn- imports [libraries specs]
  (reduce (fn [seen spec]
            (expect! (and (vector? spec) (= 3 (count spec))
                          (simple-symbol? (first spec)) (= :refer (second spec)))
                     "Expected [module :refer [names ...]]")
            (let [[module _ names] spec
                  public (get libraries module)]
              (when-not public
                (fail! "C5-UNRESOLVED" "Libraries must precede dependents" {:dependency module}))
              (expect! (and (not (contains? seen module)) (vector? names) (seq names)
                            (every? (set public) names) (apply distinct? names))
                       "Missing export or duplicate import")
              (assoc seen module names)))
          {} specs))

(defn- declared-names [decls]
  (vec (mapcat #(cons (:name %) (map :name (:ctors %))) decls)))

(defn- resolve! [scope decl]
  (doseq [node (tree-seq coll? seq decl) :when (map? node)
          :let [ref (if (= :const (:op node)) (:name node) (:ctor node))]
          :when (and ref (not (scope ref)))]
    (fail! "C5-UNRESOLVED" (str "Unknown proof name " ref)
           {:symbol ref :claim-id (:name decl)})))

(defn- decode [source inherited]
  (let [{:keys [role records]} source
        decls (mapv #(at % (partial declaration role)) records)
        scope (into inherited (declared-names decls))]
    (doseq [[record decl] (map vector records decls)]
      (at record (fn [_] (resolve! scope decl))))
    decls))

(defn- libraries! [sources]
  (reduce (fn [{:keys [exports] :as state} {:keys [module requires records] :as source}]
            (expect! (and (= :library (:role source)) (not (exports module)))
                     "Expected distinct source libraries")
            (let [deps (imports exports requires)
                  decls (decode source (set (mapcat val deps)))
                  names (declared-names decls)]
              (expect! (= names (:exports source)) "List every library declaration in export order")
              (-> state
                  (assoc-in [:exports module] names)
                  (assoc-in [:dependencies module] (keys deps))
                  (assoc-in [:locks module] (:sha256 source))
                  (update :definitions into decls)
                  (update :records into records))))
          {:exports {} :dependencies {} :locks {} :definitions [] :records []} sources))

(defn- used-modules [deps roots]
  (loop [remaining (seq roots) seen #{}]
    (if-let [m (first remaining)]
      (recur (if (seen m) (next remaining) (concat (deps m) (next remaining))) (conj seen m))
      seen)))

(defn prepare!
  "Lower independently read caller inputs and proof to the explicit kernel IR."
  [request proof libraries]
  (expect! (and (= :request (:role request)) (= :proof (:role proof)))
           "Expected request and evidence inputs")
  (let [binding (assoc policy :module (:module request) :request-sha256 (:sha256 request))
        citation (assoc policy :module (:module proof)
                        :request-sha256 (get-in proof [:metadata :request-sha256]))
        {:keys [exports dependencies locks definitions records]} (libraries! libraries)
        refs (imports exports (:requires request))]
    (when-not (and (= locks (get-in request [:metadata :libraries]))
                   (= (set (keys exports)) (used-modules dependencies (keys refs)))
                   (not (contains? exports (:module request))))
      (fail! "DOM19-STALE" "The supplied library sources differ from the requested dependency closure"))
    (let [scope (set (mapcat val refs))
          [defs claims] (split-with :kind (decode request scope))
          proofs (decode proof (into scope (declared-names defs)))]
      (expect! (and (seq claims) (not-any? :kind claims)) "Place all claims after the definitions")
      {:request {:binding binding :assumptions (get-in request [:metadata :assumptions])
                 :definitions (into definitions defs) :claims (vec claims)}
       :evidence {:binding citation :proofs proofs}
       :inputs (mapv #(select-keys % [:module :role :sha256]) (concat libraries [request proof]))
       :definition-spans (mapv :span (concat records (take (count defs) (:records request))))
       :claim-spans (mapv :span (drop (count defs) (:records request)))
       :proof-spans (mapv :span (:records proof))})))

(defn proof-object [proof]
  (let [{:keys [name kind params return body type value]} proof
        recursive? (= :induction kind)]
    (cond-> {:name name :rule kind :axioms []
             :type (if recursive? (bind :pi params return) type)
             :proof (if recursive? (bind :lam params body) value)}
      recursive? (assoc :decreasing-index (.indexOf (mapv :name params) (:decreasing proof))))))
