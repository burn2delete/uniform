(ns uniform.compiler.checked-core-application-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler.application :as application]
            [uniform.compiler.uc01 :as uc01])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private selector "examples/checked-core/choose.uform")

(defn- with-source [text run]
  (let [path (Files/createTempFile "scalar-export-" ".uform" (make-array FileAttribute 0))]
    (try
      (spit (.toFile path) text :encoding "UTF-8")
      (run (str path))
      (finally (Files/deleteIfExists path)))))

(defn- refusal [run]
  (try (run) nil
       (catch clojure.lang.ExceptionInfo e (ex-data e))))

(deftest source-only-checked-core-export
  (let [{:keys [producer package digest request-ids bytes] :as result}
        (application/export-checked-core selector)
        core (:checked-core producer)
        parents (:parents core)
        body (get-in core [:function :body])
        choice (get-in body [:bindings 0 :init])]
    (is (= 9443 (alength ^bytes bytes)))
    (is (= "sha256:9e60dc893b01747397133b50226f410bb7d0ade36e0b209050f143b32af94bd7"
           digest (uc01/sha256 bytes)))
    (is (= :uniform/checked-core-selector (:kind core)))
    (is (= [(:artifact-id core)] (get-in producer [:graph :root-digests])))
    (is (= :passed (get-in producer [:verification :status])))
    (is (= :uniform-source (get-in producer [:verification :semantic-authority])))
    (is (= [:fresh-template-replay :exact-digest-request-replay :bounded-pure-c6-c10-scope]
           (get-in producer [:verification :checks])))
    (is (every? #(uc01/digest-string? (get parents %))
                [:source :c2 :c3 :c4 :c5 :projection :resolution :reader-receipt]))
    (is (= (:source parents) (get-in package ["provenance" "sources" 0 "digest"])))
    (is (= [0 1 2] (mapv #(get-in choice [% :ordinal]) [:test :then :else])))
    (is (= (mapv :binding (get-in core [:function :parameters]))
           (mapv #(get-in choice [% :use]) [:test :then :else])))
    (is (= (get-in body [:bindings 0 :binding]) (get-in body [:body :use])))
    (is (= [:js-ts :silicon-i64] (get-in core [:policy :declared-targets])))
    (is (= ["js-ts" "silicon-i64"] (mapv #(get % "target") (get package "requests"))))
    (is (= request-ids (mapv :request-id (:requests producer))))
    (is (apply distinct? (mapv :authorization (:requests producer))))
    (is (= :study-only (:authority producer)))
    (is (= "proposal" (get package "status")))
    (is (every? #(and (nil? (get % "seal")) (nil? (get % "lock"))
                      (= (get package "integrity")
                         (select-keys % ["coreId" "sourceId" "evidenceId" "provenanceId"])))
                (get package "requests")))
    (is (= :passed (:status (application/verify-checked-core-export! selector result))))
    (testing "tampering with the local receipt, any portable identity or a job is refused"
      (doseq [[path value]
              [[[:producer :checked-core :parents :source] digest]
               [[:producer :checked-core :parents :owners :reader] digest]
               [[:producer :checked-core :function :body :facts :span] [0 1]]
               [[:producer :checked-core :function :body :body :ordinal] 1]
               [[:producer :checked-core :policy :profile] :hosted]
               [[:producer :verification :status] :failed]
               [[:producer :requests 1 :authorization] digest]
               [[:package "core" "bindings"] []]
               [[:package "core" "nodes" 3 "data" "binding"] "b2"]
               [[:package "core" "registry" "digest"] digest]
               [[:package "evidence" "trust"] "release"]
               [[:package "requests" 0 "profile"] "silicon.inet-i64-uma64.0"]
               [[:package "requests" 1 "nonce"] "replaced"]
               [[:package "integrity" "evidenceId"] digest]
               [[:package "integrity" "sourceId"] digest]
               [[:digest] (:source parents)]
               [[:bytes] (byte-array 0)]]]
        (is (some? (refusal #(application/verify-checked-core-export!
                              selector (assoc-in result path value)))) (str path))))
    (testing "a fresh hash of a hand-edited local record is no substitute for replay"
      (let [altered (assoc-in producer [:checked-core :function :body :body :ordinal] 2)
            forged (assoc result :producer altered
                          :producer-id (bootstrap/p15-s23-c6c10-canonical-digest selector altered))]
        (is (= :exact-fresh-source-export
               (:missing-fact (refusal #(application/verify-checked-core-export! selector forged)))))))))

(deftest source-authority-before-construction
  (let [text (slurp selector :encoding "UTF-8")]
    (doseq [[before after]
            [["#{:js-ts :silicon-i64}" "#{:js-ts}"]
             ["(:profile :core)" "(:profile :hosted)"]
             ["(:targets" "(:target :jvm) (:targets"]
             ["(:effects #{})" "(:effects #{:io})"]
             ["chosen" "a/b"]
             ["(if flag left right)" "(if true left missing)"]
             ["(if flag left right)" "(if true left false)"]
             ["(if flag left right)" "(if flag left 9223372036854775808)"]]]
      (with-source (str/replace text before after)
        (fn [path]
          (let [error (refusal #(application/export-checked-core path))]
            (is (str/starts-with? (str (:id error)) "U01-") (str before " -> " after))))))))

(deftest unqualified-slash-is-a-local-spelling
  (with-source (str/replace (slurp selector :encoding "UTF-8") "chosen" "/")
    (fn [path]
      (let [{:keys [package producer]} (application/export-checked-core path)
            body (get-in producer [:checked-core :function :body])]
        (is (= (get-in body [:bindings 0 :binding]) (get-in body [:body :use])))
        (is (= "/" (get-in package ["provenance" "origins" 6 "spelling"])))
        (is (= "b3" (get-in package ["core" "nodes" 5 "data" "binding"])))
        (is (= "sha256:111fe477debd3218e4b9dce79e907780a4e1aa0b351ee558f13168f79185eed9"
               (get-in package ["integrity" "coreId"])))))))

(deftest uniform-replay-catches-a-consistently-rehashed-false-definition
  (let [invoke bootstrap/p15-s23-c6c10-invoke-pinned-source-function!
        changed? (atom false)
        intercept (fn [path owner function arguments boundary]
                    (let [raw (invoke path owner function arguments boundary)]
                      (if (= boundary :selector-builder)
                        (let [edit #(assoc-in % [:function :body :body :ordinal] 1)]
                          (reset! changed? true)
                          (-> raw
                              (update :artifact-template edit)
                              (update-in [:digest-requests 0 :preimage :semantic-artifact] edit)))
                        raw)))]
    (with-redefs [bootstrap/p15-s23-c6c10-invoke-pinned-source-function! intercept]
      (let [error (refusal #(application/export-checked-core selector))]
        (is @changed?)
        (is (= :fresh-uniform-source-verifier-replay (:missing-fact error)))))))

(deftest same-spelling-has-three-distinct-definitions
  (let [text (str/replace (slurp selector :encoding "UTF-8")
                          "(let [chosen (if flag left right)]\n    chosen)"
                          "(let [left left left (if flag left right)] left)")]
    (with-source text
      (fn [path]
        (let [x (application/export-checked-core path)
              f (get-in x [:producer :checked-core :function])
              [initial last-binding] (get-in f [:body :bindings])
              uses [(get-in initial [:init :use]) (get-in last-binding [:init :then :use])
                    (get-in f [:body :body :use])]]
          (is (apply distinct? uses))
          (is (= [(get-in f [:parameters 1 :binding]) (:binding initial) (:binding last-binding)]
                 uses))
          (is (= ["b1" "b3" "b4"]
                 (mapv #(get-in x [:package "core" "nodes" % "data" "binding"]) [1 4 6]))))))))

(deftest shared-selector-graph-rejects-reader-specialization
  (let [text (str/replace (slurp selector :encoding "UTF-8")
                          "(if flag left right)" "#?(:js-ts left :default right)")]
    (with-source text
      (fn [path]
        ;; No branch choice is authorized for the one shared M1 graph,
        ;; including when the caller supplies an explicit JS descriptor.
        (doseq [target [:js-ts :silicon-i64]]
          (is (= "RC-TARGET"
                 (:id (refusal #(application/authorize-source-target path target))))))
        (is (= "RC-TARGET" (:id (refusal #(application/export-checked-core path)))))
        (is (= "RC-TARGET"
               (:id (refusal
                     #(application/with-destinations
                       path [{:schema-version 1 :registry "uniform.platforms/1"
                              :target :js-ts :platforms {:js-ts nil :node "20"}
                              :locked? true}]
                       (fn [] (application/export-checked-core path)))))))))))
