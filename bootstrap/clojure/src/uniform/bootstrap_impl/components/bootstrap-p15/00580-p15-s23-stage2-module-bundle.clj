(declare p15-s23-application-source-snapshot!
         compiler-c5-resolution-source-artifact)

(def p15-s23-stage2-module-boundary
  {:revision-status :development-unadmitted :compiled-by :clojure-stage0-seed
   :execution :clojure-stage2-interpreter :routing-owner :clojure-stage0-seed
   :effects :not-checked :self-hosted? false
   :pending [:checked-imported-user-calls :body-effects :module-initialization :target-lowering :migration]})

(defn p15-s23-stage2-module-routes [caller callees]
  (let [bindings (into {} (map (juxt :binding-id identity) (get-in caller [:artifact :binding-table :bindings])))
        ns-bindings-by-name (group-by :name (filter #(= :namespace (:binding-class %)) (vals bindings)))
        syntax-by-id (group-by :syntax/id (:syntax caller))
        resolutions (into {} (map (juxt :syntax-id identity)
                                  (get-in caller [:artifact :uniform-resolution-boundary :resolved-analysis :resolution-table])))
        refs (get-in caller [:request :references])
        refs-by-span (group-by p15-s23-stage2-reference-owner-span refs)
        map-order-owners (into #{} (map ffirst) (:map-order caller))
        callees (into {} (map (fn [[id callee]]
                                [id (assoc callee :p15-s23-stage2-binding-by-id
                                           (group-by :binding-id (get-in callee [:artifact :binding-table :bindings])))]))
                      callees)]
    (vec
     (mapcat
      (fn [[name definition]]
        (let [owner (p15-s23-stage2-module-one!
                     (vec (get ns-bindings-by-name name)) :caller-function-binding)
              syntax (p15-s23-stage2-module-one!
                      (vec (get syntax-by-id (:definition-syntax-id owner))) :caller-function-syntax)
              owned (vec (get refs-by-span (:span syntax)))
              imported (filterv #(= :import (:binding-class (get bindings (:binding-id (get resolutions (:syntax-id %)))))) owned)
              sites (p15-s23-stage2-module-call-sites (assoc definition :source-path (:source-path caller) :p15-s23-stage2-map-order (:map-order caller)))
              map-index (when (and (seq sites) (contains? map-order-owners name))
                          (p15-s23-stage2-module-map-reference-index caller syntax definition))
              candidates (group-by :symbol imported)
              counters (atom {})]
          (when-not (every? #(and (= :operator (:position %)) (namespace (:symbol %))) imported)
            (p15-s23-stage2-module-fail! :qualified-direct-import-calls-only {:function name}))
          (when-not (if map-index
                      (and (= (count sites) (count imported))
                           (= (set (map :syntax-id (vals map-index))) (set (map :syntax-id imported))))
                      (= (frequencies (map :symbol sites)) (frequencies (map :symbol imported))))
            (p15-s23-stage2-module-fail! :source-callsite-resolution-coverage {:function name}))
          (mapv
           (fn [{:keys [path symbol form]}]
             (let [ordinal (when-not map-index (get @counters symbol 0))
                   _ (when-not map-index (swap! counters update symbol (fnil inc 0)))
                   reference (if map-index (get map-index path) (nth (get candidates symbol) ordinal))
                   _ (when-not (= symbol (:symbol reference))
                       (p15-s23-stage2-module-fail! :map-reference-callsite-mismatch {:callsite path :symbol symbol}))
                   binding (get bindings (:binding-id (get resolutions (:syntax-id reference))))
                   callee (get callees (get-in binding [:semantic-span :ordinary-module-artifact-id]))
                   _ (when-not callee (p15-s23-stage2-module-fail! :missing-dependency-plan {:symbol symbol}))
                   original (p15-s23-stage2-module-origin! caller binding callee)
                   target (get-in callee [:functions (:name original)])
                   arity (count (:params target))
                   route {:caller-module-id (:module-id caller) :caller-function name :callsite-path path
                          :symbol symbol :reference-syntax-id (:syntax-id reference) :import-binding-id (:binding-id binding)
                          :callee-module-id (:module-id callee) :callee-binding-id (:binding-id original)
                          :callee-function (:name original) :arity arity :origin (:semantic-span binding)}]
               (when-not (= arity (count (rest form)))
                 (fail! "L2-FUNCTION-ARITY" "Compiler-artifact imported call has wrong arity"
                        {:function symbol :expected-arity arity :actual-arity (count (rest form))
                         :source-span (:source-span reference)}))
               (assoc route :route-id (reader-canonical-hash {:domain :uniform/stage2-module-route-v1 :route route})))) sites)))
      (sort-by (comp str key) (:functions caller))))))

(defn p15-s23-stage2-module-compile-call [emitter module locals form child-module]
  (let [route (get (:p15-s23-stage2-module-routes module)
                   [(:p15-s23-sh07-enclosing-function module) (:p15-s23-sh07-callsite-path module)])]
    (when-not (= (:symbol route) (first form))
      (p15-s23-stage2-module-fail! :compiled-callsite-symbol {}))
    {:op :compiler-module-call :route-id (:route-id route) :function (first form)
     :caller-function (:caller-function route) :callsite-path (:callsite-path route)
     :args (mapv (fn [index arg] (p15-s23-stage2-seed-compile-expr emitter (child-module index) locals arg))
                 (range 1 (count form)) (rest form))}))

(defn p15-s23-stage2-module-instruction-children [instruction]
  (case (:op instruction)
    (:println :builtin-call :function-call :compiler-module-call :recur) (:args instruction)
    :do (:body instruction)
    :throw [(:value instruction)]
    :if [(:test instruction) (:then instruction) (:else instruction)]
    (:let :loop) (concat (map :expr (:bindings instruction)) (:body instruction))
    (:vector-literal :set-literal) (:items instruction)
    :map-literal (mapcat (juxt :key :value) (:entries instruction))
    []))

(defn p15-s23-stage2-module-instructions [plan]
  (loop [pending (vec (mapcat :instructions (vals (:functions plan)))) result []]
    (if (empty? pending) result
      (let [instruction (peek pending)]
        (when (or (some #(contains? instruction %) [:external-link :compiler-internal-caller :compiler-internal-provenance
                                                  :source-authority :special-role :p15-s23-sh07-source-authority])
                  (= 'sh07-b51-admitted-executable-carrier-validation? (:function instruction)))
          (p15-s23-stage2-module-fail! :admission-instruction-forbidden {}))
        (when (= :throw (:op instruction)) (p15-s23-stage2-module-fail! :single-source-throw-only {}))
        (recur (into (pop pending) (p15-s23-stage2-module-instruction-children instruction)) (conj result instruction))))))

(defn p15-s23-stage2-module-entry [source plan]
  (p15-s23-stage2-module-instructions plan)
  {:module-id (:module-id source) :resolution-artifact (:artifact source)
   :plan plan :exports (p15-s23-stage2-module-exports source)})

(defn p15-s23-stage2-module-identity [emitter root entries routes]
  {:domain :uniform/stage2-compiler-artifact-module-bundle-v1 :root-module-id root
   :emitter emitter :boundary p15-s23-stage2-module-boundary :routes routes
   :modules (mapv (fn [entry]
                    {:module-id (:module-id entry) :plan-id (get-in entry [:plan :plan-id])
                     :module (get-in entry [:resolution-artifact :uniform-resolution-boundary :resolved-analysis :module-contract])
                     :exports (mapv #(dissoc % :source-span) (:exports entry))}) entries)})

(declare sh06-resolution-carrier-validation p15-s23-sh02-sha256-id?)

(defn p15-s23-stage2-module-closure [artifact]
  ;; DATA preflight and deduplication only; module-source still freshly verifies
  ;; every unique artifact, including its retained C5 dependency verification.
  (when-not (= :passed (:status (sh06-resolution-carrier-validation artifact)))
    (p15-s23-stage2-module-fail! :bounded-module-artifact-carrier {}))
  (let [enqueue
        (fn [[pending seen] children]
          (when-not (vector? children)
            (p15-s23-stage2-module-fail! :bounded-module-dependencies {}))
          (reduce
           (fn [[pending seen] child]
             (let [id (:artifact-id child)]
               (when-not (p15-s23-sh02-sha256-id? id)
                 (p15-s23-stage2-module-fail! :module-artifact-id-required {}))
               (if-let [previous (get seen id)]
                 (do (when-not (= previous child)
                       (p15-s23-stage2-module-fail! :conflicting-module-artifact {:module-id id}))
                     [pending seen])
                 [(conj pending child) (assoc seen id child)])))
           [pending seen] children))]
    (loop [[pending seen] (enqueue [[] {}] [artifact])]
      (if (empty? pending)
        (into [artifact] (map second) (sort-by key (dissoc seen (:artifact-id artifact))))
        (let [current (peek pending)
              children (get-in current [:uniform-resolution-boundary :module-inputs :module-artifacts])]
          (recur (enqueue [(pop pending) seen] children)))))))

(defn p15-s23-stage2-module-route-index [routes]
  (let [index (into {} (map (fn [r] [[(:caller-function r) (:callsite-path r)] r]) routes))]
    (when-not (= (count routes) (count index)) (p15-s23-stage2-module-fail! :duplicate-callsite-route {}))
    index))

(defn p15-s23-stage2-module-bundle
  ([emitter source-path source-text inputs]
   (p15-s23-stage2-module-bundle emitter source-path source-text inputs nil))
  ([emitter source-path source-text inputs reader-invocation]
   (when-not (and (map? inputs) (= #{:caller-resolution-artifact :dependency-plans} (set (keys inputs)))
                  (vector? (:dependency-plans inputs)))
     (p15-s23-stage2-module-fail! :closed-module-inputs-required {}))
   (let [artifacts (p15-s23-stage2-module-closure (:caller-resolution-artifact inputs))
         plans (:dependency-plans inputs)
         _ (when-not (and (= (dec (count artifacts)) (count plans))
                          (= (count plans) (count (set (map :plan-id plans)))))
             (p15-s23-stage2-module-fail! :source-emitter-or-dependency-set {}))
         sources (if (some? reader-invocation)
                   (mapv #(p15-s23-stage2-module-source % reader-invocation) artifacts)
                   (mapv p15-s23-stage2-module-source artifacts))
        caller (first sources) callees (subvec sources 1)]
    (when-not (and (= source-path (:source-path caller)) (= source-text (:source-text caller))
                   (= emitter (:emitter (c-backend-stage2-plan-emitter-source-rule! source-path :jvm)))
                   (= (count callees) (count plans) (count (set (map :module-id callees))))
                   (= (count sources) (count (set (map #(get-in % [:module :namespace]) sources)))
                      (count (set (map :source-path sources)))))
      (p15-s23-stage2-module-fail! :source-emitter-or-dependency-set {}))
    (doseq [source sources] (p15-s23-stage2-module-shadowing-check! source emitter))
    (let [by-id (into {} (map (juxt :module-id identity) sources))
          routes (reduce (fn [result source]
                           (into result (p15-s23-stage2-module-routes source by-id))) [] sources)
          indexes (into {} (map (fn [source]
                                  [(:module-id source)
                                   (p15-s23-stage2-module-route-index
                                    (filterv #(= (:module-id source) (:caller-module-id %)) routes))]) sources))
          dependencies
          (mapv (fn [source]
                  (let [actual (p15-s23-stage2-module-one!
                                (filterv #(= (get-in % [:module :module]) (get-in source [:module :namespace])) plans)
                                :unique-independent-module-plan)
                        expected (p15-s23-stage2-compiler-artifact-plan-raw
                                  emitter (:source-path source) (:source-text source) (get indexes (:module-id source)) (:map-order source))]
                    (when-not (= actual expected)
                      (p15-s23-stage2-module-fail! :independent-raw-plan-mismatch {:module-id (:module-id source)}))
                    (p15-s23-stage2-module-entry source actual))) callees)
          plan (p15-s23-stage2-compiler-artifact-plan-raw emitter source-path source-text (get indexes (:module-id caller)) (:map-order caller))
          entries (vec (sort-by :module-id (conj dependencies (p15-s23-stage2-module-entry caller plan))))
          identity (p15-s23-stage2-module-identity emitter (:module-id caller) entries routes)]
       {:kind :uniform/stage2-compiler-artifact-module-bundle :schema-version 1 :root-module-id (:module-id caller)
        :emitter emitter :modules entries :routes routes :identity-input identity
        :bundle-id (reader-canonical-hash identity) :boundary p15-s23-stage2-module-boundary}))))

(defn p15-s23-stage2-module-validate-bundle!
  ([bundle]
   (p15-s23-stage2-module-validate-bundle! bundle nil))
  ([bundle reader-invocation]
  (when-not (and (map? bundle) (= #{:kind :schema-version :root-module-id :emitter :modules :routes :identity-input :bundle-id :boundary}
                                 (set (keys bundle)))
                 (= :uniform/stage2-compiler-artifact-module-bundle (:kind bundle)) (= 1 (:schema-version bundle))
                 (vector? (:modules bundle)) (<= 1 (count (:modules bundle)))
                 (vector? (:routes bundle))
                 (every? #(and (map? %) (= #{:module-id :resolution-artifact :plan :exports} (set (keys %)))) (:modules bundle)))
    (p15-s23-stage2-module-fail! :closed-module-bundle-required {}))
  (let [root (p15-s23-stage2-module-one! (filterv #(= (:module-id %) (:root-module-id bundle)) (:modules bundle)) :root-module)
        c5 (:resolution-artifact root)
        path (get-in c5 [:provenance :source-path])
        text (c2-reader-artifact-source-text path
               (get-in c5 [:sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact :c2-reader-artifact]))
        inputs {:caller-resolution-artifact c5
                :dependency-plans (mapv :plan (remove #(= (:module-id %) (:root-module-id bundle)) (:modules bundle)))
                }
        expected (if (some? reader-invocation)
                   (p15-s23-stage2-module-bundle (:emitter bundle) path text inputs reader-invocation)
                   (p15-s23-stage2-module-bundle (:emitter bundle) path text inputs))]
    (when-not (= expected bundle) (p15-s23-stage2-module-fail! :module-bundle-reconstruction-mismatch {}))
    bundle)))

(defn p15-s23-stage2-module-bundle-from-selected-sources
  "Build the development Stage2 module bundle from R2-selected source files.

  `provider-path-for` is called only for Uniform namespaces present in
  selected :requires clauses. Foreign :imports remain authenticated C5
  interop edges and do not request Uniform module sources. Required source is
  snapshotted through the existing
  source owner and reverified by C5 and Stage2 module construction. This is
  the unadmitted seed module route, not checked scalar import support."
  [emitter root-path destination provider-path-for reader-invocation]
  (when-not (and (string? root-path)
                 (map? destination)
                 (= :jvm (:target destination))
                 (fn? provider-path-for)
                 (map? reader-invocation)
                 (string? (:reader-source-path reader-invocation)))
    (p15-s23-stage2-module-fail! :selected-source-request-required
                                 {:source-path root-path
                                  :target (:target destination)}))
  ((requiring-resolve 'uniform.reader.conditionals/with-destination)
   destination
   (fn []
     (let [loaded (atom {})
           loading (atom #{})
           provider-paths (atom {})
           target (:target destination)
           read-module
           (fn [source-path expected-namespace]
             (let [snapshot (p15-s23-application-source-snapshot! source-path)
                   path (:path snapshot)
                   text (:text snapshot)
                   forms (mapv :form (read-source-form-records path text))
                   module (parse-module path forms)
                   namespace (:module module)]
               (when (and expected-namespace (not= expected-namespace namespace))
                 (p15-s23-stage2-module-fail!
                  :provider-namespace-mismatch
                  {:source-path path :expected-namespace expected-namespace
                   :actual-namespace namespace}))
               (when-not (= target (:target module))
                 (p15-s23-stage2-module-fail!
                  :selected-provider-target-mismatch
                  {:source-path path :namespace namespace
                   :requested-target target :provider-target (:target module)}))
               {:path path :text text :module module}))
           load-module
           (fn load-module [source-path expected-namespace]
             (let [{:keys [path text module]} (read-module source-path expected-namespace)
                   namespace (:module module)]
               (if-let [previous (get @loaded namespace)]
                 (do
                   (when-not (= path (get-in previous [:provenance :source-path]))
                     (p15-s23-stage2-module-fail!
                      :provider-namespace-path-conflict
                      {:namespace namespace
                       :first-path (get-in previous [:provenance :source-path])
                       :next-path path}))
                   previous)
                 (do
                   (when (contains? @loading namespace)
                     (p15-s23-stage2-module-fail! :selected-module-cycle
                                                 {:namespace namespace :source-path path}))
                   (swap! loading conj namespace)
                   (try
                   (let [dependencies (vec (distinct (map :module (:requires module))))
                           dependency-artifacts
                           (mapv (fn [dependency]
                                   (let [provider-path
                                         (if (contains? @provider-paths dependency)
                                           (get @provider-paths dependency)
                                           (let [resolved (provider-path-for
                                                           {:module dependency :target target
                                                            :requester namespace})]
                                             (swap! provider-paths assoc dependency resolved)
                                             resolved))]
                                     (when-not (and (string? provider-path) (seq provider-path))
                                       (p15-s23-stage2-module-fail!
                                        :selected-provider-path-required
                                        {:source-path path :namespace namespace
                                         :dependency dependency :target target}))
                                     (load-module provider-path dependency)))
                                 dependencies)
                           module-inputs {:artifact :uniform/sh06-module-inputs
                                          :schema-version 1
                                          :module-artifacts dependency-artifacts}
                           artifact (compiler-c5-resolution-source-artifact
                                     path text module-inputs
                                     (:reader-source-path reader-invocation)
                                     reader-invocation)
                           authenticated-module
                           (get-in artifact
                                   [:uniform-resolution-boundary
                                    :authenticated-resolution-request :module])
                           selected-dependencies
                           (mapv #(select-keys % [:module :kind :alias])
                                 (concat (:requires module) (:imports module)))
                           authenticated-dependencies
                           (mapv (fn [edge]
                                   {:module (:to edge)
                                    :alias (get-in edge [:semantic-span :alias])})
                                 (get-in artifact [:dependency-graph :edges]))
                           selected-dependency-edges
                           (mapv #(select-keys % [:module :alias]) selected-dependencies)]
                       (when-not (and (= :accepted (:status artifact))
                                      (= (select-keys module [:module :profile :target])
                                         {:module (:namespace authenticated-module)
                                          :profile (:profile authenticated-module)
                                          :target (:target authenticated-module)})
                                      (= selected-dependency-edges authenticated-dependencies))
                         (p15-s23-stage2-module-fail!
                          :selected-c5-module-mismatch
                          {:source-path path :namespace namespace
                           :selected-dependencies selected-dependencies
                           :authenticated-dependencies authenticated-dependencies
                           :artifact-status (:status artifact)}))
                       (swap! loaded assoc namespace artifact)
                       artifact)
                     (finally (swap! loading disj namespace)))))))
           plans (atom {})
           planning (atom #{})
           plan-for
           (fn plan-for [artifact]
             (let [id (:artifact-id artifact)]
               (if-let [plan (get @plans id)]
                 plan
                 (do
                   (when (contains? @planning id)
                     (p15-s23-stage2-module-fail! :selected-module-cycle
                                                 {:module-id id}))
                   (swap! planning conj id)
                   (try
                     (let [closure (p15-s23-stage2-module-closure artifact)
                           dependency-plans (mapv plan-for (rest closure))
                           source (p15-s23-stage2-module-source artifact reader-invocation)
                           plan (if (seq dependency-plans)
                                  (let [bundle
                                        (p15-s23-stage2-module-bundle
                                         emitter (:source-path source) (:source-text source)
                                         {:caller-resolution-artifact artifact
                                          :dependency-plans dependency-plans}
                                         reader-invocation)]
                                    (:plan
                                     (p15-s23-stage2-module-one!
                                      (filterv #(= id (:module-id %)) (:modules bundle))
                                      :selected-module-plan)))
                                  (p15-s23-stage2-compiler-artifact-plan-raw
                                   emitter (:source-path source) (:source-text source)
                                   nil (:map-order source)))]
                       (swap! plans assoc id plan)
                       plan)
                     (finally (swap! planning disj id)))))))
           root-artifact (load-module root-path nil)
           artifacts (p15-s23-stage2-module-closure root-artifact)
           dependency-plans (mapv plan-for (subvec artifacts 1))
           root-source (p15-s23-stage2-module-source root-artifact reader-invocation)]
       (when-not (= (count dependency-plans) (dec (count artifacts)))
         (p15-s23-stage2-module-fail! :selected-provider-plan-coverage
                                      {:artifact-count (count artifacts)
                                       :plan-count (count dependency-plans)}))
       (p15-s23-stage2-module-bundle
        emitter (:source-path root-source) (:source-text root-source)
        {:caller-resolution-artifact root-artifact
         :dependency-plans dependency-plans}
        reader-invocation)))))

(defn p15-s23-stage2-module-validate-selected-bundle!
  "Reconstruct a selected Stage2 bundle under the same R2 destination."
  [bundle destination reader-invocation]
  (when-not (and (map? destination) (= :jvm (:target destination)))
    (p15-s23-stage2-module-fail! :selected-source-request-required
                                 {:target (:target destination)}))
  ((requiring-resolve 'uniform.reader.conditionals/with-destination)
   destination
   #(p15-s23-stage2-module-validate-bundle! bundle reader-invocation)))
