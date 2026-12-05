(ns c11-public-cleanup-test
  (:require [clojure.test :refer [deftest is run-tests]]
            [uniform.bootstrap :as bootstrap]))

(defn- rejection-data [thunk]
  (try
    (thunk)
    nil
    (catch clojure.lang.ExceptionInfo error
      (ex-data error))))

(deftest public-c11-closures-survive-lexical-owner-cleanup
  ;; The temporary constructor helpers are deliberately gone from the public
  ;; namespace, while the closures they created remain callable.
  (doseq [temporary '[__uniform_bootstrap_lexical_119416_construct-authenticated-c11-mir
                      __uniform_bootstrap_lexical_119416_invoke-pinned-c11-builder
                      __uniform_bootstrap_lexical_119416_authenticate-checked-core-ingress
                      __uniform_bootstrap_lexical_119416_invoke-checked-core-verifier
                      __uniform_bootstrap_lexical_119416_classify-checked-core-ingress-pair
                      __uniform_bootstrap_lexical_values_119416]]
    (is (nil? (ns-resolve 'uniform.bootstrap temporary))))
  (is (fn? bootstrap/p15-s23-stage2-c11-mir-verify!))
  (is (fn? bootstrap/p15-s23-stage2-c11-mir-authentic?))
  (is (false? (bootstrap/p15-s23-stage2-c11-mir-authentic? :foreign-carrier)))
  (let [data (rejection-data
              #(bootstrap/p15-s23-stage2-c11-mir-verify!
                nil nil {:source-path "cleanup-control.uform"}))]
    (is (= "C11-MODULE" (:id data)))
    (is (= :authenticated-checked-core-ingress-pair (:missing-fact data))))
  ;; The predicate route retains its containment behavior for a malformed
  ;; explicit call rather than exposing a cleaned lexical owner or callback.
  (is (false? (bootstrap/p15-s23-stage2-c11-mir-authentic?
               nil nil {:source-path "cleanup-control.uform"}
               {:interface :uniform/c11-mir :version 3}))))

(let [result (run-tests 'c11-public-cleanup-test)]
  (println {:scope :public-c11-closure-and-cleanup-controls
            :temporary-lexical-owners :removed
            :public-verify-and-authentic-closures :actual
            :source-authentication false :native-callback-execution false})
  (when (pos? (+ (:fail result) (:error result))) (System/exit 1)))
