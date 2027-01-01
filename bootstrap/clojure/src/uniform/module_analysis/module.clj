(ns uniform.module-analysis.module)

(defn- reader-destination
  "Read the destination only when this source has a genuine R2 receipt.

  A bound build descriptor alone cannot authorize an R1 source."
  [source-path ns-form]
  (when-let [conditionals-ns (find-ns 'uniform.reader.conditionals)]
    (when-let [selected-destination-for-var
               (ns-resolve conditionals-ns 'selected-destination-for)]
      (selected-destination-for-var source-path ns-form))))

(defn- destination-descriptor-valid? [descriptor]
  (and (map? descriptor)
       (= #{:schema-version :registry :target :platforms :locked?}
          (set (keys descriptor)))
       (= 1 (:schema-version descriptor))
       (= "uniform.platforms/1" (:registry descriptor))
       (keyword? (:target descriptor))
       (map? (:platforms descriptor))
       (every? keyword? (keys (:platforms descriptor)))
       (every? #(or (nil? %) (string? %)) (vals (:platforms descriptor)))
       (boolean? (:locked? descriptor))))

(def ^:private target-order
  {:jvm 0 :js-ts 1 :native 2 :silicon-i64 3 :wasm 4 :c 5})

(def ^:private checked-scalar-targets #{:jvm :js-ts})

(defn- ordered-targets [targets]
  (vec (sort-by (juxt #(get target-order % 100) str) targets)))

(defn- reject-legacy-target-declarations!
  [source-path ns-form destination fail! source-span]
  (let [clauses (drop 2 ns-form)
        singular (filterv #(and (seq? %) (= :target (first %))) clauses)
        plural (filterv #(and (seq? %) (= :targets (first %))) clauses)]
    (when (or (> (count singular) 1) (> (count plural) 1))
      (fail! "U01-TARGET-DUPLICATE-CLAUSE"
             "legacy source target declarations must not be repeated"
             {:source-span (source-span source-path 0)
              :singular-count (count singular)
              :plural-count (count plural)
              :remediation "Use one singular target declaration on the legacy path."}))
    (when (and (seq singular) (seq plural))
      (fail! "U01-TARGET-CONFLICT"
             "source cannot declare both singular and plural targets"
             {:source-span (source-span source-path 0)
              :singular-count (count singular)
              :plural-count (count plural)
              :remediation "Use one source-owned target policy declaration."}))
    (when (and (seq plural) (nil? destination))
      (fail! "U01-TARGET-LEGACY-PLURAL"
             "plural target declarations require the target-policy admission entrypoint"
             {:source-span (source-span source-path 0)
              :plural-count (count plural)
              :remediation "Use a validated R2 destination build or the policy-only target admission entrypoint."}))))

(defn- target-selection
  [source-path clause-map destination supported-targets
   bootstrap-target-supported? fail! source-span]
  (let [singular-values (get clause-map :target)
        plural-values (get clause-map :targets)
        singular-target (first (first singular-values))
        plural-targets (first (first plural-values))]
    (when (and destination (not (destination-descriptor-valid? destination)))
      (fail! "RC-DESCRIPTOR"
             "R2 destination descriptor is malformed at module admission"
             {:source-span (source-span source-path 0)
              :descriptor destination
              :remediation "Use the registered validated destination descriptor."}))
    (if (seq plural-values)
      (let [declared (when (set? plural-targets) plural-targets)
            requested (:target destination)
            checked-targets (set (filter #(contains? checked-scalar-targets %)
                                          supported-targets))
            unsupported (when declared
                          (vec (remove #(and (contains? checked-scalar-targets %)
                                             (contains? supported-targets %)
                                             (bootstrap-target-supported? %))
                                       declared)))]
        (when-not (and (set? plural-targets)
                       (seq plural-targets)
                       (every? keyword? plural-targets))
          (fail! "RC-TARGET"
                 "portable target declaration must be a non-empty set of target keywords"
                 {:source-span (source-span source-path 0)
                  :declared-targets plural-targets
                  :remediation "Declare a non-empty set of registered backend targets."}))
        (when (seq unsupported)
          (fail! "RC-UNSUPPORTED"
                 "portable target declaration includes a target without checked scalar support"
                 {:source-span (source-span source-path 0)
                  :unsupported-targets (ordered-targets unsupported)
                  :supported-targets (ordered-targets checked-targets)
                  :remediation "Remove targets without checked scalar support before selecting them."}))
        (when-not (contains? declared requested)
          (fail! "RC-TARGET"
                 "requested destination target is outside the portable module authorization"
                 {:source-span (source-span source-path 0)
                  :requested-target requested
                  :declared-targets (ordered-targets declared)
                  :descriptor destination
                  :remediation "Add the destination target to the unconditional :targets declaration."}))
        {:target requested
         :declared-targets (ordered-targets declared)
         :target-authorization {:kind :portable-target-set
                                :declared-targets (vec (sort-by str declared))
                                :selected-target requested
                                :registry (:registry destination)
                                :descriptor destination}})
      (let [source-target (or singular-target :jvm)
            requested (:target destination)]
        (when (and destination (not= source-target requested))
          (fail! "RC-TARGET"
                 "requested destination target differs from the unconditional source target"
                 {:source-span (source-span source-path 0)
                  :source-target source-target
                  :requested-target requested
                  :descriptor destination
                  :remediation "Use a destination authorized by the unconditional :target declaration."}))
        (when (and destination
                   (not (and (contains? supported-targets source-target)
                             (bootstrap-target-supported? source-target))))
          (fail! "RC-UNSUPPORTED"
                 "source target is not supported by the selected bootstrap backend"
                 {:source-span (source-span source-path 0)
                  :target source-target
                  :supported-targets supported-targets
                  :descriptor destination
                  :remediation "Select a target supported by the active compiler backend."}))
        (cond-> {:target source-target}
          destination
          (assoc :declared-targets [source-target]
                 :target-authorization
                 {:kind (if singular-target :singular-target :legacy-default)
                  :declared-targets [source-target]
                  :selected-target source-target
                  :registry (:registry destination)
                  :descriptor destination}))))))

(defn parse-module
  [{:keys [require-ns parse-clause single-clause-value clause-args
           parse-dependencies fail! source-span known-source-profiles
           supported-profiles supported-targets bootstrap-target-supported?]}
   source-path forms]
  (let [ns-form (require-ns source-path forms)
        destination (reader-destination source-path ns-form)
        _ (reject-legacy-target-declarations!
           source-path ns-form destination fail! source-span)
        module-name (second ns-form)
        clauses (map #(parse-clause source-path %) (drop 2 ns-form))
        clause-map (reduce (fn [acc [k v]] (update acc k (fnil conj []) v))
                           {} clauses)
        active-profile-values (get clause-map :profile)
        library-profile-values (get clause-map :profiles)
        profile (first (single-clause-value source-path clause-map :profile true))
        selected-target (target-selection source-path clause-map destination
                                          supported-targets
                                          bootstrap-target-supported? fail! source-span)
        target (:target selected-target)
        effects (or (first (single-clause-value source-path clause-map :effects false))
                    #{})
        capabilities (or (first (single-clause-value source-path clause-map
                                                     :capabilities false))
                         #{})
        requires (parse-dependencies source-path :require
                                     (clause-args clause-map :requires))
        imports (parse-dependencies source-path :import
                                    (clause-args clause-map :imports))
        exports (or (first (single-clause-value source-path clause-map :exports false))
                    [])
        safety (or (first (single-clause-value source-path clause-map :safety false))
                   :safe)
        providers (or (first (single-clause-value source-path clause-map
                                                  :providers false))
                      [])
        metadata (or (first (single-clause-value source-path clause-map :metadata false))
                     {})
        docs (or (first (single-clause-value source-path clause-map :doc false)) nil)]
    (when (or (> (count active-profile-values) 1)
              (and (seq active-profile-values) (seq library-profile-values))
              (seq library-profile-values))
      (fail! "L3-PROFILE-MULTIPLE"
             "stage0 implementation namespaces must declare exactly one active profile"
             {:source-span (source-span source-path 0)
              :profile-clauses active-profile-values
              :profiles-clauses library-profile-values
              :remediation "Use one (:profile p) clause for stage0 implementation modules."}))
    (when-not (symbol? module-name)
      (fail! "L3-NS-MISSING" "namespace name must be a symbol"
             {:source-span (source-span source-path 0)
              :remediation "Use a symbolic namespace name, for example hello.main."}))
    (when-not (contains? known-source-profiles profile)
      (fail! "P1-PROFILE-UNSUPPORTED"
             "stage0 bootstrap does not know this source profile"
             {:source-span (source-span source-path 0)
              :profile profile :known known-source-profiles
              :supported supported-profiles
              :remediation "Use a known source profile such as :hosted, :core, or :kernel."}))
    (when-not (bootstrap-target-supported? target)
      (fail! "B1-TARGET-UNSUPPORTED"
             "stage0 bootstrap does not support this requested target"
             {:source-span (source-span source-path 0)
              :target target :supported supported-targets
              :remediation "Use a target enabled by the selected bootstrap backend."}))
    ;; Target recognition does not grant hosted interop. The implemented
    ;; JavaScript source route is the checked scalar application; Uniform
    ;; C6-C11 still checks every source operation, binding and semantic fact.
    (when (and (= :js-ts target)
               (not (and (= :hosted profile) (= :safe safety)
                         (= #{} capabilities)
                         (contains? #{#{} #{:error/raise}} effects)
                         (= [] providers)
                         (or (= :portable-target-set
                                (get-in selected-target [:target-authorization :kind]))
                             (and (= [] requires) (= [] imports))))))
      (fail! "B1-TARGET-UNSUPPORTED"
             "JavaScript source requires the hosted safe scalar policy"
             {:source-span (source-span source-path 0)
              :target target :profile profile :safety safety
              :supported supported-targets
              :missing-fact :hosted-safe-scalar-js-source-policy
              :remediation "Use hosted safe scalar source without imports, providers or external capabilities."}))
    (cond->
     {:module module-name :source-path source-path :profile profile :target target
     :effects effects :capabilities capabilities :requires requires
     :imports imports :exports exports :safety safety :providers providers
     :metadata metadata :doc docs :forms (vec (rest forms))}
      (:declared-targets selected-target)
      (assoc :declared-targets (:declared-targets selected-target)
             :target-authorization (:target-authorization selected-target)))))
