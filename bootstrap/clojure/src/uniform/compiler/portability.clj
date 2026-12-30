(ns uniform.compiler.portability)

(defn- rejected [message data]
  {:artifact :uniform/portable-api-comparison
   :status :rejected
   :diagnostic {:id "RC-PORTABILITY" :message message :facts data}
   :authority :comparison-only
   :nonclaims [:target-authority :source-selection :typecheck :proof-authority]})

(def ^:private target-order
  {:jvm 0 :js-ts 1 :native 2 :silicon-i64 3 :wasm 4 :c 5})

(defn- complete-scalar-table?
  "The scalar C11 product has one root per declaration. Refuse a dropped
   clause, an extra public function or a second record shadowing an export
   before indexing the checked function table by name."
  [core mir]
  (let [order (:function-order mir)
        roots (:root-node-ids core)
        declarations (:functions core)
        functions (:functions mir)
        exports (set (:exports mir))]
    (and (vector? order) (every? symbol? order)
         (= order (:declaration-order core))
         (= (count order) (count (set order)))
         (map? declarations)
         (= (set order) (set (keys declarations)) (set (keys functions)))
         (vector? roots) (every? some? roots)
         (= (count roots) (count (set roots)))
         (= roots (mapv declarations order))
         (every? (fn [name]
                   (let [function (get functions name)
                         public? (contains? exports name)]
                     (and (= name (:name function))
                          (= (get declarations name) (:fn-id function))
                          (= public? (:exported? function))
                          (= (if public? :public :private) (:visibility function)))))
                 order))))

(defn- application-signatures
  [target application]
  (let [core (:checked-core application)
        mir (:mir-module application)
        core-report (:core-verification application)
        mir-report (:mir-verification application)
        source (:source application)
        exports (:exports mir)
        functions (:functions mir)
        expected-core-id (:artifact-id core)
        module-id (:module-id mir)]
    (cond
      (not (and (map? application)
                (= :uniform/compiler-application (:artifact application))
                (= 1 (:schema-version application))
                (= :accepted (:status application))
                (string? (:artifact-id application))))
      {:error :compiler-application-not-accepted}

      (not (and (map? source) (string? (:content-hash source))
                (map? core) (string? expected-core-id)
                (= :passed (:status core-report))
                (= :uniform-source (:semantic-authority core-report))))
      {:error :checked-core-report-missing-or-rejected}

      (not (and (map? mir) (= :uniform/mir-module (:artifact mir))
                (= expected-core-id (:source-core mir))
                (= (:exports core) (:exports mir))
                (= expected-core-id (:checked-core-artifact-id mir-report))
                (= module-id (:mir-module-id mir-report))
                (= :passed (:status mir-report))))
      {:error :checked-mir-report-does-not-bind-core-and-module}

      (not (and (= target (:source-target application))
                (= target (:source-target core))
                (= target (:source-target mir))
                (some? module-id)
                (= module-id (get-in core [:source-core-input :module]))))
      {:error :target-or-module-linkage-mismatch}

      (not (and (vector? exports) (every? symbol? exports)
                (= (count exports) (count (distinct exports)))
                (map? functions)
                (complete-scalar-table? core mir)))
      {:error :malformed-mir-export-table}

      :else
      (let [entries
            (mapv
             (fn [name]
               (let [function (get functions name)
                     params (:params function)
                     param-types (:param-types function)
                     effects (:latent-effects function)
                     throws (:throws function)
                     capabilities (:capabilities function)]
                 (when-not (and (map? function)
                                (= name (:name function))
                                (true? (:exported? function))
                                (= :public (:visibility function))
                                (vector? params) (vector? param-types)
                                (= (count params) (count param-types))
                                (some? (:returns function))
                                (set? effects) (every? keyword? effects)
                                (set? throws)
                                (set? capabilities)
                                (every? keyword? capabilities))
                   (throw (ex-info "exported MIR function lacks a checked public signature"
                                   {:name name :target target})))
                 {:name name
                  :parameter-types param-types
                  :result-type (:returns function)
                  :arity (count params)
                  :latent-effects effects
                  :throws throws
                  :capabilities capabilities}))
             exports)]
        {:target target
         :source-content-hash (:content-hash source)
         :module-id module-id
         :application-id (:artifact-id application)
         :signatures (vec (sort-by (comp str :name) entries))}))))

(defn- uniform-api-comparison [results]
  (try
    ((requiring-resolve 'uniform.reader.selectors/project!)
     'rc-compare-apis
     [(mapv (fn [result]
              {:target (:target result) :exports (:signatures result)})
            results)])
    (catch clojure.lang.ExceptionInfo error
      (or (:result (ex-data error))
          {:status :rejected
           :id (or (:id (ex-data error)) "RC-PORTABILITY")
           :message (.getMessage error)
           :facts (ex-data error)}))))

(defn compare-portable-checked-applications
  "Compare public signatures from checked compiler applications.

  `declared-targets` is an input from an independently authorized module
  analysis path; this comparison product never grants that authority."
  [declared-targets applications-by-target]
  (let [targets (when (and (set? declared-targets) (seq declared-targets)
                           (every? keyword? declared-targets))
                  (vec (sort-by (juxt #(get target-order % 100) str)
                                declared-targets)))]
    (cond
      (nil? targets)
      (rejected "portable comparison requires a non-empty set of target keywords"
                {:declared-targets declared-targets})

      (not (and (map? applications-by-target)
                (= (set targets) (set (keys applications-by-target)))))
      (rejected "checked applications must cover exactly the declared target set"
                {:declared-targets targets
                 :application-targets (when (map? applications-by-target)
                                        (vec (sort-by str (keys applications-by-target))))})

      :else
      (let [results (mapv (fn [target]
                            (try
                              (application-signatures target
                                                      (get applications-by-target target))
                              (catch clojure.lang.ExceptionInfo error
                                {:target target :error :export-signature-invalid
                                 :facts (ex-data error)})))
                          targets)
            errors (filterv :error results)
            source-hashes (set (map :source-content-hash results))
            module-ids (set (map :module-id results))]
        (cond
          (seq errors)
          (rejected "one or more target applications are not genuinely checked or lack a public signature"
                    {:target-errors errors})

          (not= 1 (count source-hashes))
          (rejected "portable API applications do not share one source content hash"
                    {:source-content-hashes (vec source-hashes)})

          (not= 1 (count module-ids))
          (rejected "portable API applications do not identify one source module"
                    {:module-ids (vec module-ids)})

          :else
          (let [comparison (uniform-api-comparison results)]
            (if (= :accepted (:status comparison))
              {:artifact :uniform/portable-api-comparison
               :status :accepted
               :authority :comparison-only
               :source-content-hash (first source-hashes)
               :module-id (first module-ids)
               :declared-targets targets
               :checked-applications (mapv #(select-keys % [:target :application-id]) results)
               :public-api-signatures (:signatures comparison)
               :uniform-comparison comparison
               :nonclaims [:target-authority :source-selection :typecheck :proof-authority]}
              (rejected (or (:message comparison)
                            "exported names, types, arities, effects, or capabilities differ by target")
                        {:uniform-comparison comparison}))))))))
