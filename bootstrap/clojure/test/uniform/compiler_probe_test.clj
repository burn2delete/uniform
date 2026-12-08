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
  (is (= {:mode :observe :components [:authenticated-envelope] :through :effects}
         (probe/parse-arguments ["--through" "effects"
                                 "--component" "authenticated-envelope"])))
  (is (= {:mode :observe :components nil :through :mir}
         (probe/parse-arguments ["--through" ":mir"])))
  (is (= {:mode :observe :components nil :through :opt-mir}
         (probe/parse-arguments ["--through" ":opt-mir"])))
  (is (= {:mode :observe :components nil :through :llvm}
         (probe/parse-arguments ["--through" ":llvm"])))
  (is (= {:mode :observe :components nil :through :elf :emit-dir "/tmp/elf-out"}
         (probe/parse-arguments ["--through" "elf" "--emit-dir" "/tmp/elf-out"])))
  (is (= {:mode :observe :components nil :through :meta}
         (probe/parse-arguments ["--through" "meta"])))
  (is (= {:mode :observe :components nil :through :archive}
         (probe/parse-arguments ["--through" ":archive"])))
  (is (= {:mode :observe :components nil :through :native-elf :emit-dir "/tmp/elf-out"}
         (probe/parse-arguments ["--through" "native-elf" "--emit-dir" "/tmp/elf-out"])))
  (is (= {:mode :observe :components nil :through :native-archive}
         (probe/parse-arguments ["--through" ":native-archive"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a component id"
                        (probe/parse-arguments ["--component" ":"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a directory path"
                        (probe/parse-arguments ["--cache-dir"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"requires a directory path"
                        (probe/parse-arguments ["--cache-dir" "   "])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"--emit-dir requires a directory path"
                        (probe/parse-arguments ["--emit-dir"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"--emit-dir requires a directory path"
                        (probe/parse-arguments ["--emit-dir" "   "])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"--through requires one of"
                        (probe/parse-arguments ["--through" "bogus"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"--through requires one of"
                        (probe/parse-arguments ["--through"])))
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
            (is (not (contains? full-route :selected-components))))
          (let [ownership-route (probe/route closure probe/cohort "/tmp/probe-cache" :ownership)]
            (is (= :current-source-ownership (:stage ownership-route)))
            (is (= :ownership (:through ownership-route)))
            (is (= :safety-mir-native-runtime-library-build-rebuild-release
                   (:remaining-boundary ownership-route))))
          (let [safety-route (probe/route closure probe/cohort "/tmp/probe-cache" :safety)]
            (is (= :current-source-safety (:stage safety-route)))
            (is (= :safety (:through safety-route)))
            (is (= :mir-native-runtime-library-build-rebuild-release
                   (:remaining-boundary safety-route))))
          (let [mir-route (probe/route closure probe/cohort "/tmp/probe-cache" :mir)]
            (is (= :current-source-mir (:stage mir-route)))
            (is (= :mir (:through mir-route)))
            (is (= :native-runtime-library-build-rebuild-release
                   (:remaining-boundary mir-route))))
          (let [opt-mir-route (probe/route closure probe/cohort "/tmp/probe-cache" :opt-mir)]
            (is (= :current-source-opt-mir (:stage opt-mir-route)))
            (is (= :opt-mir (:through opt-mir-route)))
            (is (= :llvm-native-runtime-library-build-rebuild-release
                   (:remaining-boundary opt-mir-route))))
          (let [llvm-route (probe/route closure probe/cohort "/tmp/probe-cache" :llvm)]
            (is (= :current-source-llvm (:stage llvm-route)))
            (is (= :llvm (:through llvm-route)))
            (is (= :runtime-library-build-rebuild-release
                   (:remaining-boundary llvm-route))))
          (let [elf-route (probe/route closure probe/cohort nil :elf "/tmp/elf-out")]
            (is (= :current-source-elf-b13 (:stage elf-route)))
            (is (= :elf (:through elf-route)))
            (is (= "/tmp/elf-out" (:emit-dir elf-route)))
            (is (= :native-runtime-linking-rebuild-release
                   (:remaining-boundary elf-route))))
          (let [meta-route (probe/route closure probe/cohort nil :meta)]
            (is (= :current-source-meta-legality (:stage meta-route)))
            (is (= :meta (:through meta-route)))
            (is (= :native-runtime-archive-linking-rebuild-release
                   (:remaining-boundary meta-route))))
          (let [archive-route (probe/route closure probe/cohort nil :archive "/tmp/ar-out")]
            (is (= :current-source-elf-archive (:stage archive-route)))
            (is (= :archive (:through archive-route)))
            (is (= "/tmp/ar-out" (:emit-dir archive-route)))
            (is (= :full-runtime-impl-linux-elf-linking-rebuild-release
                   (:remaining-boundary archive-route)))))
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
        ;; Refuse to cache unprintable host objects or var references.
        (#'probe/write-stage-cache! temp-dir component :canonical-core "bad-key" {:obj (Object.)})
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core "bad-key")))
        (#'probe/write-stage-cache! temp-dir component :canonical-core "bad-var-key" {:v #'clojure.core/+})
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core "bad-var-key")))
        ;; Refuse markers split across chunk boundaries (e.g. a 7-char boundary before #').
        (#'probe/write-stage-cache! temp-dir component :canonical-core "split-key"
                                    {:pad "0123456" :v #'clojure.core/+})
        (is (nil? (#'probe/read-stage-cache temp-dir component :canonical-core "split-key")))
        ;; Streaming write and read must never materialize full stage strings.
        (let [stream-key (#'probe/stage-cache-key "ctx-2" component :canonical-core "src-sha" "res-id")]
          (with-redefs [clojure.core/pr-str (fn [& _] (throw (AssertionError. "pr-str must not be used")))
                        clojure.core/slurp (fn [& _] (throw (AssertionError. "slurp must not be used")))]
            (#'probe/write-stage-cache! temp-dir component :canonical-core stream-key payload)
            (is (= payload (#'probe/read-stage-cache temp-dir component :canonical-core stream-key))))))
      (finally
        (doseq [f (.listFiles temp-dir)] (.delete f))
        (.delete temp-dir)))))
