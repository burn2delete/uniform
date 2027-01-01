(ns uniform.compiler.checked-core-export
  "Pure Checked Core 0.1.0 selector projection.

   This module serializes checked facts in the adopted UC01 envelope. The
   initial boundary intentionally emits the schema's unsigned design-study
   evidence state. It has no issuer, target authorization or execution hook."
  (:refer-clojure :exclude [identity])
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [uniform.compiler.uc01 :as uc01]))

(def ^:const module-name "convergence.scalar")
(def ^:const source-path "src/convergence/scalar.uform")
(def ^:const export-name "choose")
(def ^:const language-profile "core")
(def ^:const fragment "scalar-select.0")
(def ^:const registry-digest
  "sha256:b0ed44a1408eeb5413e5e903f82b94c44b85dba2ea2e69a133da156b8b23d214")

(def ^:private expected-root-keys
  #{"kind" "schema" "status" "core" "provenance" "evidence" "requests" "integrity"})
(def ^:private expected-core-keys
  #{"edition" "rules" "registry" "languageProfile" "fragment" "requiredFeatures"
    "dependencies" "modules" "declarations" "entries" "functions" "globals"
    "initializers" "types" "patterns" "dispatch" "constants" "bindings" "nodes"
    "rights" "lifetimes" "flows" "checks"})
(def ^:private obligations
  ["bindings" "type" "effect" "authority" "ownership" "safety" "order" "origins"])
(def ^:private rules
  {"reader" "reader.0"
   "expander" "hygiene.0"
   "semantics" "sequential.0"
   "resolution" "resolved.0"
   "types" "closed.0"
   "effects" "effects.0"
   "ownership" "ownership.0"
   "safety" "safe.0"
   "prelude" "fixture-prelude.0"})
(def ^:private input-keys
  #{:text :digest :export-span :function-span :parameters :body
    :module :logical-path :function-name})
(def ^:private required-input-keys
  #{:text :digest :export-span :function-span :parameters :body})
(def ^:private lo-i64 Long/MIN_VALUE)
(def ^:private hi-i64 Long/MAX_VALUE)

(defn- reject! [code data]
  (throw (ex-info (str "Checked Core export " (name code))
                  (assoc data :id (str "U02-" (clojure.string/upper-case (name code)))))))

(defn- require! [condition code data]
  (when-not condition (reject! code data)))

(defn- closed-keys! [value expected where]
  (require! (and (map? value)
                 (every? string? (keys value))
                 (= expected (set (keys value))))
            :closed-object
            {:where where :expected (vec (sort expected))
             :actual (when (map? value) (vec (sort (filter string? (keys value)))))}))

(defn- int-range? [x lower upper]
  (and (integer? x) (<= lower x upper)))

(defn- parse-natural! [text code where]
  (require! (and (string? text) (re-matches #"(?:0|[1-9][0-9]*)" text))
            code {:where where :value text})
  (bigint (java.math.BigInteger. ^String text)))

(defn- scalar-span! [^bytes source span expected where]
  (require! (and (vector? span) (= 2 (count span))
                 (every? integer? span)
                 (<= 0 (first span) (second span) (alength source)))
            :source-span {:where where :span span :source-length (alength source)})
  (let [part (try (uc01/decode-utf8-exact source (first span) (second span))
                  (catch clojure.lang.ExceptionInfo e
                    (reject! :source-span {:where where :span span
                                           :cause (:id (ex-data e))})))]
    (when (some? expected)
      (require! (= expected part) :source-spelling
                {:where where :expected expected :actual part :span span}))
    part))

(defn- signature [params result]
  {"effects" [] "exits" [] "params" params "requires" [] "result" result})

(defn- initial-core []
  {"edition" "uniform.foundation.0"
   "rules" rules
   "registry" {"name" "uniform.operations" "revision" "0.2.0"
               "digest" registry-digest}
   "languageProfile" language-profile
   "fragment" fragment
   "requiredFeatures" []
   "dependencies" []
   "modules" []
   "declarations" []
   "entries" []
   "functions" []
   "globals" []
   "initializers" []
   "types" []
   "patterns" []
   "dispatch" []
   "constants" []
   "bindings" []
   "nodes" []
   "rights" []
   "lifetimes" []
   "flows" [{"id" "w0" "uses" [] "edges" []}]
   "checks" []})

(defn- canonical-index [prefix n] (str prefix n))

(defn- exact-type! [value where]
  (require! (contains? #{"Bool" "I64"} value) :unsupported-type
            {:where where :type value})
  value)

(defn- stable-name! [value where]
  ;; The reader owns spelling. Carry the unqualified token unchanged, including
  ;; Unicode, and derive identity exclusively from the resolved lexical edge.
  ;; L1 permits the unqualified symbol / itself. A slash in a longer name
  ;; would be a namespace separator, which this fragment does not admit.
  (require! (and (string? value) (not (str/blank? value))
                 (or (= "/" value) (not (str/includes? value "/")))
                 (not (#{"if" "let" "true" "false" "nil"} value)))
            :identifier {:where where :value value})
  value)

(defn- node-span! [source form where]
  (require! (map? form) :malformed-expression {:where where :form-type (some-> form class str)})
  (scalar-span! source (:span form) nil where))

(defn- expression-keys! [form]
  (let [keys-by-tag {:literal #{:tag :type :span :value}
                     :local #{:tag :type :span :name :ordinal}
                     :if #{:tag :type :span :test :then :else}
                     :let #{:tag :type :span :bindings :body}}
        expected (get keys-by-tag (:tag form))]
    (require! expected :unsupported-expression {:tag (:tag form)})
    (require! (= expected (set (keys form))) :expression-shape
              {:tag (:tag form) :expected (vec (sort expected))
               :actual (vec (sort (filter keyword? (keys form))))})))

(defn- intern-constant! [state type datum]
  (let [key [type datum]]
    (if-let [id (get @(:constant-index state) key)]
      id
      (let [id (canonical-index "c" (count @(:constants state)))]
        (swap! (:constant-index state) assoc key id)
        (swap! (:constants state) conj {"id" id "type" type "datum" datum})
        id))))

(defn- fresh-node! [state]
  (let [id (canonical-index "n" (count @(:nodes state)))]
    (swap! (:nodes state) conj nil)
    id))

(defn- put-node! [state id node]
  (let [index (Long/parseLong (subs id 1))]
    (swap! (:nodes state) assoc (int index) node)
    id))

(defn- node-record [id tag type data resources optimizations]
  {"checks" [] "data" data "effects" [] "exits" [] "flow" "w0" "id" id
   "optimizations" optimizations "requires" [] "resources" resources
   "safety" "proven-safe" "tag" tag "type" type})

(declare lower-expression!)

(defn- lower-expression! [state env form]
  (expression-keys! form)
  (node-span! (:source state) form (:tag form))
  (let [tag (:tag form)
        type (exact-type! (:type form) {:tag tag :span (:span form)})
        id (fresh-node! state)
        _ (swap! (:node-spans state) assoc id (:span form))]
    (case tag
      :literal
      (let [value (:value form)
            datum (case type
                    "Bool" (do (require! (instance? Boolean value) :literal
                                        {:type type :value value})
                               (scalar-span! (:source state) (:span form)
                                             (str value) :literal)
                               {"tag" "bool" "value" value})
                    "I64" (do (require! (int-range? value lo-i64 hi-i64) :literal
                                       {:type type :value (str value)})
                              (scalar-span! (:source state) (:span form)
                                            (str value) :literal)
                              {"tag" "int" "value" (str value)}))
            constant (intern-constant! state type datum)]
        (put-node! state id (node-record id "literal" type
                                         {"constant" constant} [] ["ordered"])))

      :local
      (let [name (stable-name! (:name form) :local)
            _ (scalar-span! (:source state) (:span form) name :local)
            expected-ordinal (:ordinal form)
            binding (get env name)]
        (require! (and binding (integer? expected-ordinal)
                       (= expected-ordinal (:ordinal binding)))
                  :binding-resolution
                  {:name name :ordinal expected-ordinal
                   :resolved-ordinal (:ordinal binding)})
        (require! (= type (:type binding)) :binding-type
                  {:name name :node-type type :binding-type (:type binding)})
        (put-node! state id (node-record id "local" type
                                         {"binding" (:id binding)} [] ["ordered"])))

      :if
      (do
        (require! (= "Bool" (:type (:test form))) :condition-type
                  {:span (:span (:test form)) :type (:type (:test form))})
        (let [test-id (lower-expression! state env (:test form))
              then-id (lower-expression! state env (:then form))
              else-id (lower-expression! state env (:else form))]
          (require! (= (:type (:then form)) (:type (:else form)) type)
                    :branch-type {:type type :then (:type (:then form))
                                  :else (:type (:else form))})
          (put-node! state id
                     (node-record id "if" type
                                  {"else" else-id "test" test-id "then" then-id
                                   "truth" "Bool"}
                                  ["continuation"] ["branch-exclusive" "ordered"]))))

      :let
      (let [bindings (:bindings form)]
        (require! (vector? bindings) :malformed-let
                  {:span (:span form) :bindings-type (some-> bindings class str)})
        (let [[binding-data env-after]
              (loop [remaining bindings scope env output []]
                (if (seq remaining)
                  (let [binding-form (first remaining)
                        _ (require! (map? binding-form) :malformed-binder
                                    {:site id :value-type (some-> binding-form class str)})
                        _ (require! (= #{:name :type :span :init} (set (keys binding-form)))
                                    :binder-shape {:site id})
                        name (stable-name! (:name binding-form) :binder)
                        binder-type (exact-type! (:type binding-form) :binder)
                        binder-span (:span binding-form)
                        _ (scalar-span! (:source state) binder-span name :binder)
                        binder-id (canonical-index "b" (count @(:bindings state)))
                        ordinal (count @(:bindings state))
                        _ (swap! (:bindings state) conj
                                 {"id" binder-id "lifetime" "l0" "mode" "copy"
                                  "role" "let" "site" id "type" binder-type})
                        _ (swap! (:binding-spans state) conj binder-span)
                        _ (swap! (:binding-names state) conj name)
                        init-form (:init binding-form)
                        _ (require! init-form :missing-initializer {:name name :site id})
                        init-type (:type init-form)
                        _ (require! (= binder-type init-type) :initializer-type
                                    {:name name :expected binder-type :actual init-type})
                        init-id (lower-expression! state scope init-form)
                        binding {"binder" binder-id "init" init-id}
                        next-scope (assoc scope name {:id binder-id :ordinal ordinal
                                                      :type binder-type})]
                    (recur (next remaining) next-scope (conj output binding)))
                  [output scope]))
              body-form (:body form)
              _ (require! body-form :missing-body {:site id})
              _ (require! (= type (:type body-form)) :let-body-type
                          {:site id :expected type :actual (:type body-form)})
              body-id (lower-expression! state env-after body-form)]
          (put-node! state id (node-record id "let" type
                                           {"bindings" binding-data "body" body-id}
                                           ["continuation"] ["ordered"]))))

      (reject! :unsupported-expression {:tag tag :span (:span form)}))))

(defn- source-origin [id site source start end kind introduced-by spelling]
  {"end" (str end) "id" id "introducedBy" introduced-by "kind" kind
   "parent" nil "site" site "source" source "spelling" spelling "start" (str start)})

(defn- pass-record [stage predecessor]
  {"dependencies" (if predecessor [predecessor] [])
   "digest" nil "inputs" [] "outcome" "required" "producer" "unassigned"
   "stage" stage "version" "proposal"})

(defn- request-record [target profile nonce ids]
  {"audience" "design-study" "authority" "review-only"
   "coreId" (:core-id ids) "entry" "e0" "evidenceId" (:evidence-id ids)
   "generation" "0" "grants" [] "lock" nil "nonce" nonce "profile" profile
   "provenanceId" (:provenance-id ids) "seal" nil "sourceId" (:source-id ids)
   "target" target})

(defn- make-evidence [core-id source-id nodes]
  {"coreId" core-id
   "derivations" (mapv (fn [node]
                         {"obligations" obligations
                          "rule" (str "Core." (get node "tag"))
                          "site" (get node "id") "uses" []})
                       nodes)
   "passes" [(pass-record "C2" nil)
             (pass-record "C3" "C2")
             (pass-record "C4" "C3")
             (pass-record "C5" "C4")
             (pass-record "C6" "C5")
             (pass-record "C7" "C6")
             (pass-record "C8" "C7")
             (pass-record "C9" "C8")
             (pass-record "C10" "C9")
             (pass-record "export" "C10")]
   "proofs" [] "seal" nil "sourceId" source-id "toolchain" nil "trust" "design"})

(defn- source-policy [targets]
  {"effects" [] "profile" "core" "requires" [] "safety" "safe" "targets" targets})

(defn- make-package [core provenance]
  (let [core-id (uc01/identity "core" core)
        source-id (uc01/identity "source"
                                 {"sources" (get provenance "sources")
                                  "policy" (get provenance "policy")})
        provenance-id (uc01/identity "provenance" provenance)
        evidence (make-evidence core-id source-id (get core "nodes"))
        evidence-id (uc01/identity "evidence" evidence)
        ids {:core-id core-id :source-id source-id
             :provenance-id provenance-id :evidence-id evidence-id}
        requests [(request-record "js-ts" "js.checked.0" "fixture.js-ts" ids)
                  (request-record "silicon-i64" "silicon.inet-i64-uma64.0"
                                  "fixture.silicon-i64" ids)]
        package {"kind" "uniform.checked-core" "schema" "0.1.0"
                 "status" "proposal" "core" core "provenance" provenance
                 "evidence" evidence "requests" requests
                 "integrity" {"coreId" core-id "evidenceId" evidence-id
                              "provenanceId" provenance-id "sourceId" source-id}}]
    {:package package
     :bytes (uc01/canonical-bytes package)
     :digest nil
     :request-ids (mapv #(uc01/identity "request" %) requests)}))

(defn- validate-source-identity! [input source]
  (let [digest (:digest input)]
    (require! (uc01/digest-string? digest) :source-digest-shape {:digest digest})
    (require! (= digest (uc01/sha256 source)) :source-digest-mismatch
              {:provided digest :computed (uc01/sha256 source)}))
  (when (contains? input :module)
    (require! (= module-name (:module input)) :module
              {:expected module-name :actual (:module input)}))
  (when (contains? input :logical-path)
    (require! (= source-path (:logical-path input)) :source-path
              {:expected source-path :actual (:logical-path input)}))
  (when (contains? input :function-name)
    (require! (= export-name (:function-name input)) :function-name
              {:expected export-name :actual (:function-name input)})))

(defn- build-package [input]
  (require! (and (map? input)
                 (every? keyword? (keys input))
                 (set/subset? (set (keys input)) input-keys)
                 (set/subset? required-input-keys (set (keys input))))
            :input-shape {:keys (when (map? input) (vec (keys input)))})
  (let [text (:text input)
        source (uc01/utf8-bytes text)]
    (validate-source-identity! input source)
    (let [export-span (:export-span input)
          function-span (:function-span input)
          _ (scalar-span! source export-span export-name :export)
          function-source (scalar-span! source function-span nil :function)
          _ (require! (and (pos? (first export-span))
                           (< (second export-span) (first function-span)))
                      :export-context {:span export-span})
          _ (require! (and (str/starts-with? function-source "(")
                           (str/ends-with? function-source ")"))
                      :function-span {:span function-span})
          parameters (:parameters input)]
      (require! (vector? parameters) :parameters-shape
                {:type (some-> parameters class str)})
      (doseq [param parameters]
        (require! (and (map? param)
                       (= #{:name :type :span} (set (keys param))))
                  :parameter-shape {:parameter param}))
      (require! (= 3 (count parameters)) :arity
                {:expected 3 :actual (count parameters)})
      (require! (= ["Bool" "I64" "I64"] (mapv :type parameters)) :signature
                {:parameter-types (mapv :type parameters)})
      (let [parameter-spans (mapv :span parameters)]
        (require! (and (every? (fn [[start end]]
                                 (and (<= (first function-span) start end)
                                      (<= end (second function-span))))
                               parameter-spans)
                       (apply <= (map first parameter-spans)))
                  :parameter-order {:function function-span :parameters parameter-spans}))
      (let [core-state {:source source
                        :nodes (atom [])
                        :node-spans (atom {})
                        :bindings (atom [])
                        :binding-spans (atom [])
                        :binding-names (atom [])
                        :constants (atom [])
                        :constant-index (atom {})}
            params
            (mapv (fn [ordinal param]
                    (let [name (stable-name! (:name param) :parameter)
                          type (exact-type! (:type param) :parameter)
                          span (scalar-span! source (:span param) name :parameter)]
                      (swap! (:bindings core-state) conj
                             {"id" (canonical-index "b" ordinal)
                              "lifetime" "l0" "mode" "copy" "role" "param"
                              "site" "r0" "type" type})
                      (swap! (:binding-spans core-state) conj (:span param))
                      (swap! (:binding-names core-state) conj name)
                      {:id (canonical-index "b" ordinal) :ordinal ordinal
                       :type type :name name :span span}))
                  (range) parameters)
            _ (require! (= (count params) (count (set (map :name params))))
                        :duplicate-parameter {:names (mapv :name params)})
            env (into {} (map (fn [{:keys [id ordinal type name]}]
                               [name {:id id :ordinal ordinal :type type}]) params))
            root (lower-expression! core-state env (:body input))
            root-node (nth @(:nodes core-state) (Long/parseLong (subs root 1)))
            _ (require! (= "I64" (get root-node "type")) :result-type
                        {:expected "I64" :actual (get root-node "type")})
            nodes @(:nodes core-state)
            binders @(:bindings core-state)
            constants @(:constants core-state)
            features (->> nodes (map #(get % "tag")) distinct sort vec)
            signature (signature ["Bool" "I64" "I64"] "I64")
            core (-> (initial-core)
                     (assoc "requiredFeatures" features
                            "modules" [{"declarations" ["d0"]
                                        "exports" [{"declaration" "d0" "name" export-name}]
                                        "id" "m0" "imports" [] "name" module-name
                                        "package" "convergence" "phase" "run" "version" "0.1.0"}]
                            "declarations" [{"function" "f0" "id" "d0" "module" "m0"
                                             "name" export-name "tag" "function"}]
                            "entries" [{"case" "0" "declaration" "d0" "id" "e0"
                                        "initialization" [] "lifetime" "stateless"
                                        "services" [] "signature" signature}]
                            "functions" [{"captures" [] "cases" [{"body" root
                                                                  "params" (mapv :id params)
                                                                  "signature" signature "target" "r0"}]
                                          "id" "f0" "module" "m0" "self" nil "type" "F0"}]
                            "types" [{"args" [] "id" "Bool" "kind" "builtin"
                                      "owner" "uniform.core" "signatures" [] "variants" []}
                                     {"args" [] "id" "F0" "kind" "function" "owner" "structural"
                                      "signatures" [signature] "variants" []}
                                     {"args" [] "id" "I64" "kind" "builtin"
                                      "owner" "uniform.core" "signatures" [] "variants" []}]
                            "lifetimes" [{"id" "l0" "owner" "f0" "parent" nil
                                          "scope" "activation"}]
                            "constants" constants "bindings" binders "nodes" nodes))
            origins
            (vec
             (concat
              [(source-origin "o0" "m0" "s0" 0 (alength source) "authored" nil nil)
               (source-origin "o1" "d0" "s0" (first export-span) (second export-span)
                              "normalized" "entry-wrapper.0" nil)
               (source-origin "o2" "f0" "s0" (first function-span) (second function-span)
                              "normalized" "entry-wrapper.0" nil)]
              (map-indexed
               (fn [i [name span]]
                 (source-origin (canonical-index "o" (+ 3 i)) (canonical-index "b" i)
                                "s0" (first span) (second span) "authored" nil name))
               (map vector @(:binding-names core-state) @(:binding-spans core-state)))
              (map-indexed
               (fn [i node]
                 (let [id (get node "id")
                       supplied-span (get @(:node-spans core-state) id)]
                   (source-origin (canonical-index "o" (+ 3 (count binders) i)) id
                                  "s0" (first supplied-span) (second supplied-span)
                                  "authored" nil nil)))
               nodes)))
            provenance {"debug" nil "origins" origins
                        "policy" (source-policy ["js-ts" "silicon-i64"])
                        "sources" [{"bytes" (str (alength source))
                                    "digest" (:digest input) "id" "s0"
                                    "module" "m0" "path" source-path "phase" "run"}]}]
        (make-package core provenance)))))

(defn project
  "Project one checked scalar selector into UC01. Input fields are source text
   and its SHA-256 digest, exact export/function/parameter byte spans, an
   already ordered typed AST with exact half-open UTF-8 byte spans. Module,
   function and path are fixed by scalar-select.0. This is a pure producer-side
   projection: the caller must supply facts from a fresh source/C6-C10 replay.
   This function does not authenticate that correspondence or grant authority."
  [input]
  (let [result (build-package input)
        bytes (:bytes result)]
    (assoc result :digest (uc01/sha256 bytes))))

(defn- all-references [node]
  (let [tag (get node "tag")
        data (get node "data")]
    (case tag
      "if" [(get data "test") (get data "then") (get data "else")]
      "let" (vec (concat (mapcat (juxt #(get % "init")) (get data "bindings"))
                         [(get data "body")]))
      [])))

(defn- table-ids? [prefix records]
  (= (mapv #(canonical-index prefix %) (range (count records)))
     (mapv #(get % "id") records)))

(defn- verify-node-table! [core]
  (let [nodes (get core "nodes")
        constants (get core "constants")
        _ (require! (and (vector? nodes) (seq nodes) (vector? constants)
                         (table-ids? "n" nodes) (table-ids? "c" constants))
                    :table-order {})
        constant-index (into {} (map (juxt #(get % "id") clojure.core/identity) constants))
        node-position (into {} (map-indexed (fn [i node] [(get node "id") i]) nodes))
        allowed-tags #{"if" "let" "literal" "local"}
        keys-by-tag {"if" #{"else" "test" "then" "truth"}
                     "let" #{"bindings" "body"}
                     "literal" #{"constant"}
                     "local" #{"binding"}}
        expected-opts {"if" ["branch-exclusive" "ordered"]
                       "let" ["ordered"]
                       "literal" ["ordered"]
                       "local" ["ordered"]}
        expected-resources {"if" ["continuation"]
                            "let" ["continuation"]
                            "literal" []
                            "local" []}]
    (doseq [[index node] (map-indexed vector nodes)]
      (closed-keys! node #{"checks" "data" "effects" "exits" "flow" "id"
                           "optimizations" "requires" "resources" "safety" "tag" "type"}
                    :node)
      (let [tag (get node "tag")
            data (get node "data")]
        (require! (contains? allowed-tags tag) :node-tag {:tag tag :site (get node "id")})
        (closed-keys! data (get keys-by-tag tag) [:node-data tag])
        (require! (and (contains? #{"Bool" "I64"} (get node "type"))
                       (= [] (get node "checks")) (= [] (get node "effects"))
                       (= [] (get node "exits")) (= "w0" (get node "flow"))
                       (= (get expected-opts tag) (get node "optimizations"))
                       (= [] (get node "requires"))
                       (= (get expected-resources tag) (get node "resources"))
                       (= "proven-safe" (get node "safety")))
                  :node-static-facts {:site (get node "id")})
        (when (= "if" tag)
          (require! (= "Bool" (get data "truth")) :if-truth {:site (get node "id")}))
        (when (= "let" tag)
          (require! (and (vector? (get data "bindings"))
                         (every? #(and (map? %) (= #{"binder" "init"} (set (keys %))))
                                 (get data "bindings")))
                    :let-bindings {:site (get node "id")}))
        (when (= "literal" tag)
          (require! (contains? constant-index (get data "constant"))
                    :literal-constant {:site (get node "id") :constant (get data "constant")}))
        (let [references (all-references node)]
          (doseq [child references]
            (require! (and (string? child)
                           (integer? (get node-position child))
                           (< index (get node-position child)))
                      :node-edge-order {:site (get node "id") :child child}))
          (let [positions (mapv node-position references)]
            (require! (= positions (vec (sort positions)))
                      :node-child-order {:site (get node "id") :children references})))))
    (doseq [constant constants]
      (closed-keys! constant #{"datum" "id" "type"} :constant)
      (let [type (get constant "type")
            datum (get constant "datum")
            datum-shape? (and (map? datum) (= #{"tag" "value"} (set (keys datum))))]
        (require! (contains? #{"Bool" "I64"} type) :constant-type {:constant constant})
        (if (= "Bool" type)
          (require! (and datum-shape?
                         (= "bool" (get datum "tag"))
                         (instance? Boolean (get datum "value")))
                    :boolean-constant {:constant constant})
          (let [value (get datum "value")]
            (require! (and datum-shape?
                           (= "int" (get datum "tag"))
                           (string? value)
                           (re-matches #"(?:0|[1-9][0-9]*|-[1-9][0-9]*)" value)
                           (<= lo-i64 (bigint (java.math.BigInteger. ^String value)) hi-i64))
                      :integer-constant {:constant constant})))))
    (let [first-use (vec (distinct (keep #(when (= "literal" (get % "tag"))
                                            (get-in % ["data" "constant"])) nodes)))]
      (require! (= (mapv #(get % "id") constants) first-use)
                :constant-order {:ids (mapv #(get % "id") constants) :uses first-use}))
    (let [root (get-in core ["functions" 0 "cases" 0 "body"])
          uses (frequencies (mapcat all-references nodes))
          expected (into {} (map (fn [node]
                                   [(get node "id") (if (= root (get node "id")) 0 1)]) nodes))
          observed (into {} (map (fn [[id _]] [id (get uses id 0)]) expected))]
      (require! (= expected observed) :node-sharing {:expected expected :actual observed}))
    true))

(defn- binder-preorder [node-index site]
  (let [node (get node-index site)
        tag (get node "tag")
        data (get node "data")]
    (case tag
      "if" (vec (mapcat #(binder-preorder node-index %)
                        [(get data "test") (get data "then") (get data "else")]))
      "let" (vec (concat
                  (mapcat (fn [binding]
                            (cons (get binding "binder")
                                  (binder-preorder node-index (get binding "init"))))
                          (get data "bindings"))
                  (binder-preorder node-index (get data "body"))))
      [])))

(defn- verify-binding-scope! [core]
  (let [nodes (get core "nodes")
        node-index (into {} (map (juxt #(get % "id") clojure.core/identity) nodes))
        binders (get core "bindings")
        _ (require! (and (vector? binders) (table-ids? "b" binders)
                         (<= 3 (count binders))) :binding-table {})
        binder-index (into {} (map (juxt #(get % "id") clojure.core/identity) binders))
        constants (into {} (map (juxt #(get % "id") clojure.core/identity)
                                (get core "constants")))
        root (get-in core ["functions" 0 "cases" 0 "body"])]
    (doseq [[i binder] (map-indexed vector binders)]
      (closed-keys! binder #{"id" "lifetime" "mode" "role" "site" "type"} :binding)
      (require! (and (= "l0" (get binder "lifetime"))
                     (= "copy" (get binder "mode"))
                     (contains? #{"Bool" "I64"} (get binder "type")))
                :binding-facts {:id (get binder "id")})
      (if (< i 3)
        (require! (= ["param" "r0" (nth ["Bool" "I64" "I64"] i)]
                     [(get binder "role") (get binder "site") (get binder "type")])
                  :parameter-binding {:id (get binder "id")})
        (require! (and (= "let" (get binder "role"))
                       (= "let" (get-in node-index [(get binder "site") "tag"])))
                  :let-binding-site {:id (get binder "id")})))
    (let [let-binders (binder-preorder node-index root)]
      (require! (= (mapv #(get % "id") (drop 3 binders)) let-binders)
                :binding-table-closure {:definitions let-binders}))
    (letfn [(visit [site scope]
              (let [node (get node-index site)
                    tag (get node "tag")
                    type (get node "type")
                    data (get node "data")]
                (case tag
                  "literal"
                  (let [constant (get constants (get data "constant"))]
                    (require! (= type (get constant "type")) :literal-type {:site site})
                    type)
                  "local"
                  (let [binder-id (get data "binding")
                        binder (get binder-index binder-id)]
                    (require! (and binder (contains? scope binder-id)
                                   (= type (get binder "type")))
                              :local-scope {:site site :binding binder-id})
                    type)
                  "if"
                  (let [test-type (visit (get data "test") scope)
                        then-type (visit (get data "then") scope)
                        else-type (visit (get data "else") scope)]
                    (require! (= ["Bool" type type] [test-type then-type else-type])
                              :conditional-types {:site site})
                    type)
                  "let"
                  (let [scope-after
                        (loop [remaining (get data "bindings") current scope]
                          (if (seq remaining)
                            (let [{binder-id "binder" init-id "init"} (first remaining)
                                  binder (get binder-index binder-id)
                                  init-type (visit init-id current)]
                              (require! (and binder
                                             (= site (get binder "site"))
                                             (= "let" (get binder "role"))
                                             (= init-type (get binder "type"))
                                             (not (contains? current binder-id)))
                                        :let-scope {:site site :binding binder-id})
                              (recur (next remaining) (conj current binder-id)))
                            current))
                        body-type (visit (get data "body") scope-after)]
                    (require! (= type body-type) :let-result-type {:site site})
                    type)
                  (reject! :unsupported-verified-node {:site site :tag tag}))))]
      (require! (= "I64" (visit root #{"b0" "b1" "b2"}))
                :root-type {:root root}))
    true))

(defn- verify-static-core! [core]
  (let [sig (signature ["Bool" "I64" "I64"] "I64")
        root (get-in core ["functions" 0 "cases" 0 "body"])
        tags (->> (get core "nodes") (map #(get % "tag")) distinct sort vec)
        expected
        {"edition" "uniform.foundation.0"
         "rules" rules
         "registry" {"name" "uniform.operations" "revision" "0.2.0"
                     "digest" registry-digest}
         "languageProfile" language-profile
         "fragment" fragment
         "dependencies" []
         "modules" [{"declarations" ["d0"]
                     "exports" [{"declaration" "d0" "name" export-name}]
                     "id" "m0" "imports" [] "name" module-name
                     "package" "convergence" "phase" "run" "version" "0.1.0"}]
         "declarations" [{"function" "f0" "id" "d0" "module" "m0"
                          "name" export-name "tag" "function"}]
         "entries" [{"case" "0" "declaration" "d0" "id" "e0"
                     "initialization" [] "lifetime" "stateless"
                     "services" [] "signature" sig}]
         "functions" [{"captures" []
                       "cases" [{"body" root "params" ["b0" "b1" "b2"]
                                 "signature" sig "target" "r0"}]
                       "id" "f0" "module" "m0" "self" nil "type" "F0"}]
         "globals" []
         "initializers" []
         "types" [{"args" [] "id" "Bool" "kind" "builtin"
                   "owner" "uniform.core" "signatures" [] "variants" []}
                  {"args" [] "id" "F0" "kind" "function" "owner" "structural"
                   "signatures" [sig] "variants" []}
                  {"args" [] "id" "I64" "kind" "builtin"
                   "owner" "uniform.core" "signatures" [] "variants" []}]
         "patterns" []
         "dispatch" []
         "rights" []
         "lifetimes" [{"id" "l0" "owner" "f0" "parent" nil "scope" "activation"}]
         "flows" [{"id" "w0" "uses" [] "edges" []}]
         "checks" []}]
    (require! (and (= tags (get core "requiredFeatures"))
                   (every? (fn [[field value]] (= value (get core field))) expected))
              :core-contract {:expected expected
                              :actual (select-keys core (keys expected))
                              :requiredFeatures (get core "requiredFeatures")}))
  true)

(defn- verify-evidence! [core evidence]
  (let [nodes (get core "nodes")
        expected-derivations
        (mapv (fn [node]
                {"obligations" obligations
                 "rule" (str "Core." (get node "tag"))
                 "site" (get node "id") "uses" []}) nodes)
        stages ["C2" "C3" "C4" "C5" "C6" "C7" "C8" "C9" "C10" "export"]
        expected-passes
        (mapv (fn [index stage]
                (pass-record stage (when (pos? index) (nth stages (dec index)))))
              (range) stages)]
    (require! (and (= expected-derivations (get evidence "derivations"))
                   (= expected-passes (get evidence "passes"))
                   (= [] (get evidence "proofs"))
                   (nil? (get evidence "seal"))
                   (nil? (get evidence "toolchain"))
                   (= "design" (get evidence "trust")))
              :evidence-contract {}))
  true)

(defn- verify-provenance! [core provenance]
  (let [sources (get provenance "sources")
        _ (require! (and (vector? sources) (= 1 (count sources))) :source-count {})
        source (first sources)
        source-size-text (get source "bytes")
        source-size (parse-natural! source-size-text :source-size "source.bytes")
        origins (get provenance "origins")
        binders (get core "bindings")
        nodes (get core "nodes")
        expected-sites (vec (concat ["m0" "d0" "f0"]
                                    (map #(get % "id") binders)
                                    (map #(get % "id") nodes)))
        expected-origin-ids (mapv #(canonical-index "o" %) (range (count expected-sites)))]
    (closed-keys! source #{"bytes" "digest" "id" "module" "path" "phase"} :source)
    (require! (and (= "s0" (get source "id")) (= "m0" (get source "module"))
                   (= source-path (get source "path")) (= "run" (get source "phase"))
                   (uc01/digest-string? (get source "digest"))
                   (re-matches #"(?:0|[1-9][0-9]*)" source-size-text))
              :source-record {})
    (require! (and (nil? (get provenance "debug"))
                   (vector? origins)
                   (= expected-sites (mapv #(get % "site") origins))
                   (= expected-origin-ids (mapv #(get % "id") origins)))
              :origin-order {})
    (doseq [[index origin] (map-indexed vector origins)]
      (closed-keys! origin #{"end" "id" "introducedBy" "kind" "parent"
                             "site" "source" "spelling" "start"} :origin)
      (let [start-text (get origin "start")
            end-text (get origin "end")
            start (parse-natural! start-text :origin-span "origin.start")
            end (parse-natural! end-text :origin-span "origin.end")
            binder-origin? (<= 3 index (+ 2 (count binders)))
            normalized? (<= 1 index 2)]
        (require! (and (= "s0" (get origin "source"))
                       (nil? (get origin "parent"))
                       (= (if normalized? "normalized" "authored") (get origin "kind"))
                       (< start end) (<= end source-size)
                       (= (when normalized? "entry-wrapper.0") (get origin "introducedBy"))
                       (if binder-origin? (and (string? (get origin "spelling"))
                                               (not (str/blank? (get origin "spelling"))))
                           (nil? (get origin "spelling"))))
                  :origin-facts {:id (get origin "id")})))
    (let [module-origin (first origins)]
      (require! (and (= "0" (get module-origin "start"))
                     (= source-size-text (get module-origin "end")))
                :source-span-bounds {}))
    (let [origin-index (into {} (map (juxt #(get % "site") clojure.core/identity) origins))
          body (get-in core ["functions" 0 "cases" 0 "body"])
          span-of (fn [site]
                    (let [origin (get origin-index site)]
                      [(parse-natural! (get origin "start") :origin-span "origin.start")
                       (parse-natural! (get origin "end") :origin-span "origin.end")]))
          contains-span? (fn [[parent-start parent-end] [child-start child-end]]
                           (and (<= parent-start child-start) (<= child-end parent-end)))]
      (require! (contains-span? (span-of "f0") (span-of body))
                :origin-containment {:site "f0" :child body})
      (doseq [binder binders]
        (let [owner (if (= "param" (get binder "role"))
                      "f0" (get binder "site"))]
          (require! (contains-span? (span-of owner) (span-of (get binder "id")))
                    :origin-containment {:binder (get binder "id") :owner owner})))
      (doseq [node nodes]
        (let [site (get node "id")
              parent-span (span-of site)]
          (doseq [child (all-references node)]
            (require! (contains-span? parent-span (span-of child))
                      :origin-containment {:site site :child child}))))))
  true)

(defn verify-package
  "Check producer-side consistency for a proposed unsigned package.

   This validates closed schema facts for this fragment, graph and binding
   closure, evidence-to-site correspondence, origins' numeric bounds, and all
   recomputed identities and links. It has no source bytes, so it cannot verify
   that an origin span names the claimed source token or that producer facts
   correspond to source and C6-C10 output. Authentic export must be preceded by
   fresh source replay and producer checks. Raw UC01 decoding and independent
   consumer validation belong to the S02/S03 import path. Nothing here grants
   execution authority or proves compiler correctness."
  [{:keys [package bytes digest request-ids] :as result}]
  (require! (and (map? result)
                 (instance? (class (byte-array 0)) bytes)
                 (uc01/digest-string? digest)
                 (vector? request-ids)
                 (= 2 (count request-ids))
                 (every? uc01/digest-string? request-ids))
            :verification-input {})
  (closed-keys! package expected-root-keys :package)
  (require! (= ["uniform.checked-core" "0.1.0" "proposal"]
               [(get package "kind") (get package "schema") (get package "status")])
            :package-version {:kind (get package "kind") :schema (get package "schema")
                              :status (get package "status")})
  (let [core (get package "core")
        provenance (get package "provenance")
        evidence (get package "evidence")
        requests (get package "requests")
        integrity (get package "integrity")]
    (closed-keys! core expected-core-keys :core)
    (closed-keys! provenance #{"debug" "origins" "policy" "sources"} :provenance)
    (closed-keys! evidence #{"coreId" "derivations" "passes" "proofs" "seal"
                             "sourceId" "toolchain" "trust"} :evidence)
    (closed-keys! integrity #{"coreId" "evidenceId" "provenanceId" "sourceId"} :integrity)
    (verify-node-table! core)
    (verify-static-core! core)
    (verify-binding-scope! core)
    (verify-provenance! core provenance)
    (verify-evidence! core evidence)
    ;; Do not count non-vectors when constructing a refusal. A Boolean, for
    ;; example, would throw UnsupportedOperationException before U02 can report it.
    (require! (vector? requests) :request-count
              {:expected :vector})
    (require! (= 2 (count requests)) :request-count {:count (count requests)})
    (doseq [request requests]
      (closed-keys! request
                    #{"audience" "authority" "coreId" "entry" "evidenceId" "generation"
                      "grants" "lock" "nonce" "profile" "provenanceId" "seal" "sourceId"
                      "target"}
                    :request))
    (require! (= [["js-ts" "js.checked.0" "fixture.js-ts"]
                  ["silicon-i64" "silicon.inet-i64-uma64.0" "fixture.silicon-i64"]]
                 (mapv (juxt #(get % "target") #(get % "profile") #(get % "nonce")) requests))
              :request-order {:requests requests})
    (require! (= (source-policy ["js-ts" "silicon-i64"])
                 (get provenance "policy"))
              :source-policy {})
    (let [core-id (uc01/identity "core" core)
          source-id (uc01/identity "source"
                                   {"sources" (get provenance "sources")
                                    "policy" (get provenance "policy")})
          provenance-id (uc01/identity "provenance" provenance)
          evidence-id (uc01/identity "evidence" evidence)
          computed-requests (mapv #(uc01/identity "request" %) requests)
          computed-bytes (uc01/canonical-bytes package)]
      (require! (and (= core-id (get integrity "coreId"))
                     (= evidence-id (get integrity "evidenceId"))
                     (= provenance-id (get integrity "provenanceId"))
                     (= source-id (get integrity "sourceId")))
                :integrity-mismatch {:computed [core-id evidence-id provenance-id source-id]
                                     :stored integrity})
      (require! (= [core-id source-id] [(get evidence "coreId") (get evidence "sourceId")])
                :evidence-identity {:core core-id :source source-id})
      (require! (every? #(= [core-id source-id provenance-id evidence-id]
                            [(get % "coreId") (get % "sourceId")
                             (get % "provenanceId") (get % "evidenceId")]) requests)
                :request-links {:requests requests})
      (require! (every? #(and (= "design-study" (get % "audience"))
                              (= "review-only" (get % "authority"))
                              (= "e0" (get % "entry"))
                              (= "0" (get % "generation"))
                              (= [] (get % "grants"))
                              (nil? (get % "lock")) (nil? (get % "seal"))) requests)
                :request-authority {:requests requests})
      (require! (= computed-requests request-ids) :request-identities
                {:computed computed-requests :stored request-ids})
      (require! (java.util.Arrays/equals ^bytes computed-bytes ^bytes bytes)
                :encoding-mismatch {})
      (require! (= (uc01/sha256 computed-bytes) digest) :file-digest
                {:computed (uc01/sha256 computed-bytes) :stored digest})
      (let [nodes (get core "nodes")
            node-index (into {} (map (juxt #(get % "id") clojure.core/identity) nodes))
            root (get-in core ["functions" 0 "cases" 0 "body"])
            reached
            (loop [todo [root] seen #{}]
              (if-let [site (peek todo)]
                (if (contains? seen site)
                  (recur (pop todo) seen)
                  (if-let [node (get node-index site)]
                    (recur (into (pop todo) (all-references node)) (conj seen site))
                    (reject! :dangling-node {:site site})))
                seen))]
        (require! (and (vector? nodes) (seq nodes)
                       (= (count nodes) (count node-index))
                       (= (set (map #(get % "id") nodes)) reached))
                  :node-closure {:nodes (count nodes) :reachable (count reached)})
        true))))

(def ^:private entry-target-profiles
  {"js-ts" "js.checked.0"
   "silicon-i64" "silicon.inet-i64-uma64.0"})

(defn- reject-entry! [code data]
  (throw (ex-info (str "Checked Core entry " (name code))
                  (assoc data :id (str "U04-" (str/upper-case (name code)))))))

(defn- require-entry! [condition code data]
  (when-not condition (reject-entry! code data)))

(def ^:private entry-request-keys
  #{:module :export :entry :target :profile :parameter-types :result-type})

(defn- checked-entry-request! [request]
  (require-entry! (and (map? request) (nil? (meta request))
                       (= entry-request-keys (set (keys request)))
                       (every? keyword? (keys request)))
                  :request-shape {})
  (require-entry! (every? #(string? (get request %))
                          [:module :export :entry :target :profile :result-type])
                  :request-string-fields {})
  (require-entry! (and (vector? (:parameter-types request))
                       (nil? (meta (:parameter-types request)))
                       (every? string? (:parameter-types request)))
                  :parameter-types-shape {})
  (require-entry! (= (get entry-target-profiles (:target request)) (:profile request))
                  :target-profile {})
  (require-entry! (= ["Bool" "I64" "I64"] (:parameter-types request))
                  :parameter-types {})
  (require-entry! (= "I64" (:result-type request))
                  :result-type {})
  request)

(defn- one-entry-match! [rows predicate code data]
  (let [matches (filterv predicate rows)]
    (require-entry! (= 1 (count matches)) code (assoc data :matches (count matches)))
    (first matches)))

(defn- selected-entry-graph! [package request]
  (let [core (get package "core")
        module (one-entry-match! (get core "modules")
                                 #(= (:module request) (get % "name"))
                                 :module-selection {})
        export (one-entry-match! (get module "exports")
                                 #(= (:export request) (get % "name"))
                                 :export-selection {})
        declaration-id (get export "declaration")
        declaration (one-entry-match! (get core "declarations")
                                      #(= declaration-id (get % "id"))
                                      :declaration-selection {})
        entry (one-entry-match! (get core "entries")
                                #(= (:entry request) (get % "id"))
                                :entry-selection {})
        function-id (get declaration "function")
        function (one-entry-match! (get core "functions")
                                   #(= function-id (get % "id"))
                                   :function-selection {})
        case-ordinal (parse-natural! (get entry "case") :entry-case "entry.case")
        cases (get function "cases")
        _ (require-entry! (and (vector? cases) (< case-ordinal (count cases)))
                          :case-selection {})
        selected-case (nth cases (int case-ordinal))
        signature (get entry "signature")
        function-type (one-entry-match! (get core "types")
                                        #(= (get function "type") (get % "id"))
                                        :function-type {})
        nodes (get core "nodes")
        binders (get core "bindings")
        binder-index (into {} (map (juxt #(get % "id") clojure.core/identity) binders))
        node-rows (mapv (fn [node]
                          (cond-> {:site (get node "id")
                                   :tag (get node "tag")
                                   :type (get node "type")
                                   :references (all-references node)}
                            (= "local" (get node "tag"))
                            (assoc :binding (get-in node ["data" "binding"]))
                            (= "let" (get node "tag"))
                            (assoc :definitions
                                   (mapv (fn [binding]
                                           {:binding (get binding "binder")
                                            :initializer (get binding "init")})
                                         (get-in node ["data" "bindings"])))
                            (= "literal" (get node "tag"))
                            (assoc :constant (get-in node ["data" "constant"]))))
                        nodes)
        reads (mapv (fn [node]
                      {:site (get node "id")
                       :binding (get-in node ["data" "binding"])
                       :type (get node "type")})
                    (filter #(= "local" (get % "tag")) nodes))
        bindings (mapv (fn [binding]
                         {:id (get binding "id") :role (get binding "role")
                          :site (get binding "site") :type (get binding "type")
                          :mode (get binding "mode") :lifetime (get binding "lifetime")})
                       binders)
        parameters (mapv (fn [ordinal binder-id]
                           (let [binding (get binder-index binder-id)]
                             {:ordinal ordinal :binding binder-id
                              :site (get binding "site")
                              :type (get binding "type")}))
                         (range) (get selected-case "params"))
        target-request (one-entry-match! (get package "requests")
                                         #(= (:target request) (get % "target"))
                                         :target-selection {})]
    (require-entry! (= (:export request) (get declaration "name"))
                    :export-declaration-name {})
    (require-entry! (= (get module "id") (get declaration "module") (get function "module"))
                    :module-ownership {})
    (require-entry! (= declaration-id (get entry "declaration"))
                    :entry-declaration {})
    (require-entry! (= signature (get selected-case "signature")
                       (first (get function-type "signatures")))
                    :signature-link {})
    (require-entry! (= (:parameter-types request) (get signature "params")
                       (mapv :type parameters))
                    :parameter-order {})
    (require-entry! (= (:result-type request) (get signature "result"))
                    :result-type {})
    (require-entry! (= (:entry request) (get target-request "entry"))
                    :request-entry {})
    (require-entry! (= (:profile request) (get target-request "profile"))
                    :request-profile {})
    {:module-id (get module "id") :entry-id (:entry request)
     :declaration-id declaration-id :function-id function-id
     :case-id (get selected-case "target")
     :request-id (uc01/identity "request" target-request)
     :core-id (get-in package ["integrity" "coreId"])
     :parameters parameters :result-type (:result-type request)
     :bindings bindings
     :graph {:root (get selected-case "body") :sites node-rows :reads reads}}))

(defn- validate-entry-request* [package-bytes package request require-bytes?]
  (checked-entry-request! request)
  (require-entry! (and (map? package) (nil? (meta package))
                       (vector? (get package "requests")))
                  :package-shape {})
  (let [canonical (uc01/canonical-bytes package)
        _ (when require-bytes?
            (require-entry! (and (instance? (class (byte-array 0)) package-bytes)
                                 (java.util.Arrays/equals ^bytes canonical ^bytes package-bytes))
                            :package-bytes {}))
        requests (get package "requests")
        checked {:package package :bytes canonical :digest (uc01/sha256 canonical)
                 :request-ids (mapv #(uc01/identity "request" %) requests)}]
    (verify-package checked)
    (assoc (selected-entry-graph! package request)
           :status :validated :target (:target request) :profile (:profile request)
           :package-digest (uc01/sha256 canonical) :authority :none)))

(defn validate-entry-request
  "Validate an explicit scalar entry request against one decoded Checked Core
   package. No producer receipt is accepted or consulted. The two-argument
   form re-encodes the decoded value canonically; the three-argument form also
   requires the exact supplied package bytes to equal that encoding. Both forms
   return only a reconstructed selection and binding graph. They grant no
   execution permission and do not connect the package to source bytes or
   prove the compiler's source-preservation claim."
  ([package request]
   (validate-entry-request* nil package request false))
  ([package-bytes package request]
   (validate-entry-request* package-bytes package request true)))
