(ns uniform.self-hosting.stage2-module-literal-map-key-test
  (:require [clojure.java.io :as io] [clojure.string :as str] [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap] [uniform.self-hosting.stage2-module-map-call-test]))

;; L1 literal kinds, L2 source evaluation and L3 original references.
;; Temporary seed only; no checked Uniform Map, whole-W5 or authority claim.
(defn- path [relative]
  (loop [root (.getParentFile (io/file (.toURI (io/resource "uniform/self_hosting/stage2_module_literal_map_key_test.clj"))))]
    (if (.isFile (io/file root "deps.edn")) (.getPath (io/file root relative)) (recur (.getParentFile root)))))
(defn- fixture [family name extension]
  (path (str "bootstrap/clojure/fixtures/self-hosting/sh-08/" family "/module-literal-map-key-" name extension)))
(defn- diagnostic [f] (try (f) nil (catch clojure.lang.ExceptionInfo e (ex-data e))))
(def ^:private records-path
  [:artifact :sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact :c2-reader-artifact :form-tree])
(defn- source [body keys]
  ;; Supplied records only: fill the real C2 String kind absent in old helper.
  (update-in ((ns-resolve 'uniform.self-hosting.stage2-module-map-call-test 'supplied-source) body keys)
             records-path #(mapv (fn [record] (if (string? (:value record)) (assoc record :kind :string) record)) %)))
(defn- ordered-map [value ordered-keys]
  ((ns-resolve 'uniform.self-hosting.stage2-module-map-call-test 'ordered-map) value ordered-keys))
(defn- change-map-child-value [input map-index child-index value]
  (let [map-record (get-in input (conj records-path map-index))
        child-id (get-in input (conj records-path child-index :form-id))
        ordinal (first (keep-indexed #(when (= child-id %2) %1) (:children map-record)))]
    (-> input
        (assoc-in (conj records-path child-index :value) value)
        (assoc-in (conj records-path map-index :ordered-occurrences ordinal :value) value))))
(defn- definition [source]
  (merge (get-in source [:functions 'main]) {:source-path (:source-path source)
          :p15-s23-stage2-map-order (bootstrap/p15-s23-stage2-module-map-order source)}))
(def ^:private current-reader-invocation
  (let [reader (path "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
        syntax (path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")]
    {:reader-source-path (.getCanonicalPath (io/file reader))
     :authenticated-envelope-options {:source :development-current}
     :syntax-source-selection
     {:schema :uniform/sh04-development-syntax-selection-v1
      :source-path (.getCanonicalPath (io/file syntax))}
     :macro-source-mode :development-current}))

(deftest stage2-module-literal-map-key-uform-fixtures
  (doseq [[family name] [["modules" "root"] ["modules" "leaf"] ["rejected" "private"]]]
    (let [path (fixture family name ".uform") text (slurp path)]
      (is (seq text))
      (is (seq (bootstrap/read-forms path text)))))
  (let [original (path "bootstrap/uniform/src/uniform/self_hosting/w5_trust_provenance_verifier.uform")
        subject (fixture "modules" "leaf" ".uform")
        select (fn [file name] (filterv #(and (seq? %) (= name (second %))) (bootstrap/read-forms file (slurp file))))]
    (doseq [name '[w5-trust-diagnostic-ids w5-trust-provenance-diagnostic-catalog]]
      (is (= 1 (count (select original name)) (count (select subject name))))
      (is (= (select original name) (select subject name))))))

(deftest stage2-module-literal-map-key-reference-development-kernel
  (let [strings ["z" "b" "y" "a" "x" ":tag" "\uD83D\uDE00" "\uD83D\uDE01" "d"]
        families [strings (conj strings :tag)]]
    (doseq [keys families
            :let [pairs (mapv #(vector % (list 'leaf/identity (list 'do (list 'println "value") 'local))) keys)
                  ;; Default sorted-map is valid only for the String-only family.
                  raw-maps (cond-> [(into {} pairs) (apply array-map (mapcat identity pairs))]
                             (every? string? keys) (conj (into (sorted-map) pairs)))
                  maps (mapv #(ordered-map % keys) raw-maps)]
            seed maps actual maps]
      (let [body (list 'let ['local :local] seed) input (source body keys)
            [caller syntax] ((ns-resolve 'uniform.self-hosting.stage2-module-map-call-test 'reference-input)
                             input (list 'let ['local :local] actual))
            sites (bootstrap/p15-s23-stage2-module-call-sites (definition input))
            index (bootstrap/p15-s23-stage2-module-map-reference-index caller syntax (definition input))
            refs (filterv #(= 'leaf/identity (:symbol %)) (get-in caller [:request :references]))
            by-key (zipmap keys refs) slots (zipmap keys (range))]
        (is (= (into {} (map (fn [key] [[0 2 (inc (* 2 (get slots key)))] (get by-key key)])) keys) index))
        (is (= (mapv #(vector 0 2 (inc (* 2 (get slots %)))) keys) (mapv :path sites)))
        (is (= (mapv by-key keys) (mapv #(get index (:path %)) sites)))
        (is (= (count keys) (count index) (count (set (map :syntax-id (vals index))))))))
    (let [keys [":tag" :tag "\uD83D\uDE00" "\uD83D\uDE01"]
          value (ordered-map {":tag" :string :tag :keyword "\uD83D\uDE00" :smile "\uD83D\uDE01" :beam} keys)
          input (source value keys)
          order (:p15-s23-stage2-map-order (definition input)) row (get order ['main [0]])]
      (is (= [":tag" :tag "\uD83D\uDE00" "\uD83D\uDE01"] (mapv #(get (:host-keys row) %) (:entry-order row))))
      (is (= 4 (count (:host-keys row)))))
    (let [keys ['entry 'choice]
          body (list 'let ['entry :entry 'choice :choice]
                     (ordered-map {'entry (list 'leaf/identity :a)
                                   'choice (list 'leaf/identity :b)} keys))
          input (source body keys)
          [caller syntax] ((ns-resolve 'uniform.self-hosting.stage2-module-map-call-test 'reference-input)
                           input body)
          index (bootstrap/p15-s23-stage2-module-map-reference-index caller syntax (definition input))]
      ;; Dynamic Symbol keys remain source-bijected when an imported call is
      ;; nested in the map; key classes are not silently treated as literals.
      (is (= 2 (count index)))
      (is (= 2 (count (filter #(= 'leaf/identity (:symbol %))
                              (get-in caller [:request :references]))))))))
  (let [key '(get token :value-id)
        body (ordered-map {key (list 'leaf/identity :value)} [key])
        input (source body [key])
        [caller syntax] ((ns-resolve 'uniform.self-hosting.stage2-module-map-call-test 'reference-input)
                         input body)
        index (bootstrap/p15-s23-stage2-module-map-reference-index caller syntax (definition input))]
    ;; Expression keys retain the imported-reference census and source path;
    ;; the ordinary get call is not evaluated while indexing the map.
    (is (= [[0 1]] (vec (keys index))))
    (is (= 'leaf/identity (:symbol (get index [0 1])))))

(deftest stage2-module-literal-map-key-rejections-development-kernel
  (let [input (source {"a" :first "b" :second :tag :keyword} ["a" "b" :tag])
        records (get-in input records-path)
        key-index (fn [value] (first (keep-indexed #(when (and (= value (:value %2))
                                                            (contains? #{:string :keyword} (:kind %2))) %1) records)))
        map-index (first (keep-indexed #(when (= :map (:kind %2)) %1) records))
        children (:children (get records map-index))]
    (doseq [[label changed]
            [[:string-kind (assoc-in input (conj records-path (key-index "a") :kind) :keyword)]
             [:keyword-kind (assoc-in input (conj records-path (key-index :tag) :kind) :string)]
             [:scalar-class (assoc-in input (conj records-path (key-index "a") :value) :a)]
             [:missing-child (assoc-in input (conj records-path map-index :children 0) :missing)]
             [:duplicate-child (assoc-in input (conj records-path map-index :children 2) (first children))]
             ;; Supplied decoded rows only, not an actual fresh C2 escape read.
             [:decoded-equivalent (-> input
                                      (assoc-in (conj records-path (key-index "b") :value) "a")
                                      (assoc-in (conj records-path (key-index "b") :raw) "\"\\u0061\""))]]]
      (is (= "BOOT2006" (:id (diagnostic #(definition changed)))) label))
    (is (= :map-source-distinct-literal-key-bijection
           (get-in (diagnostic #(definition (change-map-child-value input map-index (key-index "b") "a"))) [:facts :reason]))))
  (doseq [key [0 [:key] {:key :value} '(let [computed "computed"] computed)]]
    (is (= :map-source-distinct-literal-key-bijection
           (get-in (diagnostic #(definition (source {key :value} []))) [:facts :reason]))))
  (let [keys ['entry 'choice 'other 'join]
        value {'entry ['entry] 'choice ['entry 'choice]
               'other ['other] 'join ['entry 'choice 'join]}
        input (source value keys)
        row (get (:p15-s23-stage2-map-order (definition input)) ['main [0]])
        map-index (first (keep-indexed #(when (= :map (:kind %2)) %1) (get-in input records-path)))
        symbol-index (first (keep-indexed #(when (= 'entry (:value %2)) %1)
                                          (get-in input records-path)))]
    (is (= keys (mapv #(get (:host-keys row) %) (:entry-order row))))
    (is (= keys (:host-keys row)))
    (is (= :map-source-distinct-literal-key-bijection
           (get-in (diagnostic #(definition
                                 (change-map-child-value input map-index symbol-index 'other)))
                   [:facts :reason]))))
  (doseq [body ['#{ {"key" (leaf/identity :blocked)} } '(fn [] {"key" (leaf/identity :blocked)})]]
    (is (= :unsupported-nested-module-call
           (get-in (diagnostic #(bootstrap/p15-s23-stage2-module-call-sites (definition (source body ["key"])))) [:facts :reason]))))
  (let [quoted '(quote {0 (leaf/hidden :data) "key" :inert}) input (source quoted [])]
    (is (= {} (:p15-s23-stage2-map-order (definition input))))
    (is (= [] (bootstrap/p15-s23-stage2-module-call-sites (definition input)))))
  (let [key '(get token :value-id)
        input (source {key :value} [key])
        records (get-in input records-path)
        key-index (first (keep-indexed #(when (= key (:value %2)) %1) records))
        value-id-index (first (keep-indexed #(when (= :value-id (:value %2)) %1) records))
        key-record (get records key-index)
        module (assoc (definition input)
                      :p15-s23-sh07-callsite-path [0]
                      :p15-s23-sh07-enclosing-function 'main)
        emitter {:collection-rules {:map {:op :map-literal}}
                 :call-rules {:builtin-functions #{'get} :builtin-op :builtin-call}
                 :special-form-rules {}}
        compiled (bootstrap/p15-s23-stage2-seed-compile-collection emitter module #{'token} {key :value})
        changed-operator (assoc-in input (conj records-path key-index :value)
                                    '(different token :value-id))
        changed-operand (assoc-in input (conj records-path value-id-index :value) :other)
        changed-kind (assoc-in input (conj records-path key-index :kind) :vector)
        missing-child (assoc-in input (conj records-path key-index :children) [])
        duplicate-child (assoc-in input (conj records-path key-index :children)
                                  [(first (:children key-record)) (first (:children key-record))])]
    ;; Structural authentication remains required after admitting ordinary
    ;; expression-shaped keys; changing operator, operand, native kind, or
    ;; child links remains a stable BOOT2006 rejection.
    (is (= [key] (:host-keys (get (:p15-s23-stage2-map-order (definition input)) ['main [0]]))))
    (is (= {:op :builtin-call :function 'get
            :args [{:op :local :name 'token}
                   {:op :literal :value :value-id}]}
           (get-in compiled [:entries 0 :key])))
    (doseq [changed [changed-operator changed-operand changed-kind missing-child duplicate-child]]
      (is (= "BOOT2006" (:id (diagnostic #(definition changed)))))))

  (doseq [[value keys expected] [[{"a" '(recur) "z" '(throw)} ["z" "a"] "L2-THROW-ILLEGAL"]
                                [{"a" '(throw) "z" '(recur)} ["z" "a"] "L2-RECUR-TARGET"]]]
    (let [body (list 'do value '(loop [x] x)) d (definition (source body keys))
          original (diagnostic #(bootstrap/p15-s23-stage2-seed-validate-tail-body! d [body] 0 true))]
      (is (= expected (:id original)))
      (is (= original (diagnostic #(bootstrap/p15-s23-stage2-module-call-sites d)))))))

(deftest stage2-module-expression-map-key-current-c11-fragment
  ;; Focused genuine current Reader/C5/Syntax route for the exact C11 key
  ;; shape; this is not the complete C11 dependency build or SH17 acceptance.
  (let [text (str "(ns example.expression-map (:profile :meta) (:target :jvm)"
                  " (:exports [main]) (:effects #{:memory/allocate})"
                  " (:capabilities #{}) (:safety :safe))\n"
                  "(defn main [token] {(get token :value-id) token})\n")
        inputs {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
        temporary (java.io.File/createTempFile "uniform-expression-map-" ".uform")]
    (try
      (spit temporary text)
      (let [source-path (.getCanonicalPath temporary)
            artifact (bootstrap/compiler-c5-resolution-source-artifact
                      source-path text inputs (:reader-source-path current-reader-invocation)
                      current-reader-invocation)
            selected (bootstrap/p15-s23-stage2-module-source artifact current-reader-invocation)
            key '(get token :value-id)
            row (get-in selected [:map-order ['main [0]]])]
        (is (= :accepted (:status artifact)))
        (is (= [key] (:host-keys row)))
        (is (= [0] (:entry-order row)))
        (is (some #(= key (:value %)) (get-in artifact [:sh05-macro-artifact
                                                         :uniform-macro-boundary
                                                         :authenticated-sh04-artifact
                                                         :c2-reader-artifact
                                                         :form-tree]))))
      (finally
        (.delete temporary)))))

(deftest stage2-module-literal-map-key-seed-handoff-development-kernel
  ;; Genuine tiny C5 -> original fresh module-source -> original raw compiler.
  ;; This is the context handoff control, not public bundle/runtime evidence.
  (let [text (str "(ns example.literal-map-handoff (:profile :meta) (:target :jvm)"
                  " (:exports [main]) (:effects #{:memory/allocate}) (:capabilities #{}) (:safety :safe))\n"
                  "(defn main [] {:artifact :fixture :schema-version 1 :diagnostics [] :remediation {\"key\" :value}})\n")
        ;; Current C4 authenticates bytes against the source path, so the
        ;; synthetic handoff source gets its own real temporary path.
        temporary (java.io.File/createTempFile "uniform-literal-map-handoff-" ".uform")]
    (try
      (spit temporary text)
      (let [p (.getCanonicalPath temporary)
            artifact (bootstrap/compiler-c5-resolution-source-artifact
                      p text {:artifact :uniform/sh06-module-inputs
                              :schema-version 1 :module-artifacts []}
                      (:reader-source-path current-reader-invocation)
                      current-reader-invocation)
            selected (bootstrap/p15-s23-stage2-module-source artifact current-reader-invocation)
            syntax (first (filter #(and (seq? (:form %)) (= 'main (second (:form %)))) (:syntax selected)))
            actual (nth (nth (:form syntax) 2) 2)
            seed (first (get-in selected [:functions 'main :body]))
            row (get (:map-order selected) ['main [0]])
            emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! p :jvm))
            plan (bootstrap/p15-s23-stage2-compiler-artifact-plan-raw emitter p text {} (:map-order selected))
            compiled (get-in plan [:functions 'main :instructions 0])]
        (is (= :accepted (:status artifact)))
        (is (= (:artifact-id artifact) (:module-id selected)))
        (is (= actual seed))
        (is (not= (mapv first actual) (mapv first seed)))
        (is (= (mapv first seed) (:host-keys row)))
        (is (= [:artifact :schema-version :diagnostics :remediation]
               (mapv #(get-in % [:key :value]) (:entries compiled))))
        (is (= :map-literal (:op compiled)))
        ;; Both host projections must use the authenticated occurrence order.
        ;; A changed entry or a forged ordinal still invalidates the handoff.
        (let [context {:p15-s23-stage2-map-order (:map-order selected)
                       :p15-s23-sh07-enclosing-function 'main}
              entries #(bootstrap/p15-s23-stage2-module-map-entries %1 %2 [0])]
          (is (= (entries context seed) (entries context actual)))
          (is (= [:artifact :schema-version :diagnostics :remediation]
                 (mapv second (entries context actual))))
          (doseq [[ctx form] [[context (assoc actual :artifact :forged)]
                              [(assoc-in context [:p15-s23-stage2-map-order
                                                  ['main [0]] :entry-order] [3 2 1 0])
                               actual]]]
            (is (= :map-source-order-mismatch
                   (get-in (diagnostic #(entries ctx form)) [:facts :reason]))))))
      (finally
        (.delete temporary)))))

(deftest stage2-module-literal-map-key-authenticated-composition
  ;; Five G C5 attempts, genuine no-import leaf bundle and original public gates.
  (let [leaf-path (fixture "modules" "leaf" ".uform") root-path (fixture "modules" "root" ".uform")
        text (slurp root-path) emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! root-path :jvm))
        _ (println :literal-map-phase :leaf-c5)
        leaf (bootstrap/compiler-c5-resolution-source-artifact
              leaf-path (slurp leaf-path) {:artifact :uniform/sh06-module-inputs
                                           :schema-version 1 :module-artifacts []}
              (:reader-source-path current-reader-invocation) current-reader-invocation)
        c5-inputs {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts [leaf]}
        _ (println :literal-map-phase :root-c5)
        caller (bootstrap/compiler-c5-resolution-source-artifact
                root-path text c5-inputs (:reader-source-path current-reader-invocation)
                current-reader-invocation)
        _ (println :literal-map-phase :leaf-bundle)
        leaf-bundle (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter leaf-path (slurp leaf-path)
                     {:caller-resolution-artifact leaf :dependency-plans []}
                     current-reader-invocation)
        independent (:plan (first (:modules leaf-bundle)))
        inputs {:caller-resolution-artifact caller :dependency-plans [independent]}
        _ (println :literal-map-phase :root-bundle)
        bundle (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter root-path text inputs
                current-reader-invocation)
        root (first (filter #(= (:root-module-id bundle) (:module-id %)) (:modules bundle))) routes (:routes bundle)
        refs (into {} (map (juxt :syntax-id identity))
                   (get-in caller [:uniform-resolution-boundary :authenticated-resolution-request :references]))]
    (is (= :accepted (:status leaf) (:status caller)))
    (is (= :development-unadmitted (get-in bundle [:boundary :revision-status])))
    (is (= :not-checked (get-in bundle [:boundary :effects])))
    (is (= [] (:routes leaf-bundle)))
    (is (= independent (:plan (first (remove #(= (:root-module-id bundle) (:module-id %)) (:modules bundle))))))
    (is (= #{'main} (set (map :name (:exports root)))))
    (is (= (str "sha256:" (bootstrap/sha256-hex text)) (get-in root [:plan :source :sha256])))
    (is (= 12 (count routes) (count (set (map :reference-syntax-id routes)))))
    (doseq [route routes]
      (is (= (:symbol route) (:symbol (get refs (:reference-syntax-id route)))))
      (is (= (:artifact-id leaf) (:callee-module-id route) (get-in route [:origin :ordinary-module-artifact-id]))))
    (let [result (atom nil) _ (println :literal-map-phase :runtime)
          output (with-out-str (reset! result
                                       (bootstrap/p15-s23-stage2-module-execute-function
                                        {:engine :literal-map-test} bundle 'main []
                                        current-reader-invocation)))]
      (is (= [:z [:y] :a [:left :right] :string :keyword :smile :beam :escaped :provide-exact-versioned-request
              {:authority :non-authority :clojure-seed-boundary? true :self-hosted? false :release? false :public-authority? false}
              '(leaf/hidden {0 :inert "data" :quoted})] @result))
      (is (= "z\nb\ny\na\nxl\nxr\nstring-tag\nkeyword-tag\nsmile\nbeam\nescaped-d\n" output)))
    (let [changed-route (assoc (first routes) :reference-syntax-id (:reference-syntax-id (second routes)))
          changed-route (assoc changed-route :route-id (bootstrap/reader-canonical-hash
                                                       {:domain :uniform/stage2-module-route-v1 :route (dissoc changed-route :route-id)}))
          changed (assoc-in bundle [:routes 0] changed-route)
          identity (bootstrap/p15-s23-stage2-module-identity emitter (:root-module-id bundle) (:modules bundle) (:routes changed))
          forged (assoc changed :identity-input identity :bundle-id (bootstrap/reader-canonical-hash identity))
          failure (atom nil) output (with-out-str (reset! failure
                                                          (diagnostic #(bootstrap/p15-s23-stage2-module-execute-function
                                                                        {:engine :literal-map-test} forged 'main []
                                                                        current-reader-invocation))))]
      (is (= (:bundle-id forged) (bootstrap/reader-canonical-hash identity)))
      (is (= :module-bundle-reconstruction-mismatch (get-in @failure [:facts :reason])))
      (is (= "" output)))
    (let [bad (fixture "rejected" "private" ".uform")
          failure (diagnostic #(bootstrap/compiler-c5-resolution-source-artifact
                                bad (slurp bad) c5-inputs
                                (:reader-source-path current-reader-invocation)
                                current-reader-invocation))]
      (is (= "C5-PRIVATE" (:id failure)))
      (is (= bad (get-in failure [:source-span :source]))))
    (doseq [[label changed expected]
            [[:arity (-> text
                         (str/replace "(leaf/identity (do (println \"z\") :z))" "(leaf/identity :z :extra)")
                         (str/replace "(leaf/identity (do (println \"escaped-d\") :escaped))" "(leaf/identity :escaped :extra :extra)")) "L2-FUNCTION-ARITY"]
             [:numeric (str/replace-first text "{\"z\" " "{0 ") :map-source-distinct-literal-key-bijection]]]
      (let [_ (println :literal-map-phase label)
            ;; Mutated negative inputs likewise need an authentic source path;
            ;; current C4 must observe the changed bytes there.
            temporary (java.io.File/createTempFile "uniform-literal-map-negative-" ".uform")]
        (try
          (spit temporary changed)
          (let [source-path (.getCanonicalPath temporary)
                artifact (bootstrap/compiler-c5-resolution-source-artifact
                          source-path changed c5-inputs
                          (:reader-source-path current-reader-invocation)
                          current-reader-invocation)
                failure (atom nil)
                output (with-out-str
                         (reset! failure
                                 (diagnostic #(bootstrap/p15-s23-stage2-compiler-artifact-plan
                                               emitter source-path changed
                                               (assoc inputs :caller-resolution-artifact artifact)
                                               current-reader-invocation))))]
            (is (not= text changed))
            (is (= :accepted (:status artifact)))
            (is (= expected (if (= label :arity) (:id @failure) (get-in @failure [:facts :reason]))))
            (is (= "" output))
            (when (= label :arity)
              (is (= [1 2] [(:expected-arity @failure) (:actual-arity @failure)]))
              (is (= source-path (get-in @failure [:source-span :primary :source])))))
          (finally
            (.delete temporary)))))))
