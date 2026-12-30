;; This final adapter intentionally replaces the earlier legacy compiler binding.
#_{:clj-kondo/ignore [:redefined-var]}


(defn compiler-c4-macro-source-artifact
 [source-path source-text]
 (uniform.macro/compile-source
  source-path
  source-text
  ^{:line 148, :column 101}
  (macro-stage-operations)))

(defn- compiler-c4-selected-file-artifact
  [path]
  (let [{:keys [c2 text selection]} (compiler-current-file-input path)]
    (if-not selection
      (compiler-c4-macro-source-artifact path text)
      (let [invocation (stage2-runtime-current-reader-invocation)
            syntax (compiler-current-file-syntax path text c2 invocation)
            records (c2-reader-artifact-top-level-records c2)
            forms (mapv :form records)
            _ (validate-ns-syntax! path forms)
            module (parse-module path forms)]
        (c4-macro-validate-overrides! path (c4-macro-source-overrides module))
        ;; Use the same current SH05 expansion that feeds SH06. Restrict
        ;; this compatibility view to SH05 forms. It confers no compiler
        ;; self-hosting credit. User macros still require native C4 replay.
        (if (and (every? #(and (seq? %) (contains? '#{defn ns def} (first %))) forms)
                 (not-any? sh05-form-contains-legacy-macro-position? forms))
          (sh05-c4-compatibility-artifact
           path (sh05-macro-artifact-from-c3-artifact
                 path syntax invocation :development-current))
          (compiler-c4-native-source-artifact path text records syntax))))))
