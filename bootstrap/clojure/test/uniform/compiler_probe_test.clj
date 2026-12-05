(ns uniform.compiler-probe-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [uniform.compiler-probe :as probe])
  (:import [java.nio.file Files]))

(deftest parse-arguments-supports-targeted-components-type-replay-and-cache-dir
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
  (is (= {:mode :observe :components [:authenticated-envelope] :cache-dir "/tmp/probe-cache"}
         (probe/parse-arguments ["--cache-dir" "/tmp/probe-cache"
                                 "--component" "authenticated-envelope"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component" ":"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a directory path"
                        (probe/parse-arguments ["--cache-dir"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a directory path"
                        (probe/parse-arguments ["--cache-dir" "   "])))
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
          (let [cached-route (probe/route closure [:bootstrap-reader] "/tmp/probe-cache")]
            (is (= :development-cached-observation (:scope cached-route)))
            (is (= "/tmp/probe-cache" (:cache-dir cached-route))))
          (let [full-route (probe/route closure)]
            (is (= :complete-six-owner-typed-frontend-prerequisite (:scope full-route)))
            (is (not (contains? full-route :selected-components)))))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"absent from the existing inventory"
                              (#'probe/source-closure "/repo" inventory [:nonexistent])))))))

(deftest stage-cache-round-trips-valid-artifacts-and-rejects-mismatches
  (let [temp-dir (.toFile (Files/createTempDirectory "probe-stage-cache-test"
                                                      (make-array java.nio.file.attribute.FileAttribute 0)))
        component {:component-id :authenticated-envelope}
        payload {:status :accepted
                 :artifact-id "sha256:abc"
                 :forms (list 'defn 'f ['x] (with-meta ['x] {:origin :local}))
                 :flags #{:safe :meta}
                 :nil-val nil}]
    (try
      (let [cache-key (#'probe/stage-cache-key "ctx-1" component :canonical-core "src-sha" "res-id")]
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core cache-key)))
        (#'probe/write-stage-cache! temp-dir component :canonical-core cache-key payload)
        (let [loaded (#'probe/read-stage-cache temp-dir component :canonical-core cache-key)]
          (is (= payload loaded))
          (is (= {:origin :local} (meta (nth (:forms loaded) 3)))))
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core "different-key")))
        (is (nil? (#'probe/read-stage-cache temp-dir component :core-verification cache-key)))
        ;; Refuse to cache unprintable host objects.
        (#'probe/write-stage-cache! temp-dir component :canonical-core "bad-key" {:obj (Object.)})
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core "bad-key"))))
      (finally
        (doseq [f (.listFiles temp-dir)] (.delete f))
        (.delete temp-dir)))))
