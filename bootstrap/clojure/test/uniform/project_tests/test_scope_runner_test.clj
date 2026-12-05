(ns uniform.project-tests.test-scope-runner-test
  (:require [clojure.set :as set]
            [clojure.test :refer [deftest is]]
            [uniform.project-tests.scope :as scope]))

(defn- throws-message?
  [pattern thunk]
  (try
    (thunk)
    false
    (catch clojure.lang.ExceptionInfo ex
      (boolean (re-find pattern (.getMessage ex))))))

(deftest project-scopes-are-fixed-and-disjoint
  (let [language (set (scope/scope-namespaces :language))
        compiler (set (scope/scope-namespaces :compiler))
        bootstrap (set (scope/scope-namespaces :bootstrap))]
    (is (seq language))
    (is (seq compiler))
    (is (seq bootstrap))
    (is (empty? (set/intersection language bootstrap)))
    (is (every? symbol? (concat language compiler bootstrap)))))

(deftest empty-development-invocation-selects-only-its-scope
  (let [arguments (scope/normalize-development-args :language [])]
    (is (= (set (scope/scope-namespaces :language))
           (set (map symbol (map second (partition 2 arguments))))))
    (is (not-any? #{"uniform.bootstrap-test"} arguments))))

(deftest development-selection-rejects-bootstrap-namespace
  (is (throws-message?
       #"outside the requested project scope"
       #(scope/normalize-development-args
         :language ["--namespace" "uniform.bootstrap-test"]))))

(deftest bootstrap-selection-accepts-existing-focused-selectors
  (is (= ["--namespace" "uniform.self-hosting.w5-stage-equivalence-verifier-test"
          "--exact" "uniform.self-hosting.w5-stage-equivalence-verifier-test/w5-stage-equivalence-rejected-fixture-covers-every-mode-and-control"
          "--fail-fast"]
         (scope/normalize-development-args
          :bootstrap
          ["--namespace" "uniform.self-hosting.w5-stage-equivalence-verifier-test"
           "--exact" "uniform.self-hosting.w5-stage-equivalence-verifier-test/w5-stage-equivalence-rejected-fixture-covers-every-mode-and-control"
           "--fail-fast"]))))

(deftest bootstrap-selection-rejects-language-namespace
  (is (throws-message?
       #"outside the requested project scope"
       #(scope/normalize-development-args
         :bootstrap ["--namespace" "uniform.reader.normal-dispatch-test"]))))
