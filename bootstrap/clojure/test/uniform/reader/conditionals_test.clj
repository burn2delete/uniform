(ns uniform.reader.conditionals-test
  "Exercise Uniform selection through the ordered seed and actual syntax,
   collection, macro, resolution and evaluation boundaries."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.macro-expansion.collection :as collection]
            [uniform.macro-expansion.operations :as macro-operations]
            [uniform.reader :as reader]
            [uniform.reader.conditionals :as rc]))

(def ^:private path "examples/reader-conditionals/version.uform")

(defn- jvm [version]
  {:schema-version 1 :registry "uniform.platforms/1" :target :jvm
   :platforms {:jvm version :linux nil :arm64 nil} :locked? true})

(def ^:private js
  {:schema-version 1 :registry "uniform.platforms/1" :target :js-ts
   :platforms {:js-ts nil :node "20.10" :linux nil :x86-64 nil} :locked? true})

(defn- read-at [descriptor source]
  (rc/with-build path [descriptor] :reproducible
    #(rc/read-views! path source)))

(defn- selected [descriptor source]
  (:parsed-values (read-at descriptor source)))

(defn- refusal [descriptor source]
  (try (read-at descriptor source) nil
       (catch clojure.lang.ExceptionInfo error (ex-data error))))

(deftest selected-flat-graph-restores-source-order-for-expansion
  (let [source (str "'#?(:jvm [{:a 3 #?@(:jvm [:b 5 :a 6] :default [])} "
                    "#{:z :a :z}] :js-ts missing)")
        view (read-at (jvm "22") source)
        ;; A flat Uniform product carries IDs, not host-specific sidecars.
        flat (mapv #(dissoc % :ordered-occurrences :expanded-occurrences)
                   (:form-tree view))
        records (bootstrap/c2-reader-artifact-top-level-records
                 (assoc view :top-level-form-ids (:root-form-ids view)
                        :form-tree flat))
        form (:form (first records))
        [m s] (second form)
        entries (reader/ordered-occurrences m)
        members (reader/ordered-occurrences s)]
    (is (= (:parsed-values view) [form]))
    (is (= [:operator :operand] (mapv :role (reader/ordered-occurrences form))))
    (is (= [:a 3 :b 5 :a 6] (mapv :value entries)))
    (is (= [0 0 1 1 2 2] (mapv :pair-ordinal entries)))
    (is (= [:z :a :z] (mapv :value members)))
    (is (apply distinct? (map :form-id members)))
    (is (every? (fn [{:keys [raw span]}]
                  (= raw (subs source (get-in span [:start :char])
                               (get-in span [:end :char]))))
                (concat entries members)))))

(defn- quoted-failure [view]
  (try
    (collection/check-static-duplicates! (:parsed-values view) macro-operations/fail-default!)
    nil
    (catch clojure.lang.ExceptionInfo error (ex-data error))))

(deftest quoted-duplicates-retain-both-active-locations
  (doseq [[kind source] [[:set "'#{#?(:jvm :same :js-ts :left) #?(:jvm :same :js-ts :right)}"]
                         [:set "'#{:same #?@(:jvm [:same] :default [])}"]
                         [:map "'{:same a #?@(:jvm [:same (never/run)] :default [:other b])}"]]]
    (let [view (read-at (jvm "21") source)
          edges (reader/ordered-occurrences (second (first (:parsed-values view))))
          keys (if (= :map kind) (take-nth 2 edges) edges)
          failure (quoted-failure view)
          related (:related failure)
          spans [(:first-span failure) (:repeated-span failure)]]
      (is (= [:same :same] (mapv :value keys)))
      (is (= "C4-COLLECTION-DUPLICATE" (:id failure)))
      (is (= :D16-quoted-datum (:rule failure)))
      (is (= kind (:container-kind failure)))
      (is (= 2 (count (set (map :form-id keys)))))
      (is (= (mapv :form-id keys) [(:first-form-id failure) (:repeated-form-id failure)]))
      (is (= (mapv :occurrence-id keys) (mapv :occurrence-id related)))
      (is (= (mapv :span keys) spans (mapv :span related)))
      (is (= 2 (count (set spans))))
      (is (= [":same" ":same"]
             (mapv #(subs source (get-in % [:start :char]) (get-in % [:end :char])) spans)))
      (is (nil? (quoted-failure (read-at js source)))))))

(deftest selected-duplicates-reach-macro-expansion-with-their-original-spans
  (let [source-path "examples/reader-conditionals/quoted-occurrences.uform"
        source (slurp source-path :encoding "UTF-8")
        expand (fn [descriptor]
                 (rc/with-build source-path [descriptor] :reproducible
                   #(bootstrap/macro-source-artifact source-path source)))
        failure (try (expand (jvm "21")) nil
                     (catch clojure.lang.ExceptionInfo error (ex-data error)))
        js-view (rc/with-build source-path [js] :reproducible
                  #(rc/read-views! source-path source))
        js-datum (second (last (last (:parsed-values js-view))))
        related (:related failure)]
    (is (= "C4-COLLECTION-DUPLICATE" (:id failure)))
    (is (= :D16-quoted-datum (:rule failure)))
    (is (= 2 (count (set (map :form-id related)))))
    (is (= 2 (count (set (map :occurrence-id related)))))
    (is (= [(str/index-of source ":same") (str/last-index-of source ":same")]
           (mapv #(get-in % [:span :start :char]) related)))
    (is (= [:left :right] (mapv :value (reader/ordered-occurrences js-datum))))
    (is (seq (:expanded-forms (expand js))))))

(def ^:private jvm-dispatch
  "#?(:jvm/v22 exact [:jvm/v21 _] modern [:jvm/v17 _] compatible :jvm legacy :default portable)")

(deftest local-native-selection-uses-only-known-host-facts
  (let [host (dissoc (:platforms (rc/local-destination :jvm)) :jvm)
        expected-os (case (System/getProperty "os.name")
                      "Linux" :linux
                      "Mac OS X" :macos
                      (if (str/starts-with? (System/getProperty "os.name") "Windows")
                        :windows :unknown))
        source "#?(:linux :linux :macos :macos :windows :windows :default :unknown)"]
    (is (= {:js-ts nil :node "20"} (:platforms (rc/local-destination :js-ts))))
    (doseq [target [:c :native]]
      (let [inferred (rc/local-destination target)
            locked (assoc inferred :locked? true :platforms {target nil})
            local (rc/with-request path target #(rc/read-views! path source))]
        (is (false? (:locked? inferred)))
        (is (= (assoc host target nil) (:platforms inferred)))
        (is (= [expected-os] (:parsed-values local)))
        (is (= [:unknown] (selected locked source)))
        (is (= locked (get-in (read-at locked source) [:reader-selection :descriptor])))))))

(deftest local-requests-in-a-shared-scope-never-reuse-a-different-destination
  (let [source (str "(ns reader.scope (:targets #{:jvm :js-ts})) "
                    "#?(:jvm (def chosen :jvm) :js-ts (def chosen :js-ts))")
        at (fn [target]
             (rc/with-request path target
               (fn []
                 (let [view (rc/read-views! path source)
                       selected (rc/selected-destination-for path)]
                   (is (= target (:target selected)))
                   (is (= selected (get-in view [:reader-selection :descriptor])))
                   (is (= selected (:descriptor (rc/receipt-for path source))))
                   (last (:parsed-values view))))))]
    (rc/with-receipts
      (fn []
        (is (= '(def chosen :jvm) (at :jvm)))
        (is (= '(def chosen :js-ts) (at :js-ts)))
        (is (= '(def chosen :jvm) (at :jvm)))
        (rc/with-request path :jvm
          (fn []
            (rc/read-views! path source)
            (let [before (rc/receipt-for path source)]
              (is (= '(def chosen :js-ts) (at :js-ts)))
              (is (= before (rc/receipt-for path source))))))
        ;; A targetless request cannot implicitly choose the preceding target.
        (is (= "RC-TARGET"
               (try
                 (rc/with-request path nil #(rc/read-views! path source))
                 nil
                 (catch clojure.lang.ExceptionInfo e (:id (ex-data e))))))))))

(deftest requested-version-table
  (doseq [[version implementation] [["11" 'legacy] ["17" 'compatible]
                                    ["20" 'compatible] ["21" 'modern]
                                    ["22.0.0" 'exact] ["23" 'modern]]]
    (is (= [implementation] (selected (jvm version) jvm-dispatch)) version))
  (is (= ['portable] (selected js jvm-dispatch)))
  (is (= ['high] (selected js "#?([:node/v20.9 _] low [:node/v20.10 _] high)")))
  (is (= ['exact] (selected js "#?([:node/v20.10 _] catch :node/v20.10.0 exact)"))))

(deftest source-position-and-recursive-selection
  (is (= ['node] (selected js "#?(:node/v18 old :js-ts js [:node/v20 _] node)")))
  (is (= ['js] (selected js "#?(:js-ts js :node/v18 old [:node/v20 _] node)")))
  (is (= ['and] (selected js "#?([[:node/v20 _] :linux] and :default other)")))
  (is (= ['or] (selected js "#?([[:macos :arm64] [:linux :x86-64]] or :default other)")))
  (is (= ['yes] (selected (jvm nil) "#?(:linux yes :jvm/v1 nope :default other)")))
  (is (= ['ok] (selected (jvm nil) "#?([[:linux] [:jvm/v99]] ok)")))
  (is (= ['ok] (selected (jvm nil) "#?([:macos :jvm/v99] no :default ok)")))
  (is (= ['active] (selected (jvm nil)
                              "#?(:jvm #?(:linux active) :default #?(:jvm/v22 irrelevant))")))
  (is (= "RC-MISSING-VERSION" (:id (refusal (jvm nil) "#?(:jvm fallback :jvm/v22 exact)"))))
  (is (= "RC-MISSING-VERSION" (:id (refusal (jvm nil) "#?([:linux :jvm/v22] exact :default fallback)")))))

(deftest diagnostic-sites-distinguish-the-group-from-the-whole-dispatch
  (let [dispatch "#?(:jvm any [:jvm/v17 _] modern :linux linux :jvm/v22 exact)"
        source (str "; prefix\n" dispatch)
        failure (refusal (jvm nil) source)
        slice (fn [text span] (subs text (get-in span [:start :char]) (get-in span [:end :char])))]
    (is (= "RC-MISSING-VERSION" (:id failure)))
    (is (= :jvm (get-in failure [:facts :platform])))
    (is (= 1 (get-in failure [:facts :index])))
    (is (= "[:jvm/v17 _]" (slice source (:source-span failure))))
    (is (= dispatch (slice source (get-in failure [:facts :conditional-span]))))
    (let [unmatched "; prefix\n#?(:js-ts other)"
          error (refusal (jvm "23") unmatched)]
      (is (= "RC-NO-MATCH" (:id error)))
      (is (= "#?(:js-ts other)" (slice unmatched (:source-span error))))
      (is (= "23" (get-in error [:facts :descriptor :platforms :jvm]))))))

(deftest preserve-both-views-and-original-locations
  (let [input "; λ🙂\r\n[0 #?@(:jvm [1 2] :js-ts [3]) #?(:linux :yes :default unbound)]"
        product (read-at (jvm "22") input)
        raw (:unselected-products product)
        receipt (:reader-selection product)
        by-id (into {} (map (juxt :form-id identity) (:form-tree raw)))
        [splice choice] (:decisions receipt)]
    (is (= [[0 1 2 :yes]] (:parsed-values product)))
    (is (= 2 (count (:inserted splice))))
    (is (= [:yes] (mapv (comp :value by-id) (:inserted choice))))
    (is (= 2 (get-in splice [:span :start :line])))
    (is (= 4 (get-in splice [:span :start :column])))
    (is (= 1 (count (filter #(= 'unbound (:value %)) (:form-tree raw)))))
    (is (not-any? #(= 'unbound (:value %)) (:form-tree product)))
    (is (= (:selected-occurrences receipt) (mapv :form-id (:form-tree product))))
    (doseq [node (:form-tree product)]
      (is (= (:span node) (:span (by-id (:form-id node))))))))

(deftest projection-obeys-context-and-container-rules
  (let [read-jvm #(selected (jvm "21") %)]
    (is (= '[(def a 1) (def b 2)] (read-jvm "#?@(:jvm [(def a 1) (def b 2)])")))
    (is (= [] (read-jvm "#?@(:jvm [])")))
    (is (= '[(f a 1 2 z)] (read-jvm "(f a #?@(:jvm (1 2)) z)")))
    (is (= '[(let [x 1 y 2] y)] (read-jvm "(let [x 1 #?@(:jvm [y 2])] y)")))
    (is (= [{:a 1 :b 2}] (read-jvm "{:a 1 #?@(:jvm [:b 2])}")))
    (is (= [#{:a :b}] (read-jvm "#{#?@(:jvm [:a :b])}")))
    (is (= '[(quote [x y])] (read-jvm "'[#?(:jvm x) #?@(:jvm [y])]")))
    (is (= '[(quote (let [odd]))] (read-jvm "'(let [#?@(:jvm [odd])])")))
    (is (= '[(quote (let [odd]))]
           (read-jvm "(#?(:jvm quote :default f) (let [#?@(:jvm [odd])]))")))
    (is (= '[(quote (if test then else))]
           (read-jvm "(^:m #?(:jvm quote :default f) (if #?@(:jvm [test]) then else))")))
    (is (= '[(quote (if test then else))]
           (read-jvm "'(if #?@(:jvm [test]) then else)")))
    (is (= "RC-POSITION"
           (:id (refusal (jvm "21")
                 "(^:m #?(:jvm quote :default f) #?@(:jvm [x]))"))))
    (is (= "RC-POSITION"
           (:id (refusal (jvm "21")
                 "(^:m #?(:jvm if :default f) #?@(:jvm [true]) 1 2)"))))
    (is (= "RC-POSITION"
           (:id (refusal (jvm "21")
                 "(^:outer ^:inner #?(:jvm let :default f) #?@(:jvm [[x 1]]) x)"))))
    (is (= "RC-POSITION"
           (:id (refusal (jvm "21")
                 "(^:m #?(:jvm set! :default f) #?@(:jvm [x]) value)"))))
    (is (= "RC-POSITION"
           (:id (refusal (jvm "21")
                 "(^:m #?(:jvm defn :default f) #?@(:jvm [main]) [] 7)"))))
    (is (= "RC-BINDING"
           (:id (refusal (jvm "21")
                 "(^:m #?(:jvm let :default f) [x] x)"))))
    (is (= '[(quote x)] (read-jvm "'#?(:jvm x :default other)")))
    (is (= "[#?@(:jvm [1])] ; #?()" (first (read-jvm "\"[#?@(:jvm [1])] ; #?()\""))))
    (is (nil? (:reader-selection (read-at (jvm "21") "; #?(:jvm x)\n42"))))))

(deftest syntax-quote-selects-template-data-before-macro-substitution
  (let [target (jvm "22")
        template "(let [(unquote name) #?(:jvm 1 :default 2)] (do #?@(:jvm [x]) (splice-unquote body)))"
        expected '[(syntax-quote (let [(unquote name) 1] (do x (splice-unquote body))))]
        dynamic (str "(^:m #?(:jvm syntax-quote :default f) " template ")")]
    (is (= expected (selected target (str "(syntax-quote " template ")"))))
    (is (= expected (selected target "`(let [~name #?(:jvm 1 :default 2)] (do #?@(:jvm [x]) ~@body))")))
    (is (= expected (selected target dynamic)))
    (is (= "RC-BINDING" (:id (refusal js dynamic))))
    (is (= "RC-BINDING" (:id (refusal target template))))
    (doseq [source ["(syntax-quote #?@(:jvm [x]))"
                    "`#?@(:jvm [x])"
                    "(^:m #?(:jvm syntax-quote :default f) #?@(:jvm [x]))"]]
      (is (= "RC-POSITION" (:id (refusal target source))) source))
    (is (= "RC-MAP" (:id (refusal target "`{:a 1 #?@(:jvm [:b])}"))))))

(deftest selected-quotation-has-one-operand-in-code
  (let [target (jvm "22")]
    (doseq [source ["(#?(:jvm quote))" "(#?(:jvm syntax-quote))"
                    "(quote #?(:jvm x) y)" "(syntax-quote #?(:jvm x) y)"]]
      (let [error (refusal target source)]
        (is (= "RC-POSITION" (:id error)) source)
        (is (= [0 (count source)]
               (mapv #(get-in error [:source-span % :char]) [:start :end])) source)))
    (is (= '[(quote (syntax-quote x y))]
           (selected target "'(syntax-quote #?(:jvm x) y)")))
    (is (= '[(syntax-quote (quote))]
           (selected target "`(#?(:jvm quote))")))))

(deftest selected-binding-errors-precede-the-body
  (doseq [[source offender]
          [["(let [#?@(:jvm [x])] #?(:js-ts lost))" "[#?@(:jvm [x])]"]
           ["(loop #?(:jvm [x]) #?(:js-ts lost))" "[x]"]
           ["(let [17 1] 0) #?(:js-ts lost)" "17"]
           ["(let [#?@(:jvm [17 1])] #?(:js-ts lost))" "17"]
           ["(loop #?(:jvm [#?(:jvm :bad) 1]) #?(:js-ts lost))" ":bad"]
           ["(let #?(:jvm 42) #?(:js-ts lost))" "42"]
           ["(#?(:jvm let) [x 1 false 2] #?(:js-ts lost))" "false"]
           ["(^:m #?(:jvm loop) ^:v [x] #?(:js-ts lost))" "[x]"]
           ["(let [#?(:jvm #{}) 0] 1)" "#{}"]
           ["(let [#?(:jvm (bad)) 1] #?(:js-ts lost))" "(bad)"]
           ["(let) #?(:jvm 1)" "(let)"]]]
    (let [denied (refusal (jvm "21") source)
          span (:source-span denied)]
      (is (= "RC-BINDING" (:id denied)) source)
      (is (= offender (when-let [start (get-in span [:start :char])]
                        (subs source start (get-in span [:end :char])))) source)))
  (let [read-jvm #(selected (jvm "21") %)]
    (is (= '[(let [x 1] x)]
           (read-jvm "(let ^:bindings [^:local #?(:jvm x) 1] x)")))
    (is (= '[(let [[x] [1] {n :n} data] x)]
           (read-jvm "(let [#?@(:jvm [[x] [1] {n :n} data])] x)")))
    (is (= '[(quote (loop [17 1] x))]
           (read-jvm "'(loop [#?@(:jvm [17 1])] x)")))
    (is (= '[(f [17 1] x)]
           (read-jvm "(#?(:jvm f :default let) [17 1] x)")))))

(deftest validate-the-whole-source-before-matching
  (doseq [[form id]
          [["#?()" "RC-PAIRS"]
           ["#?(:jvm)" "RC-PAIRS"]
           ["#?(:default :x :jvm :y)" "RC-DEFAULT"]
           ["#?(:jvm 1 :jvm 2)" "RC-DUPLICATE"]
           ["#?(:jvm/v020.10 1 :jvm/v20.10.0 2)" "RC-DUPLICATE"]
           ["#?([:jvm/v20.10 _] 1 [:jvm/v20.10.0 _] 2)" "RC-DUPLICATE"]
           ["#?(:jvm 1 :default #?(:flag 2))" "RC-UNKNOWN"]
           ["#?(:jvm 1 :wasm 2)" "RC-UNSUPPORTED"]
           ["#?((not :jvm) 1 :default 2)" "RC-SELECTOR"]
           ["#?([:linux [:jvm]] 1)" "RC-SELECTOR"]
           ["#?(:jvm :ok :default #?((eval x) nope))" "RC-SELECTOR"]
           ["#?@(:jvm [1] :default nope)" "RC-SPLICE"]
           ["#?@(:js-ts [])" "RC-NO-MATCH"]
           ["#?(:js-ts :js)" "RC-NO-MATCH"]
           ["'#?@(:jvm [1])" "RC-POSITION"]
           ["(if flag #?@(:jvm [1]) 2)" "RC-POSITION"]
           ["(#?(:jvm if :default f) #?@(:jvm [true]) 1 2)" "RC-POSITION"]
           ["(let [#?@(:jvm [x])] x)" "RC-BINDING"]
           ["{:x 1 #?@(:jvm [:y])}" "RC-MAP"]]]
    (let [error (refusal (jvm "20") form)]
      (is (= id (:id error)) form)
      (is (map? (:source-span error)) form)))
  (is (some? (refusal (jvm "21") "#?(:jvm valid :default [not-closed)"))))

(deftest authority-diagnostics-follow-the-original-declaration-order
  (doseq [[source code offender]
          [["#?@(:jvm [(ns first) (ns second)])" "RC-AUTHORITY" "(ns first)"]
           ["#?@(:js-ts [(ns first) (ns second)] :default [(ns fallback)])"
            "RC-AUTHORITY" "(ns first)"]
           ["(ns 42) #?(:jvm 1 :default #?([:jvm (probe)] 2))"
            "RC-SELECTOR" "(probe)"]
           ["(ns 42) #?@((probe) 7)" "RC-SPLICE" "7"]
           ["(ns 42) #?@((probe) [] :jvm 7)" "RC-SELECTOR" "(probe)"]
           ["(ns 42) #?(flag 1)" "RC-AUTHORITY" "42"]
           ["(ns 42) #?(:unregistered 1)" "RC-AUTHORITY" "42"]
           ["(ns 42) #?([:jvm :default] 1)" "RC-AUTHORITY" "42"]
           ["(ns m #?(:jvm (:requires) :default (:profiles #{:hosted})))"
            "RC-AUTHORITY" "(:profiles #{:hosted})"]
           ["(ns m (:target :jvm) #?@(:jvm [] :default [(ns hidden) (:safety :safe)]))"
            "RC-AUTHORITY" "(ns hidden)"]
           ["(ns m (:target :jvm) #?(:jvm (:requires) :default (ns hidden)))"
            "RC-AUTHORITY" "(ns hidden)"]
           ["(ns m (:target :jvm) (#?(:jvm :requires :default ns) x))"
            "RC-AUTHORITY" "(#?(:jvm :requires :default ns) x)"]
           ["(ns m (:target :jvm) #?@(:jvm [] :default [(:safety :safe) (:capabilities #{})]))"
            "RC-AUTHORITY" "(:safety :safe)"]
           ["(ns m (:target :jvm)) #?@(:js-ts [#?(:jvm 0 :default (:providers [])) (ns later)] :default [])"
            "RC-AUTHORITY" "(:providers [])"]
           ["(ns m (:target :jvm)) #?(:jvm 7 :default (:capabilities #{}))"
            "RC-AUTHORITY" "(:capabilities #{})"]
           ["#?@(:jvm [(:target :jvm) (ns second)])" "RC-AUTHORITY" "(:target :jvm)"]
           ["(ns m (:targets #{}) (:safety #?(:jvm :safe))) #?(:jvm 1)"
            "RC-TARGET" "(:targets #{})"]
           ["(ns #?(:jvm hidden) (:safety #?(:jvm :safe))) #?(:js-ts (ns later))"
            "RC-AUTHORITY" "#?(:jvm hidden)"]
           ["(ns m (:target :js-ts)) #?(:jvm 0 :default (ns later))"
            "RC-TARGET" "(:target :js-ts)"]
           ["(ns m (:capabilities #{#?@(:jvm [])})) #?(:jvm 1 :default (ns later))"
            "RC-AUTHORITY" "#?@(:jvm [])"]
           ["(ns m (:target :jvm) (:target :js-ts) (:safety #?(:jvm :safe))) #?(:jvm 0)"
            "RC-TARGET" "(:target :js-ts)"]]]
    (let [error (refusal (jvm "22") source)
          span (:source-span error)]
      (is (= code (:id error)) source)
      (is (= offender (when-let [start (get-in span [:start :char])]
                        (subs source start (get-in span [:end :char])))) source)))
  ;; Headerless expressions may use the request. A namespace without a
  ;; target clause has the ordinary JVM default. Neither grants capability.
  (let [source "(ns m) #?(:jvm 7 :default 8)"
        product (read-at (jvm "22") source)
        denied (refusal js source)]
    (is (= '[(ns m) 7] (:parsed-values product)))
    (is (= #{:jvm} (get-in product [:reader-selection :declared-targets])))
    (is (= "RC-TARGET" (:id denied)))
    (is (= [8] (selected js "#?(:jvm 7 :default 8)")))
    (is (= '[(quote (:target :js-ts)) (f (:safety value))]
           (selected (jvm "22") "#?(:jvm '(:target :js-ts)) (f (:safety value))")))))

(deftest authority-cannot-be-introduced-or-changed
  (doseq [form ["(ns #?(:jvm injected) (:target :jvm))"
                "(ns example (:target #?(:jvm :jvm)))"
                "(ns example (:targets #{:jvm #?(:jvm :js-ts)}))"
                "(ns example (:safety #?(:jvm :safe)))"
                "(ns example (:capabilities #{#?@(:jvm [:io/stdout])}))"
                "(ns example #?(:jvm (:requires) :default (:providers [:io/stdout])))"
                "(ns example #?@(:jvm [] :default [(:target :jvm)]))"
                "(ns example) #?(:jvm 1 :default (ns hidden))"
                "(ns example) #?(:jvm 1 :default (^:flag ns hidden))"
                "(#?(:jvm ns :default f) hidden)"
                "#?@(:jvm [(ns hidden)])"]]
    (is (= "RC-AUTHORITY" (:id (refusal (jvm "21") form))) form))
  (doseq [form ["(ns example (:target :js-ts)) #?(:jvm 1)"
                "(ns example (:target :jvm) (:targets #{:jvm})) #?(:jvm 1)"
                "(ns example (:targets #{:jvm :jvm})) #?(:jvm 1)"]]
    (is (= "RC-TARGET" (:id (refusal (jvm "21") form))) form))
  (is (= "RC-TARGET" (:id (refusal js
           "(ns example (:profile :core) (:targets #{:js-ts :silicon-i64})) #?(:js-ts 1)")))))

(deftest names-and-macros-in-inactive-forms-are-unobservable
  (let [source (str "(ns r2.example (:profile :hosted) (:target :jvm) "
                    "(:exports [main]) (:effects #{}) (:capabilities #{}) (:safety :safe))\n"
                    "#?(:js-ts (defmacro never [x] (unsupported x)) :default (defn ok [] 7))\n"
                    "(defn main [] #?(:jvm (ok) :default (unresolved (never))))")
        compiled (rc/with-build path [(jvm "21")] :reproducible
                   #(bootstrap/compile-source path source))
        syntax (:syntax-object-stream compiled)
        expanded (mapv :form syntax)
        symbols (filter symbol? (tree-seq coll? seq compiled))]
    (is (= :uniform/stage0-hosted-artifact (:kind compiled)))
    (is (= '[(def ok (fn [] 7)) (def main (fn [] (ok)))] (subvec expanded 1)))
    (is (not-any? #{'unresolved 'never 'unsupported} symbols))
    ;; The enclosing form's original text remains available to source tools.
    (is (some #(and (string? %) (str/includes? % "(unresolved (never))"))
              (tree-seq coll? seq syntax)))))

(deftest reject-invalid-requests-even-without-a-dispatch
  (let [valid (jvm "22")]
    (doseq [[descriptor code] [[(assoc valid :locked? false) "RC-UNLOCKED"]
                               [(assoc valid :registry "uniform.platforms/0") "RC-DESCRIPTOR"]
                               [(update valid :platforms dissoc :jvm) "RC-TARGET"]]
            matrix [[descriptor] [js descriptor]]
            source ["" "(ns ordinary (:target :jvm))"]]
      (let [opened (atom false)
            result (try
                     (rc/with-build path matrix :reproducible
                       #(do (reset! opened true) (rc/read-views! path source)))
                     (catch clojure.lang.ExceptionInfo error (ex-data error)))]
        (is (= code (:id result)) (pr-str [source matrix]))
        (is (false? @opened))
        (is (nil? (rc/destination)))))))

(deftest descriptor-alone-never-grants-plural-authority
  (let [descriptor (jvm "22")
        r1 "(ns ordinary (:profile :hosted) (:targets #{:jvm :js-ts}))"
        r2 (str r1 "\n#?(:jvm 1 :default 2)")]
    (rc/with-build path [descriptor] :reproducible
      (fn []
        (is (nil? (rc/selected-destination-for path)))
        (is (= "RC-DESCRIPTOR"
               (try
                 (rc/record-selection! path {:reader-revision :r2 :descriptor descriptor})
                 nil
                 (catch clojure.lang.ExceptionInfo failure (:id (ex-data failure))))))
        (is (nil? (rc/selected-destination-for path)))
        (rc/read-views! path r2)
        (is (= descriptor (rc/selected-destination-for path)))
        (rc/read-views! path r1)
        (is (nil? (rc/selected-destination-for path)))))))

(deftest module-admission-rejects-a-substituted-header
  (let [text (str "(ns original (:profile :hosted) (:targets #{:jvm :js-ts}) "
                  "(:effects #{}) (:capabilities #{}) (:safety :safe))\n"
                  "(defn main [] #?(:jvm 1 :default 2))")]
    (rc/with-build path [(jvm "22") js] :reproducible
      (fn []
        (let [forms (:parsed-values (rc/read-views! path text))
              header (first forms)
              replace-clause (fn [key value]
                               (apply list (map #(if (and (seq? %) (= key (first %)))
                                                   (list key value) %)
                                                header)))]
          (is (= :jvm (:target (bootstrap/parse-module path forms))))
          (doseq [substitute [(list* 'ns 'other (drop 2 header))
                              (replace-clause :targets #{:jvm})
                              (replace-clause :capabilities #{:io/stdout})
                              (replace-clause :safety :unsafe)]]
            (is (= "RC-AUTHORITY"
                   (try (bootstrap/parse-module path (assoc forms 0 substitute)) nil
                        (catch clojure.lang.ExceptionInfo e (:id (ex-data e)))))))
          (is (= :jvm (:target (bootstrap/parse-module path forms)))))))))

(def ^:private codec-path "examples/reader-conditionals/codec.uform")

(defn- codec-graph [descriptor text]
  (rc/with-build codec-path [descriptor] :reproducible
    #(let [records (bootstrap/read-source-form-records codec-path text)
           graph (bootstrap/module-source-artifact-from-records codec-path text records)]
       (select-keys graph [:module-dependency-graph :alias-table :import-export-table
                           :namespace-effect-summary :namespace-capability-summary
                           :profile-boundary-records :diagnostics]))))

(defn- manual-jvm-codec [module]
  (str "(ns reader.example.codec (:profile :hosted) (:target :jvm)"
       " (:requires [" module " :as impl])"
       " (:imports [example.jdk :as system :profile :hosted :boundary :interop])"
       " (:effects #{}) (:capabilities #{}) (:exports [encode]) (:safety :safe))\n"
       "(defn encode [^I64 value] (impl/encode value))"))

(deftest alternate-locked-module-graphs-in-one-process
  (let [source (slurp codec-path)
        cases [[(jvm "11") 'example.codec.jvm]
               [js 'example.codec.portable]
               [(jvm "17") 'example.codec.jvm17]
               [(jvm "20") 'example.codec.jvm17]
               [(assoc-in js [:platforms :node] "20.9") 'example.codec.portable]
               [(jvm "21") 'example.codec.jvm21]
               [(jvm "22") 'example.codec.jvm22]
               [js 'example.codec.portable]
               [(jvm "23") 'example.codec.jvm21]]
        cold (mapv #(codec-graph (first %) source) cases)
        warm (mapv #(codec-graph (first %) source) (rseq cases))]
    (is (= cold (vec (rseq warm))))
    (doseq [[[descriptor provider] graph] (map vector cases cold)]
      (let [jvm? (= :jvm (:target descriptor))
            required (bootstrap/parse-dependencies codec-path :require
                                                   [[provider :as 'impl]])
            imports (when jvm?
                      (bootstrap/parse-dependencies codec-path :import
                                                    '[[example.jdk :as system :profile :hosted :boundary :interop]]))
            dependencies (mapv #(select-keys % [:kind :module :alias :profile
                                                 :boundary :effects :capabilities])
                               (concat required imports))
            edges (get-in graph [:module-dependency-graph :dependencies])]
        (is (= [] (:diagnostics graph)))
        (is (= dependencies edges) descriptor)
        (is (= (if jvm? ['impl 'system] ['impl]) (mapv :alias (:alias-table graph))))
        ;; The R1 JS scalar application rejects imports and requires before
        ;; construction. Its dependency entries can still be checked directly.
        (when jvm?
          (is (= (codec-graph descriptor (manual-jvm-codec provider)) graph)))))))
