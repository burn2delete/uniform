(ns uniform.compiler-probe-test
  (:require [clojure.test :refer [deftest is]]
            [uniform.compiler-probe :as probe]))

(deftest parse-arguments-supports-targeted-components-and-type-replay
  (is (= {:mode :observe :components nil}
         (probe/parse-arguments [])))
  (is (= {:mode :type-replay :components nil}
         (probe/parse-arguments ["--type-replay"])))
  (is (= {:mode :observe :components [:authenticated-envelope]}
         (probe/parse-arguments ["--component" "authenticated-envelope"])))
  (is (= {:mode :type-replay :components [:bootstrap-reader :bootstrap-syntax]}
         (probe/parse-arguments ["--component" ":bootstrap-reader"
                                 "--type-replay"
                                 "--component" "bootstrap-syntax"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component" ":"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"accepts only"
                        (probe/parse-arguments ["--unknown-flag"]))))

(deftest targeted-source-closure-and-route-preserve-cohort-contract
  (let [inventory [{:component-id :authenticated-envelope
                    :source-path "language/compiler/src/uniform/authenticated_envelope.uform"}
                   {:component-id :bootstrap-reader
                    :source-path "language/compiler/src/uniform/reader.uform"}
                   {:component-id :bootstrap-syntax
                    :source-path "language/compiler/src/uniform/syntax.uform"}]
        headers {:authenticated-envelope {:module 'uniform.authenticated-envelope :requires []}
                 :bootstrap-reader {:module 'uniform.reader
                                    :requires [{:module 'uniform.authenticated-envelope}]}
                 :bootstrap-syntax {:module 'uniform.syntax
                                    :requires [{:module 'uniform.reader}]}}]
    (with-redefs-fn {#'probe/module-header
                     (fn [_ component]
                       (or (get headers (:component-id component))
                           (throw (ex-info "Unexpected component header lookup" {:component component}))))}
      (fn []
        (let [closure (#'probe/source-closure "/repo" inventory [:bootstrap-reader])]
          (is (= [:authenticated-envelope :bootstrap-reader]
                 (mapv :component-id closure)))
          (let [targeted-route (probe/route closure [:bootstrap-reader])]
            (is (= :targeted-component-subset (:scope targeted-route)))
            (is (= [:bootstrap-reader] (:selected-components targeted-route))))
          (let [full-route (probe/route closure)]
            (is (= :complete-six-owner-typed-frontend-prerequisite (:scope full-route)))
            (is (not (contains? full-route :selected-components)))))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"absent from the existing inventory"
                              (#'probe/source-closure "/repo" inventory [:nonexistent])))))))
