(ns uniform.macro-expansion.artifact
  (:require [uniform.macro-expansion.collection :as collection]
            [uniform.macro-expansion.engine :as engine]
            [uniform.macro-expansion.operations :as operations]
            [uniform.macro-expansion.registry :as registry]))

(defn from-records
  [source-path source-text records module syntax builtin-macros ops]
  (let [registry-op (operations/operation ops :macro-registry
                                          (fn [m s] (registry/macro-registry m s builtin-macros ops)))
        form-op (operations/operation ops :form-op? operations/form-op?)
        expand-syntax (operations/operation ops :expand-syntax-object
                                            (fn [r m syn tr depth]
                                              (engine/expand-syntax-object r m syn tr depth ops)))
        trace (atom [])
        macro-registry (registry-op module syntax)
        raw-expanded-syntax (->> syntax
                                 (remove #(form-op 'defmacro (:form %)))
                                 (mapv #(expand-syntax macro-registry module % trace 0)))
        trace-records @trace
        expansion-records (get (meta trace) collection/expansion-records-key [])
        _ (collection/check-static-duplicates!
           (mapv :form raw-expanded-syntax)
           (fn [id message data] (operations/fail! ops id message data)))
        ;; A diagnostic hook may even name a different, existing syntax ID.
        ;; Its payload belongs only in :macro-expansion-trace.
        origins-by-syntax-id (group-by :input-syntax-id expansion-records)
        hygiene-by-syntax-id
        (reduce (fn [acc record]
                  (update acc (:input-syntax-id record) (fnil conj [])
                          {:macro (:macro record) :policy (:hygiene-policy record)}))
                {} expansion-records)
        distinct-op (operations/operation ops :distinct-by-pr-str engine/distinct-by-pr-str)
        expanded-syntax
        (mapv (fn [syntax-object]
                (let [trace-origins (mapcat :generated-origin
                                            (get origins-by-syntax-id (:syntax-id syntax-object)))
                      trace-hygiene (get hygiene-by-syntax-id (:syntax-id syntax-object))
                      form (collection/attach-node-id (:form syntax-object)
                                                      (:syntax-id syntax-object))]
                  (cond-> (assoc syntax-object :form form
                                 :source-form-id (or (:source-form-id syntax-object)
                                                     (collection/node-id form nil)))
                    (seq trace-origins)
                    (assoc :generated-origin
                           (distinct-op (concat (:generated-origin syntax-object) trace-origins)))
                    (seq trace-hygiene)
                    (assoc :hygiene (distinct-op (concat (:hygiene syntax-object) trace-hygiene))))))
              raw-expanded-syntax)
        body-forms (mapv :form (subvec expanded-syntax 1))
        macro-definitions (->> macro-registry vals distinct
                               (sort-by (comp str :identity)) vec)
        macro-entry (operations/operation ops :macro-namespace-entry registry/namespace-entry)
        build-record (operations/operation ops :macro-build-effect-record registry/build-effect-record)
        macro-entries (mapv macro-entry macro-definitions)
        ;; Diagnostic trace hooks can replace records. Only the engine's own
        ;; expansion records bind the ordered stream to its actual ancestry.
        occurrence-stream (collection/occurrence-stream expanded-syntax expansion-records
                                                         module source-text macro-registry)
        body-forms (with-meta body-forms
                     (assoc (meta body-forms) collection/occurrence-stream-key occurrence-stream))]
    {:kind :uniform/stage0-macro-artifact
     :pass {:name :macro-expansion :input :syntax-object-stream :output :expanded-syntax
            :requires [:reader :namespace-analyzer]
            :preserves [:source-spans :metadata :hygiene :profile :generated-origin
                        :ordered-occurrences :expansion-ancestry]
            :rejects ["L4-MACRO-NOT-SYNTAX" "L4-HYGIENE-CAPTURE" "L4-BUILD-EFFECT"
                      "L4-EXPANSION-DEPTH" "L4-GENERATED-PROFILE" "L4-GENERATED-UNSAFE"
                      "L4-PROVENANCE-MISSING" "C4-TRACE" "C4-COLLECTION-DUPLICATE"
                      "C2-SET"]}
     :module (select-keys module [:module :source-path :profile :target :effects
                                  :capabilities :safety :metadata])
     :macro-namespace-entries macro-entries
     :macro-build-effect-records (mapv build-record macro-definitions)
     :macro-expansion-trace trace-records
     :ordered-occurrence-stream occurrence-stream
     :diagnostic-extensions [collection/collection-duplicate-diagnostic-extension]
     :generated-origin-source-map
     (mapv #(select-keys % [:syntax-id :span :generated-origin]) expanded-syntax)
     :hygiene-marks (mapv #(select-keys % [:syntax-id :hygiene]) expanded-syntax)
     :expanded-syntax-object-stream expanded-syntax
     :expanded-forms body-forms
     :diagnostics []}))
