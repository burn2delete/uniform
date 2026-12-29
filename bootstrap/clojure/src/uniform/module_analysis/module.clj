(ns uniform.module-analysis.module)

(defn- reject-legacy-target-declarations!
  [source-path ns-form fail! source-span]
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
    (when (seq plural)
      (fail! "U01-TARGET-LEGACY-PLURAL"
             "plural target declarations require the target-policy admission entrypoint"
             {:source-span (source-span source-path 0)
              :plural-count (count plural)
              :remediation "Use the policy-only target admission entrypoint."}))))

(defn parse-module
  [{:keys [require-ns parse-clause single-clause-value clause-args
           parse-dependencies fail! source-span known-source-profiles
           supported-profiles supported-targets bootstrap-target-supported?]}
   source-path forms]
  (let [ns-form (require-ns source-path forms)
        _ (reject-legacy-target-declarations!
           source-path ns-form fail! source-span)
        module-name (second ns-form)
        clauses (map #(parse-clause source-path %) (drop 2 ns-form))
        clause-map (reduce (fn [acc [k v]] (update acc k (fnil conj []) v))
                           {} clauses)
        active-profile-values (get clause-map :profile)
        library-profile-values (get clause-map :profiles)
        profile (first (single-clause-value source-path clause-map :profile true))
        target (or (first (single-clause-value source-path clause-map :target false))
                   :jvm)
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
                         (= [] requires) (= [] imports) (= [] providers))))
      (fail! "B1-TARGET-UNSUPPORTED"
             "JavaScript source requires the hosted safe scalar policy"
             {:source-span (source-span source-path 0)
              :target target :profile profile :safety safety
              :supported supported-targets
              :missing-fact :hosted-safe-scalar-js-source-policy
              :remediation "Use hosted safe scalar source without imports, providers or external capabilities."}))
    {:module module-name :source-path source-path :profile profile :target target
     :effects effects :capabilities capabilities :requires requires
     :imports imports :exports exports :safety safety :providers providers
     :metadata metadata :doc docs :forms (vec (rest forms))}))
