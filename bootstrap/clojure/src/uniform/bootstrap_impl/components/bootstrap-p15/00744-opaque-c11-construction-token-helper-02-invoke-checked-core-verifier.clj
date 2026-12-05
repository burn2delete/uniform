(def ^:private __uniform_bootstrap_lexical_119416_invoke-checked-core-verifier
  (let [opaque-c11-upstream-diagnostic-owner (nth __uniform_bootstrap_lexical_values_119416 1)
        invoke-checked-core-verifier! __uniform_bootstrap_lexical_119416_invoke-checked-core-verifier]
    (fn invoke-checked-core-verifier!
      ([checked-core context ingress-mode boundary-prefix]
       (invoke-checked-core-verifier! checked-core context ingress-mode boundary-prefix 1))
      ([checked-core context ingress-mode boundary-prefix version]
      (let [boundary
            (fn [suffix]
              (keyword (str (name boundary-prefix) "-" suffix)))]
        (binding [*p15-s23-c11-upstream-diagnostic-owner*
                  opaque-c11-upstream-diagnostic-owner]
          (try
            (when (and (contains? #{2 3} version) (not= :uniform-source-pure ingress-mode))
              (p15-s23-c11-mir-require! false "C11-MODULE" (:source-path context) {}
               :current-core-pure-ingress-only))
            (case ingress-mode
              :uniform-source-pure
              (if (contains? #{2 3} version)
                (p15-s23-stage2-uniform-checked-core-verification-report
                 checked-core context {:interface :uniform/c6-c10 :version version})
                (p15-s23-stage2-uniform-checked-core-verification-report
                 checked-core context))

              :effectful-reference
              (p15-s23-stage2-closed-checked-core-verification-report
               checked-core context))
            (catch InterruptedException interrupted
              (.interrupt (Thread/currentThread))
              (throw interrupted))
            (catch StackOverflowError error
              (p15-s23-c11-mir-contain-checked-core-exception!
               (:source-path context) (boundary "host-stack") error))
            (catch AssertionError error
              (p15-s23-c11-mir-contain-checked-core-exception!
               (:source-path context) (boundary "assertion") error))
            (catch LinkageError error
              (p15-s23-c11-mir-contain-checked-core-exception!
               (:source-path context) (boundary "linkage") error))
            (catch clojure.lang.ExceptionInfo exception
              (p15-s23-c11-mir-contain-checked-core-exception!
               (:source-path context) (boundary "diagnostic") exception))
            (catch Exception exception
              (p15-s23-c11-mir-contain-checked-core-exception!
               (:source-path context)
               (boundary "host-failure") exception)))))))))
