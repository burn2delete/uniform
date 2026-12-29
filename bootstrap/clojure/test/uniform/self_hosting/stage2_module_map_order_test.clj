(ns uniform.self-hosting.stage2-module-map-order-test
  (:require [clojure.java.io :as io] [clojure.test :refer [deftest is]] [uniform.bootstrap :as bootstrap]))

;; L2 expression/diagnostic order is distinct from STD3 Map enumeration.
;; Temporary seed module development only; no checked-effect or admission claim.
(defn- diagnostic [f] (try (f) nil (catch clojure.lang.ExceptionInfo e (ex-data e))))
(defn- fixture [name extension]
  (loop [root (.getParentFile (io/file (.toURI (io/resource "uniform/self_hosting/stage2_module_map_order_test.clj"))))]
    (if (.isFile (io/file root "deps.edn"))
      (.getPath (io/file root (str "bootstrap/clojure/fixtures/self-hosting/sh-08/modules/" name extension)))
      (recur (.getParentFile root)))))

(defn- normalized-source [body source-keys]
  ;; Supplied-record kernel, NOT a genuine C5 artifact or verifier substitute.
  (let [records (atom []) counter (atom 0)
        form (list 'defn 'main [] body)]
    (letfn [(tree [value parent]
              (let [id (keyword (str "form-" (swap! counter inc)))
                    kind (cond (map? value) :map (set? value) :set (vector? value) :vector
                               (seq? value) :list (keyword? value) :keyword (symbol? value) :symbol :else :literal)
                    ordered-keys (when (map? value)
                                   (if (= (set source-keys) (set (keys value))) source-keys (vec (keys value))))
                    ordered-values (cond
                                     (map? value) (vec (mapcat #(vector % (get value %)) ordered-keys))
                                     (set? value) (if (= (set source-keys) value) (vec source-keys) (vec value))
                                     (coll? value) (vec value)
                                     :else [])
                    children (mapv #(tree % id) ordered-values)
                    occurrences (mapv (fn [ordinal child-id child-value]
                                        {:occurrence-id [id ordinal] :ordinal ordinal
                                         :form-id child-id :child-form-id child-id
                                         :role (cond (and (= :map kind) (even? ordinal)) :map-key
                                                     (= :map kind) :map-value
                                                     (= :set kind) :set-item
                                                     (= :vector kind) :vector-item
                                                     (zero? ordinal) :operator
                                                     :else :operand)
                                         :pair-ordinal (when (= :map kind) (quot ordinal 2))
                                         :value child-value})
                                      (range) children ordered-values)]
                (swap! records conj {:form-id id :parent-form-id parent :kind kind :value value
                                     :children children :ordered-occurrences occurrences}) id))]
      (let [root (tree form nil) syntax {:syntax/id :root :source {:form-id root}
                                        :form (list 'def 'main (list 'fn [] body))}]
        {:source-path "normalized-map.uform" :functions {'main {:name 'main :params [] :body [body]}}
         :syntax [syntax] :artifact {:sh05-macro-artifact
                                    {:macro-expansion-trace [{:macro 'defn :output-syntax-id :root}]
                                     :uniform-macro-boundary {:authenticated-sh04-artifact
                                                              {:c2-reader-artifact {:form-tree @records}}}}}}))))
(defn- context [source]
  {:name 'main :source-path (:source-path source) :p15-s23-sh07-enclosing-function 'main
   :p15-s23-sh07-callsite-path [0] :p15-s23-stage2-module-routes {}
   :p15-s23-stage2-map-order (bootstrap/p15-s23-stage2-module-map-order source)})
(def ^:private emitter {:special-form-rules {'println {:op :println} 'do {:op :do} 'quote {:op :quote}}})

(defn- raw-ordered-map [pairs]
  (let [parent-id :raw-map]
    (with-meta
      (into {} pairs)
      {:uniform.reader/form-id parent-id
       :uniform.reader/ordered-occurrences
       (vec (mapcat (fn [[pair-ordinal [key value]]]
                      (let [key-id [parent-id (* 2 pair-ordinal)]
                            value-id [parent-id (inc (* 2 pair-ordinal))]]
                        [{:occurrence-id [parent-id (* 2 pair-ordinal)]
                          :ordinal (* 2 pair-ordinal) :pair-ordinal pair-ordinal
                          :form-id key-id :child-form-id key-id :role :map-key :value key}
                         {:occurrence-id [parent-id (inc (* 2 pair-ordinal))]
                          :ordinal (inc (* 2 pair-ordinal)) :pair-ordinal pair-ordinal
                          :form-id value-id :child-form-id value-id :role :map-value :value value}]))
                    (map-indexed vector pairs)))})))

(defn- raw-ordered-set [items]
  (let [parent-id :raw-set]
    (with-meta
      (set items)
      {:uniform.reader/form-id parent-id
       :uniform.reader/ordered-occurrences
       (mapv (fn [ordinal value]
               (let [child-id [parent-id ordinal]]
                 {:occurrence-id [parent-id ordinal] :ordinal ordinal
                  :form-id child-id :child-form-id child-id :role :set-item :value value}))
             (range) items)})))

(deftest stage2-module-map-order-uform-fixtures
  (doseq [name ["module-map-order-root" "module-map-order-leaf"]]
    (let [path (fixture name ".uform") text (slurp path)]
      (is (seq text))
      (is (seq (bootstrap/read-forms path text))))))

(deftest stage2-module-map-order-development-kernel
  (let [keys [:z :b :y :a :x :c :w :d :v]
        pairs (mapv #(vector % (list 'do (list 'println (name %)) %)) keys)]
    (doseq [value [(into {} pairs) (into (sorted-map) pairs) (apply array-map (mapcat identity pairs))]]
      (let [source (normalized-source value keys) module (context source)
            compiled (bootstrap/p15-s23-stage2-seed-compile-collection emitter module #{} value)]
        (is (= keys (mapv #(get-in % [:key :value]) (:entries compiled))))
        (is (= keys (mapv #(get-in % [:value :body 1 :value]) (:entries compiled))))
        (is (= (zipmap keys keys) (into {} (map (fn [entry] [(get-in entry [:key :value]) (get-in entry [:value :body 1 :value])])) (:entries compiled))))
        (is (= :map-source-order-mismatch
               (get-in (diagnostic #(bootstrap/p15-s23-stage2-module-map-entries
                                    (assoc-in module [:p15-s23-stage2-map-order ['main [0]] :entry-order] [0 0]) value [0])) [:facts :reason])))))
    (let [value {:z :last :a :first} source (normalized-source value [:z :a])
          path [:artifact :sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact :c2-reader-artifact :form-tree]
          records (get-in source path) index (first (keep-indexed #(when (= :map (:kind %2)) %1) records))
          map-record (get records index) children (:children map-record)
          key-index (first (keep-indexed #(when (= (nth children 2) (:form-id %2)) %1) records))]
      (doseq [[label altered] [[:missing (assoc-in source (into path [index :children 0]) :missing)]
                               [:duplicate-child (assoc-in source (into path [index :children]) [(first children) (first children)])]
                               [:collapsed-key (assoc-in source (into path [key-index :value]) (:value (first (filter #(= (first children) (:form-id %)) records))))]]]
        (is (= "BOOT2006" (:id (diagnostic #(context altered)))) label))
      (is (= :map-source-distinct-literal-key-bijection
             (get-in (diagnostic #(context (normalized-source {0 true} []))) [:facts :reason]))))
    (let [quoted '(quote {:z (println "never") :a (leaf/hidden :data)}) source (normalized-source quoted [:z :a])]
      (is (= {} (:p15-s23-stage2-map-order (context source))))
      (is (= {:op :quote :value (second quoted)}
             (bootstrap/p15-s23-stage2-seed-compile-expr emitter (context source) #{} quoted))))
    (doseq [wrap [(fn [value] (list 'let ['x value] 'x))
                  (fn [value] (list 'loop ['x value] 'x)) vector
                  (fn [value] (list 'quote value))]]
      (let [value (wrap {:z :last :a :first}) source (normalized-source value [:z :a])
            module (context source) rows (vals (:p15-s23-stage2-map-order module))
            compiled (bootstrap/p15-s23-stage2-seed-compile-expr emitter module #{} value)
            maps (filter #(= :map-literal (:op %))
                         (bootstrap/p15-s23-stage2-module-instructions {:functions {'main {:instructions [compiled]}}}))]
        (is (every? #(= [:z :a] (mapv (fn [slot] (nth (:host-keys %) slot)) (:entry-order %))) rows))
        (is (= (if (and (seq? value) (= 'quote (first value))) 0 1) (count rows) (count maps)))
        (is (every? #(= [:z :a] (mapv (fn [entry] (get-in entry [:key :value])) (:entries %))) maps))))
    (let [items [(list 'do (list 'println :z) :z)
                 (list 'do (list 'println :a) :a)]
          value (set items) source (normalized-source value items)
          module (context source)
          compiled (bootstrap/p15-s23-stage2-seed-compile-collection emitter module #{} value)
          row (get (:p15-s23-stage2-map-order module) ['main [0]])]
      (is (= items (:source-items row)))
      (is (= [:z :a] (mapv #(get-in % [:body 1 :value]) (:items compiled)))))
    (doseq [body ['{:key (leaf/value)} '#{(leaf/value)} '(fn [] (leaf/value))]]
      (is (= :unsupported-nested-module-call
             (get-in (diagnostic #(bootstrap/p15-s23-stage2-module-call-sites {:name 'main :params [] :body [body]})) [:facts :reason]))))
    (let [module {:p15-s23-sh07-callsite-path [99]} seen (atom []) value {:z :last :a :first}]
      (with-redefs [bootstrap/p15-s23-stage2-seed-compile-expr
                    (fn [_ actual _ item] (swap! seen conj actual) {:op :literal :value item})]
        (is (= :map-source-order-missing
               (get-in (diagnostic #(bootstrap/p15-s23-stage2-seed-compile-collection
                                      emitter module #{} value)) [:facts :reason]))))
      (is (empty? @seen)))
    (let [pairs [[:z (list 'do (list 'println :z) :z)]
                 [:a (list 'do (list 'println :a) :a)]]
          value (raw-ordered-map pairs)
          compiled (bootstrap/p15-s23-stage2-seed-compile-collection
                    emitter {:p15-s23-sh07-callsite-path [0]} #{} value)]
      (is (= [:z :a] (mapv #(get-in % [:key :value]) (:entries compiled))))
      (is (= [:z :a] (mapv #(get-in % [:value :body 1 :value]) (:entries compiled)))))
    (let [items [(list 'do (list 'println :z) :z)
                 (list 'do (list 'println :a) :a)]
          value (raw-ordered-set items)
          compiled (bootstrap/p15-s23-stage2-seed-compile-collection
                    emitter {:p15-s23-sh07-callsite-path [0]} #{} value)]
      (is (= [:z :a] (mapv #(get-in % [:body 1 :value]) (:items compiled)))))
    (let [items [(list 'do (list 'println :z) :z)
                 (list 'do (list 'println :a) :a)]
          value (set items)
          module {:p15-s23-sh07-callsite-path [0]} seen (atom [])]
      (with-redefs [bootstrap/p15-s23-stage2-seed-compile-expr
                    (fn [_ actual _ item] (swap! seen conj actual) {:op :literal :value item})]
        (is (= :map-source-order-missing
               (get-in (diagnostic #(bootstrap/p15-s23-stage2-seed-compile-collection
                                      emitter module #{} value)) [:facts :reason]))))
      (is (empty? @seen)))))

(deftest stage2-rejects-substituted-raw-occurrence-identities
  (doseq [literal [(raw-ordered-map [[:a 1] [:b 2]]) (raw-ordered-set [:a :b])]
          :let [edges :uniform.reader/ordered-occurrences
                original (meta literal)
                first-id (get-in original [edges 0 :child-form-id])]
          changed [(dissoc original :uniform.reader/form-id)
                   (assoc-in original [edges 0 :occurrence-id] [:other 0])
                   (assoc-in original [edges 1 :child-form-id] :unrelated)
                   (-> original (assoc-in [edges 1 :child-form-id] first-id)
                       (assoc-in [edges 1 :form-id] first-id))]]
    (let [seen (atom [])]
      (with-redefs [bootstrap/p15-s23-stage2-seed-compile-expr
                    (fn [& _] (swap! seen conj :called) {:op :literal :value :wrong})]
        (is (= :map-source-order-missing
               (get-in (diagnostic #(bootstrap/p15-s23-stage2-seed-compile-collection
                                      emitter {:p15-s23-sh07-callsite-path [0]} #{}
                                      (with-meta literal changed))) [:facts :reason]))))
      (is (empty? @seen)))))

(deftest stage2-sh03-ordered-child-projection
  ;; Direct structural kernel. The end-to-end test uses authenticated products.
  (let [source (normalized-source {:a :first :z :last} [:z :a])
        path [:artifact :sh05-macro-artifact :uniform-macro-boundary
              :authenticated-sh04-artifact :c2-reader-artifact]
        rows (get-in source (conj path :form-tree))
        index (into {} (map (juxt :form-id identity)) rows)
        counter (atom 0)
        project (fn visit [id]
                  (let [row (index id)
                        begin (swap! counter inc)
                        children (into [] (mapcat visit) (:children row))]
                    (into [(-> row (dissoc :ordered-occurrences)
                               (assoc :span {:byte-start begin :byte-end (swap! counter inc)}
                                      :source-id :unit
                                      :origin {:reader :uniform-sh03-reader
                                               :projection :clojure-c2-compatibility-adapter}))]
                          children)))
        flat (project (:form-id (last rows)))
        sh03 (assoc-in source path {:kind :uniform/stage0-c2-reader-document-artifact
                                    :form-tree flat})
        order bootstrap/p15-s23-stage2-module-map-order
        table (conj path :form-tree)
        root-children (conj table 0 :children)]
    (is (= (order source) (order sh03)))
    (is (= [[:z :last] [:a :first]] (:source-entries (get (order sh03) ['main [0]]))))
    (doseq [invalid [(update-in sh03 root-children #(vec (reverse %)))
                     (update-in sh03 table #(mapv (fn [r] (dissoc r :source-id)) %))
                     (assoc-in sh03 (conj table 1 :source-id) :swapped)
                     (assoc-in sh03 (conj table 0 :ordered-occurrences) nil)
                     (assoc-in sh03 (conj table 1 :span :byte-end) 0)
                     (update-in sh03 (conj table 0) dissoc :origin)]]
      (is (= :map-source-child-link (get-in (diagnostic #(order invalid)) [:facts :reason]))))))

(deftest stage2-module-map-order-accepts-unmetered-shapes
  (let [deep (nth (iterate vector :leaf) 66)
        deep-source (normalized-source deep [])
        keys (mapv #(keyword (str "k" %)) (range 32768))
        wide (zipmap keys (repeat :value))
        wide-source (normalized-source wide keys)
        rows (bootstrap/p15-s23-stage2-module-map-order wide-source)]
    ;; These inputs exceed the retired depth and visit ceilings while retaining
    ;; the owner record shape and source-order contract.
    (is (= {} (bootstrap/p15-s23-stage2-module-map-order deep-source)))
    (is (= 1 (count rows)))
    (is (= (count keys) (count (:entry-order (get rows ['main [0]])))))
    (is (= (set (range (count keys)))
           (set (:entry-order (get rows ['main [0]])))))))

(deftest stage2-module-map-order-resolution-kernel
  (let [syntax (fn [body]
                 {:syntax/id :resolution-order
                  :span {:source "resolution-order.uform" :byte-start 0 :byte-end 100}
                  :form (list 'def 'main (list 'fn [] body))})
        imported-operators
        (fn [body]
          (->> (:references
                (bootstrap/sh06-resolution-analysis-inputs
                 {} {:expanded-syntax-stream [(syntax body)]} {}))
               (filter #(and (= :operator (:position %))
                             (namespace (:symbol %))))
               (mapv :symbol)))
        entries [[:z '(leaf/z)] [:a '(leaf/a)]]
        map-form (raw-ordered-map entries)
        set-form (raw-ordered-set ['(leaf/z) '(leaf/a)])]
    (is (= ['leaf/z 'leaf/a] (imported-operators map-form)))
    (is (= ['leaf/z 'leaf/a] (imported-operators set-form)))
    ;; Equal expressions may have different effects or references. Only the
    ;; compatibility value has coalesced them. Every site is still resolved.
    (let [m (raw-ordered-map [['(leaf/key) '(leaf/first)] ['(leaf/key) '(leaf/last)]])
          s (raw-ordered-set ['(leaf/k) '(leaf/k)])
          edges :uniform.reader/ordered-occurrences]
      (is (= 1 (count m) (count s)))
      (is (= '[leaf/key leaf/first leaf/key leaf/last] (imported-operators m)))
      (is (= '[leaf/k leaf/k] (imported-operators s)))
      (let [expand (fn [text]
                     (-> (bootstrap/macro-source-artifact
                          "resolution-order.uform"
                          (str "(ns examples.order (:profile :hosted) (:target :jvm))\n"
                               "(defn main [] " text ")\n"))
                         :expanded-forms last last last))]
        (is (= '[leaf/key leaf/first leaf/key leaf/last]
               (imported-operators
                (expand "{(leaf/key) (leaf/first) (leaf/key) (leaf/last)}"))))
        (is (= '[leaf/k leaf/k] (imported-operators (expand "#{(leaf/k) (leaf/k)}"))))
        (doseq [literal ["{:k 1 :k 2}" "#{:k :k}"]]
          (is (= ["C4-COLLECTION-DUPLICATE" :S00-static-literal]
                 ((juxt :id :rule) (diagnostic #(expand literal)))))))
      (doseq [value [m s]
              :let [original (meta value)
                    first-id (get-in original [edges 0 :child-form-id])]
              changed [(assoc-in original [edges 0 :ordinal] 2)
                       (assoc-in original [edges 0 :role] :other)
                       (assoc-in original [edges 0 :occurrence-id] [:another 0])
                       (assoc-in original [edges 1 :child-form-id] first-id)
                       (update-in original [edges 1] dissoc :value)
                       (assoc-in original [edges 0 :value] '(leaf/different))]]
        (is (= ["C2-HASH" :invalid-ordered-occurrences]
               ((juxt :id :reason)
                (diagnostic #(imported-operators (with-meta value changed)))))))
      (is (= :invalid-ordered-occurrences
             (:reason (diagnostic #(imported-operators
                                    (vary-meta m assoc-in [edges 2 :pair-ordinal] 0)))))))
    (let [malformed-map
          (with-meta {:z '(leaf/z) :a '(leaf/a)}
            {:uniform.reader/form-id :malformed-map
             :uniform.reader/ordered-occurrences []})
          malformed-set
          (with-meta #{'(leaf/z) '(leaf/a)}
            {:uniform.reader/form-id :malformed-set
             :uniform.reader/ordered-occurrences
             [{:ordinal 0 :role :set-item :value '(leaf/z)}
              {:ordinal 1 :role :wrong-role :value '(leaf/a)}]})]
      (is (= :invalid-ordered-occurrences
             (:reason (diagnostic #(imported-operators malformed-map)))))
      (is (= :invalid-ordered-occurrences
             (:reason (diagnostic #(imported-operators malformed-set))))))))

(deftest stage2-module-map-order-diagnostic-kernel
  (doseq [[value keys expected] [[{:a '(recur) :z '(throw)} [:z :a] "L2-THROW-ILLEGAL"]
                                  [{:a '(throw) :z '(recur)} [:z :a] "L2-RECUR-TARGET"]]]
    (let [body (list 'do value '(loop [x] x)) source (normalized-source body keys)
          module (context source) definition (merge module (get-in source [:functions 'main]))
          compiled (diagnostic #(bootstrap/p15-s23-stage2-seed-compile-function emitter module definition))
          original (diagnostic #(bootstrap/p15-s23-stage2-seed-validate-tail-body! definition [body] 0 true))
          walker (diagnostic #(bootstrap/p15-s23-stage2-module-call-sites definition))]
      (is (= expected (:id compiled)))
      (is (= compiled original walker))
      (is (= "normalized-map.uform" (get-in compiled [:source-span :source]))))))

(deftest stage2-module-set-order-diagnostic-kernel
  (doseq [[items expected] [[[(list 'throw) (list 'recur)] "L2-THROW-ILLEGAL"]
                            [[(list 'recur) (list 'throw)] "L2-RECUR-TARGET"]]]
    (let [value (set items)
          body (list 'do value '(loop [x] x))
          source (normalized-source body items)
          module (context source)
          definition (merge module (get-in source [:functions 'main]))
          outcome (diagnostic #(bootstrap/p15-s23-stage2-seed-validate-tail-body!
                                definition [body] 0 true))]
      (is (= expected (:id outcome)))
      (is (= "normalized-map.uform" (get-in outcome [:source-span :source]))))))

(deftest stage2-module-map-order-authenticated-composition
  ;; Only G constructs actual C5/bundles; inputs here are .uform fixtures.
  (let [leaf-path (fixture "module-map-order-leaf" ".uform") leaf-text (slurp leaf-path)
        path (fixture "module-map-order-root" ".uform") text (slurp path)
        invocation (assoc (bootstrap/stage2-runtime-current-reader-invocation)
                          :macro-source-mode :development-current)
        reader-path (:reader-source-path invocation)
        reader-hash (str "sha256:" (bootstrap/sha256-hex (slurp reader-path :encoding "UTF-8")))
        resolve-module (fn [source-path source-text module-artifacts]
                         (bootstrap/compiler-c5-resolution-source-artifact
                          source-path source-text
                          {:artifact :uniform/sh06-module-inputs :schema-version 1
                           :module-artifacts module-artifacts}
                          reader-path invocation))
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! path :jvm))
        _ (println :map-order-phase :leaf-c5) leaf (resolve-module leaf-path leaf-text [])
        _ (println :map-order-phase :root-c5)
        caller (resolve-module path text [leaf])
        _ (println :map-order-phase :leaf-bundle)
        leaf-bundle (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter leaf-path leaf-text
                     {:caller-resolution-artifact leaf :dependency-plans []} invocation)
        independent (:plan (first (:modules leaf-bundle)))
        raw (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter leaf-path leaf-text)
        ;; Raw plans now also emit source order. Reconstruct the obsolete
        ;; printed-key order explicitly and give it a coherent checksum.
        obsolete-base (-> raw
                          (dissoc :plan-id)
                          (update-in [:functions 'packet :instructions 0 :body 0 :body 0 :else :entries]
                                     #(vec (sort-by (comp str :value :key) %))))
        obsolete (assoc obsolete-base :plan-id
                        (str "sha256:" (bootstrap/sha256-hex
                                        (pr-str (bootstrap/c-backend-canonical-value obsolete-base)))))
        inputs {:caller-resolution-artifact caller :dependency-plans [independent]}
        _ (println :map-order-phase :root-bundle)
        bundle (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter path text inputs invocation)
        root (first (filter #(= (:root-module-id bundle) (:module-id %)) (:modules bundle)))]
    (is (= :accepted (:status leaf) (:status caller)))
    (doseq [artifact [leaf caller]]
      (is (= reader-hash
             (get-in artifact [:sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact
                               :c2-reader-artifact :sh03-reader-authentication :reader-source-revision
                               :source-content-hash]))))
    (is (= [] (:routes leaf-bundle)))
    (is (= independent raw))
    (is (not= (:plan-id independent) (:plan-id obsolete)))
    (is (= independent (:plan (first (filter #(= (:artifact-id leaf) (:module-id %)) (:modules bundle))))))
    (is (= 1 (count (:routes bundle))))
    (is (= :not-checked (get-in bundle [:boundary :effects])))
    (is (= (str "sha256:" (bootstrap/sha256-hex text)) (get-in root [:plan :source :sha256])))
    (let [result (atom nil) _ (println :map-order-phase :runtime)
          output (with-out-str (reset! result (bootstrap/p15-s23-stage2-module-execute-function
                                               {:engine :map-order-test} bundle 'main [] invocation)))]
      (is (= [:v :z :a '{:inert (println "NEVER") :private (leaf/hidden :data)}] @result))
      (is (= "leaf-z\nleaf-b\nleaf-y\nleaf-a\nleaf-x\nleaf-c\nleaf-w\nleaf-d\nleaf-v\nroot-z\nroot-a\n" output)))
    (is (= :independent-raw-plan-mismatch
           (get-in (diagnostic #(bootstrap/p15-s23-stage2-compiler-artifact-plan emitter path text
                                (assoc inputs :dependency-plans [obsolete]) invocation)) [:facts :reason])))
    (let [entry-index (first (keep-indexed #(when (= (:artifact-id leaf) (:module-id %2)) %1) (:modules bundle)))
          plan-path [:modules entry-index :plan] plan (get-in bundle plan-path)
          instructions (get-in plan [:functions 'packet :instructions])
          map-path [:functions 'packet :instructions 0 :body 0 :body 0 :else]
          changed-plan (update-in plan (conj map-path :entries) #(vec (reverse %)))
          base (dissoc changed-plan :plan-id)
          changed-plan (assoc base :plan-id (str "sha256:" (bootstrap/sha256-hex (pr-str (bootstrap/c-backend-canonical-value base)))))
          changed (assoc-in bundle plan-path changed-plan)
          identity (bootstrap/p15-s23-stage2-module-identity emitter (:root-module-id bundle) (:modules changed) (:routes changed))
          forged (assoc changed :identity-input identity :bundle-id (bootstrap/reader-canonical-hash identity))
          failure (atom nil) output (with-out-str (reset! failure (diagnostic #(bootstrap/p15-s23-stage2-module-execute-function
                                                                              {:engine :map-order-test} forged 'main [] invocation))))]
      (is (seq instructions))
      (is (= :map-literal (get-in plan (conj map-path :op))))
      (is (not= (:plan-id plan) (:plan-id changed-plan)))
      (is (= :independent-raw-plan-mismatch (get-in @failure [:facts :reason])))
      (is (= "" output)))))
