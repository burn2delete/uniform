(ns uniform.reader.closed-extension-conditionals-test
  "Production SH03 checks for conditional extension refusal before dispatch."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.build.declared-inputs :as inputs]
            [uniform.build.invocation :as invocation]))

(def ^:private principal "package/reader-conditional-refusal")

(defn- policy [resources]
  {:principals #{principal} :profiles #{:meta} :targets #{:jvm}
   :provider 'uniform.build/hermetic-inputs :provider-version "1"
   :phase :build :lifetime :invocation :scope (set resources)
   :effects #{:build/read-file} :capabilities #{:fs/read}
   :audit :required :replay :recorded})

(defn- build-command [source]
  (let [resources ["schema"]
        requirements (policy resources)
        path (:path source)
        reader (#'bootstrap/sh03-reader-current-binding!
                path bootstrap/sh03-reader-source-relative-path)
        handler (#'bootstrap/reader-resource-handler-binding! path)
        request {:source source :source-requirements requirements
                 :inputs [{:resource "schema" :content "must remain unread"}]
                 :implementation (bootstrap/reader-canonical-hash
                                  {:reader (dissoc reader :plan)
                                   :handler (:identity handler)})
                 :policy-id (#'bootstrap/reader-resource-policy-id)}]
    ["build" "--principal" principal "--profile" "meta" "--target" "jvm"
           "--format" "json" "--allow-read" "schema"
           "--package-policy" (pr-str requirements)
           "--workspace-policy" (pr-str requirements)
           "--reader-inputs" (pr-str request)]))

(defn- run-counted-build [source]
  (let [reads (atom 0)
        read-input inputs/read-input!
        value (with-redefs-fn
                {#'inputs/read-input!
                 (fn [& args]
                   (swap! reads inc)
                   (apply read-input args))}
                #(try {:artifact (invocation/run-declared-input-build!
                                  (build-command source))}
                      (catch clojure.lang.ExceptionInfo error
                        {:error (ex-data error)})))]
    {:reads @reads :value value}))

(deftest inactive-resource-branch-is-refused-before-provider-read
  (let [root (.getCanonicalPath (io/file "."))
        relative "bootstrap/clojure/fixtures/reader-extension-binding/normal-pure.uform"
        source {:path (.getCanonicalPath (io/file root relative))
                :text "#?(:jvm \"selected\" :default #resource \"schema\")"}
        result (run-counted-build source)]
    (is (= "C2-EXTENSION" (get-in result [:value :error :id])) (pr-str result))
    (is (zero? (:reads result)))))

(deftest fixed-resource-form-still-reads-once
  (let [root (.getCanonicalPath (io/file "."))
        relative "bootstrap/clojure/fixtures/reader-extension-binding/normal-pure.uform"
        source {:path (.getCanonicalPath (io/file root relative))
                :text "#resource \"schema\""}
        result (run-counted-build source)]
    (is (= :uniform/stage0-c2-reader-document-artifact
           (get-in result [:value :artifact :kind])) (pr-str result))
    (is (= 1 (:reads result)) (pr-str result))))
