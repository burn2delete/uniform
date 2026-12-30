(ns uniform.compiler.reader-application
  "Transport the current-source constructor across a declared support matrix.
   Every input is a source file and destination. No checked program or report
   can be supplied by a caller of the compiler application."
  (:require [uniform.diagnostics :as diagnostics]
            [uniform.reader.conditionals :as reader]
            [uniform.compiler.portability :as portability]))

(defn- refusal! [path message facts]
  (diagnostics/fail! "RC-PORTABILITY" message
                     {:stage :check-module :source-span {:source path}
                      :facts facts}))

(defn recheck-owners!
  "A receipt belongs to the exact grammar, projection and registry that were
   read. Check again immediately before an authenticated backend handoff."
  [path selection]
  (when (and selection (not= (:owner-identities selection) (reader/identities)))
    (diagnostics/fail! "RC-DESCRIPTOR" "Reader owners have changed since selection."
                       {:stage :target-selection :source-span {:source path}
                        :facts {:descriptor (:descriptor selection)}})))

(defn check-selection!
  [path before after source-target]
  (when (or before after)
    (when-not (and before after (:identity after) (:selected-projection-id after)
                     (:source-artifact-id after)
                     (= source-target (get-in after [:descriptor :target]))
                     (= (reader/selection-key before) (reader/selection-key after)))
        (diagnostics/fail! "RC-TARGET"
                           "Reader and checked application must use the same selected occurrences."
                           {:stage :check-module :source-span {:source path}
                            :facts {:source-target source-target
                                    :descriptor (:descriptor before)
                                    :replay-descriptor (:descriptor after)}}))
    (recheck-owners! path after)))

(defn coverage!
  "Complete only a local matrix. An explicit lock cannot infer another target."
  [path {:keys [descriptor declared-targets]}]
  (let [requested (or (seq (reader/destinations)) [descriptor])
        supplied (set (map :target requested))
        missing (sort-by str (remove supplied declared-targets))]
    (when (or (not= descriptor (first requested))
              (some #(not (contains? declared-targets %)) supplied)
              (and (:locked? descriptor) (seq missing)))
      (refusal! path "Supply the requested destination first and cover every declared target."
                {:required-targets declared-targets
                 :destinations (vec requested) :missing-targets (vec missing)}))
    (into (vec requested) (map #(reader/validate-destination!
                                 (reader/local-destination %) :local)) missing)))

(defn- configuration [application]
  (let [selection (:reader-selection application)]
    {:descriptor (:descriptor selection)
     :source-hash (:source-hash selection)
     :checked-core-id (get-in application [:checked-core :artifact-id])
     :application-id (:artifact-id application)
     :decisions (mapv #(select-keys % [:form-id :index :inserted])
                      (:decisions selection))}))

(defn- compare! [path declared applications]
  (let [result (portability/compare-portable-checked-applications declared applications)]
    (when-not (= :accepted (:status result))
      (refusal! path (get-in result [:diagnostic :message])
                (assoc (get-in result [:diagnostic :facts])
                       :compared-destinations
                       (into {} (map (fn [[target application]]
                                       [target (get-in application [:reader-selection :descriptor])]))
                             applications))))
    (:public-api-signatures result)))

(defn- check-other! [path owners descriptor construct!]
  (let [mode (if (:locked? descriptor) :reproducible :local)
        application (reader/with-build path [descriptor] mode
                      #(construct! path nil true))]
    (when-not (and (= descriptor (get-in application [:reader-selection :descriptor]))
                   (= owners (get-in application [:reader-selection :owner-identities])))
      (refusal! path "All checked configurations must bind current reader owners."
                {:descriptor descriptor}))
    application))

(defn portable-evidence!
  "Compare one checked application per target. Then replace one member at a
   time with each extra version of that target and require the same API."
  [path primary construct!]
  (let [{:keys [declared-targets owner-identities] :as selection}
        (:reader-selection primary)
        matrix (coverage! path selection)
        applications (into [primary]
                           (map #(check-other! path owner-identities % construct!))
                           (rest matrix))
        representatives (reduce (fn [m application]
                                  (let [target (:source-target application)]
                                    (if (contains? m target) m (assoc m target application))))
                                {} applications)
        signatures (compare! path declared-targets representatives)]
    (doseq [app applications
            :let [target (:source-target app)]
            :when (not (identical? app (get representatives target)))]
      (when-not (= signatures
                   (compare! path declared-targets (assoc representatives target app)))
        (refusal! path "Public signatures differ between versions of a declared target."
                  {:descriptor (get-in app [:reader-selection :descriptor])})))
    (recheck-owners! path selection)
    {:artifact :uniform/portable-api-check
     :schema-version 1 :status :passed
     :declared-targets declared-targets
     :public-api-signatures signatures
     :configurations (mapv configuration applications)}))
