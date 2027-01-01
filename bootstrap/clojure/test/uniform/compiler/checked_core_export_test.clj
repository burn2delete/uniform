(ns uniform.compiler.checked-core-export-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.compiler.checked-core-export :as export]
            [uniform.compiler.uc01 :as uc01]))

(def ^:private selector-source
  (str "(ns convergence.scalar\n"
       "  (:profile :core)\n"
       "  (:targets #{:js-ts :silicon-i64})\n"
       "  (:effects #{})\n"
       "  (:capabilities #{})\n"
       "  (:safety :safe)\n"
       "  (:exports [choose]))\n"
       "\n"
       "(defn choose [^Bool flag ^I64 left ^I64 right]\n"
       "  (let [picked (if flag left right)]\n"
       "    picked))\n"))

(defn- occurrence-span
  ([text token occurrence]
   (occurrence-span text token occurrence 0))
  ([text token occurrence start]
   (let [i (loop [n 0 from start]
             (let [found (.indexOf ^String text ^String token (int from))]
               (when (neg? found)
                 (throw (ex-info "test token absent" {:token token :occurrence occurrence})))
               (if (= n occurrence) found (recur (inc n) (+ found (.length ^String token))))))]
     [i (+ i (.length ^String token))])))

(defn- selector-input []
  (let [text selector-source
        fn-start (first (occurrence-span text "(defn choose" 0))
        fn-end (inc (.lastIndexOf ^String text ")"))
        export-start (inc (first (occurrence-span text "[choose]" 0)))
        export-span [export-start (+ export-start 6)]
        flag-param (occurrence-span text "flag" 0 fn-start)
        left-param (occurrence-span text "left" 0 fn-start)
        right-param (occurrence-span text "right" 0 fn-start)
        let-start (first (occurrence-span text "(let [picked" 0 fn-start))
        if-start (first (occurrence-span text "(if flag" 0 let-start))
        flag-use (occurrence-span text "flag" 0 if-start)
        left-use (occurrence-span text "left" 0 if-start)
        right-use (occurrence-span text "right" 0 if-start)
        if-end (inc (.indexOf ^String text ")" (second right-use)))
        picked-binder (occurrence-span text "picked" 0 let-start)
        picked-use (occurrence-span text "picked" 0 if-end)
        body {:tag :let :type "I64" :span [let-start (dec fn-end)]
              :bindings [{:name "picked" :type "I64" :span picked-binder
                          :init {:tag :if :type "I64" :span [if-start if-end]
                                 :test {:tag :local :type "Bool" :name "flag"
                                        :ordinal 0 :span flag-use}
                                 :then {:tag :local :type "I64" :name "left"
                                        :ordinal 1 :span left-use}
                                 :else {:tag :local :type "I64" :name "right"
                                        :ordinal 2 :span right-use}}}]
              :body {:tag :local :type "I64" :name "picked"
                     :ordinal 3 :span picked-use}}]
    {:text text
     :digest (uc01/sha256 (uc01/utf8-bytes text))
     :export-span export-span
     :function-span [fn-start fn-end]
     :parameters [{:name "flag" :type "Bool" :span flag-param}
                  {:name "left" :type "I64" :span left-param}
                  {:name "right" :type "I64" :span right-param}]
     :body body}))

(defn- catches-u02? [id f]
  (try
    (f)
    false
    (catch clojure.lang.ExceptionInfo e
      (= id (:id (ex-data e))))))

(defn- catches-id? [id f]
  (try
    (f)
    false
    (catch clojure.lang.ExceptionInfo e
      (= id (:id (ex-data e))))))

(defn- selector-entry-request
  ([] (selector-entry-request "silicon-i64" "silicon.inet-i64-uma64.0"))
  ([target profile]
   {:module "convergence.scalar" :export "choose" :entry "e0"
    :target target :profile profile
    :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}))

(defn- rehashed-result [package]
  (let [core (get package "core")
        provenance (get package "provenance")
        core-id (uc01/identity "core" core)
        source-id (uc01/identity "source"
                                 {"sources" (get provenance "sources")
                                  "policy" (get provenance "policy")})
        provenance-id (uc01/identity "provenance" provenance)
        evidence (assoc (get package "evidence") "coreId" core-id "sourceId" source-id)
        evidence-id (uc01/identity "evidence" evidence)
        requests (mapv #(assoc % "coreId" core-id "sourceId" source-id
                              "provenanceId" provenance-id "evidenceId" evidence-id)
                       (get package "requests"))
        integrity {"coreId" core-id "sourceId" source-id
                   "provenanceId" provenance-id "evidenceId" evidence-id}
        rehashed (assoc package "evidence" evidence "requests" requests
                        "integrity" integrity)
        bytes (uc01/canonical-bytes rehashed)]
    {:package rehashed
     :bytes bytes
     :digest (uc01/sha256 bytes)
     :request-ids (mapv #(uc01/identity "request" %) requests)}))

(deftest uc01-canonical-value-domain-is-deterministic
  (testing "false and null occupy array positions without hiding later values"
    (doseq [[value expected] [[[false "tail"] "[false,\"tail\"]"]
                              [[nil "tail"] "[null,\"tail\"]"]
                              [[true [false nil] "tail" false] "[true,[false,null],\"tail\",false]"]]]
      (is (= expected (String. ^bytes (uc01/canonical-bytes value)
                               java.nio.charset.StandardCharsets/UTF_8))))
    (is (apply distinct? (map #(uc01/identity "request" %)
                              [[] [false "tail"] [nil "tail"]])))
    (is (catches-u02? "U02-NUMBER-TOKEN" #(uc01/canonical-bytes [false 0]))))
  (testing "object keys use unsigned UTF-8 order and strings retain Unicode scalars"
    (let [value {"😀" "line\n\"\\" "é" "raw" "a" "first"}
          encoded (String. ^bytes (uc01/canonical-bytes value)
                           java.nio.charset.StandardCharsets/UTF_8)]
      (is (= "{\"a\":\"first\",\"é\":\"raw\",\"😀\":\"line\\u000a\\\"\\\\\"}" encoded))
      (is (= encoded
             (String. ^bytes (uc01/canonical-bytes
                             (array-map "é" "raw" "😀" "line\n\"\\" "a" "first"))
                      java.nio.charset.StandardCharsets/UTF_8)))))
  (testing "noncanonical host values and malformed UTF-16 are refused"
    (is (catches-u02? "U02-NUMBER-TOKEN" #(uc01/canonical-bytes {"n" 0})))
    (is (catches-u02? "U02-UNSUPPORTED-VALUE" #(uc01/canonical-bytes '(1 2))))
    (is (catches-u02? "U02-MALFORMED-UNICODE"
                      #(uc01/canonical-bytes (str (char 0xD800)))))))

(deftest selector-projects-to-a-closed-unsigned-study-package
  (let [input (selector-input)
        first-result (export/project input)
        second-result (export/project input)
        package (:package first-result)
        core (get package "core")]
    (is (= (:digest first-result) (:digest second-result)))
    (is (java.util.Arrays/equals ^bytes (:bytes first-result) ^bytes (:bytes second-result)))
    (is (= (:digest first-result) (uc01/sha256 ^bytes (:bytes first-result))))
    (is (= ["let" "if" "local" "local" "local" "local"]
           (mapv #(get % "tag") (get core "nodes"))))
    (is (= ["b0" "b1" "b2" "b3"] (mapv #(get % "id") (get core "bindings"))))
    (is (= [{"id" "l0" "owner" "f0" "parent" nil "scope" "activation"}]
           (get core "lifetimes")))
    (is (= ["js-ts" "silicon-i64"] (mapv #(get % "target") (get package "requests"))))
    (is (= "proposal" (get package "status")))
    (is (= "design" (get-in package ["evidence" "trust"])))
    (is (every? #(and (= "design-study" (get % "audience"))
                      (= "review-only" (get % "authority"))
                      (nil? (get % "lock"))
                      (nil? (get % "seal")))
                (get package "requests")))
    (is (every? #(and (= "required" (get % "outcome"))
                      (= "unassigned" (get % "producer"))
                      (nil? (get % "digest")))
                (get-in package ["evidence" "passes"])))
    (is (export/verify-package first-result))))

(deftest selector-input-rejects-authority-widening-and-malformed-facts
  (let [input (selector-input)]
    (is (catches-u02? "U02-INPUT-SHAPE"
                      #(export/project (assoc input :physical-path "/private/checkout"))))
    (is (catches-u02? "U02-SOURCE-PATH"
                      #(export/project (assoc input :logical-path "../scalar.uform"))))
    (is (catches-u02? "U02-MODULE"
                      #(export/project (assoc input :module "other.module"))))
    (is (catches-u02? "U02-SOURCE-DIGEST-MISMATCH"
                      #(export/project (assoc input :digest (str "sha256:" (apply str (repeat 64 "0")))))))
    (is (catches-u02? "U02-BINDING-RESOLUTION"
                      #(export/project (assoc-in input [:body :bindings 0 :init :then :ordinal] 99))))
    (is (catches-u02? "U02-BINDER-SHAPE"
                      #(export/project (update-in input [:body :bindings 0] assoc :secret "/private"))))
    (is (catches-u02? "U02-EXPRESSION-SHAPE"
                      #(export/project (assoc-in input [:body :value] :ignored))))))

(deftest package-verification-rejects-stale-identities-and-byte-mismatch
  (let [result (export/project (selector-input))
        stale-id (assoc-in (:package result) ["integrity" "coreId"] (str "sha256:" (apply str (repeat 64 "0"))))]
    (is (catches-u02? "U02-INTEGRITY-MISMATCH"
                      #(export/verify-package (assoc result :package stale-id))))
    (is (catches-u02? "U02-ENCODING-MISMATCH"
                      #(export/verify-package (assoc result :bytes (byte-array 0)))))))

(deftest package-verification-rejects-rehashed-nested-contradictions
  (let [package (:package (export/project (selector-input)))
        origins (get-in package ["provenance" "origins"])
        body (get-in package ["core" "functions" 0 "cases" 0 "body"])
        root (.indexOf (mapv #(get % "site") origins) body)
        cases [["U02-CORE-CONTRACT"
                #(assoc-in % ["core" "rules" "types"] "unclosed.0")]
               ["U02-CORE-CONTRACT"
                #(assoc-in % ["core" "modules" 0 "name"] "convergence.other")]
               ["U02-CORE-CONTRACT"
                #(assoc-in % ["core" "entries" 0 "signature" "result"] "Bool")]
               ["U02-EVIDENCE-CONTRACT"
                #(update-in % ["evidence" "derivations"] pop)]
               ["U02-EVIDENCE-CONTRACT"
                #(assoc-in % ["evidence" "passes" 4 "producer"] "c6")]
               ["U02-ORIGIN-FACTS"
                #(assoc-in % ["provenance" "origins" 0 "end"] "999999")]
               ["U02-ORIGIN-CONTAINMENT"
                #(assoc-in % ["provenance" "origins" 8 "start"] "100")]
               ["U02-ORIGIN-CONTAINMENT"
                #(assoc-in % ["provenance" "origins" root "start"] "0")]
               ["U02-ORIGIN-CONTAINMENT"
                #(assoc-in % ["provenance" "origins" root "end"] (get (first origins) "end"))]
               ["U02-REQUEST-ORDER"
                #(assoc-in % ["requests" 1 "profile"] "silicon.other.0")]
               ["U02-SOURCE-RECORD"
                #(assoc-in % ["provenance" "sources" 0 "path"] "src/convergence/scalar.txt")]]]
    (doseq [target [0 1] grants [nil {} "" ["extra"]]]
      (is (catches-u02? "U02-REQUEST-AUTHORITY"
                        #(export/verify-package
                          (rehashed-result (assoc-in package ["requests" target "grants"] grants))))
          (pr-str {:target target :grants grants})))
    (doseq [[expected mutate] cases]
      (is (catches-u02? expected #(export/verify-package
                                   (rehashed-result (mutate package))))
          (str "Expected rejection " expected " after all dependent IDs were recomputed")))))

(deftest decoded-package-validates-explicit-entry-and-reconstructs-closed-graph
  (let [{:keys [package bytes]} (export/project (selector-input))
        checked (export/validate-entry-request package (selector-entry-request))
        checked-from-bytes (export/validate-entry-request bytes package (selector-entry-request))]
    (is (= checked checked-from-bytes))
    (is (= :validated (:status checked)))
    (is (= :none (:authority checked)))
    (is (= {:module-id "m0" :entry-id "e0" :declaration-id "d0"
            :function-id "f0" :case-id "r0"}
           (select-keys checked [:module-id :entry-id :declaration-id :function-id :case-id])))
    (is (= (uc01/identity "request" (second (get package "requests")))
           (:request-id checked)))
    (is (= (get-in package ["integrity" "coreId"]) (:core-id checked)))
    (is (= (uc01/sha256 bytes) (:package-digest checked)))
    (is (= [{:ordinal 0 :binding "b0" :site "r0" :type "Bool"}
            {:ordinal 1 :binding "b1" :site "r0" :type "I64"}
            {:ordinal 2 :binding "b2" :site "r0" :type "I64"}]
           (:parameters checked)))
    (is (= "I64" (:result-type checked)))
    (is (= ["b0" "b1" "b2" "b3"] (mapv :id (:bindings checked))))
    (is (= {:root "n0"
            :sites [{:site "n0" :tag "let" :type "I64"
                     :definitions [{:binding "b3" :initializer "n1"}]
                     :references ["n1" "n5"]}
                    {:site "n1" :tag "if" :type "I64"
                     :references ["n2" "n3" "n4"]}
                    {:site "n2" :tag "local" :type "Bool" :references [] :binding "b0"}
                    {:site "n3" :tag "local" :type "I64" :references [] :binding "b1"}
                    {:site "n4" :tag "local" :type "I64" :references [] :binding "b2"}
                    {:site "n5" :tag "local" :type "I64" :references [] :binding "b3"}]
            :reads [{:site "n2" :binding "b0" :type "Bool"}
                    {:site "n3" :binding "b1" :type "I64"}
                    {:site "n4" :binding "b2" :type "I64"}
                    {:site "n5" :binding "b3" :type "I64"}]}
           (:graph checked)))
    (is (= "e0" (get-in (first (get package "requests")) ["entry"])))
    (is (= :validated
           (:status (export/validate-entry-request
                     package (selector-entry-request "js-ts" "js.checked.0")))))))

;; Records implement the closed map protocol without being callable.
(defrecord EntryRequest [module export entry target profile parameter-types result-type])

(deftest explicit-request-fields-use-map-lookup
  (let [{:keys [package bytes]} (export/project (selector-input))
        request (selector-entry-request)
        record (map->EntryRequest request)]
    (is (= (export/validate-entry-request package request)
           (export/validate-entry-request bytes package record)))
    (is (catches-id? "U04-REQUEST-STRING-FIELDS"
                     #(export/validate-entry-request package (assoc record :profile false))))))

(deftest entry-validation-checks-table-shapes-before-traversing-them
  (let [package (:package (export/project (selector-input)))
        request (selector-entry-request)]
    (doseq [[path id] [[["nodes"] "U02-TABLE-ORDER"]
                       [["constants"] "U02-TABLE-ORDER"]
                       [["bindings"] "U02-BINDING-TABLE"]
                       [["nodes" 0 "data" "bindings"] "U02-LET-BINDINGS"]]
            bad [true false nil "wrong" {}]]
      (let [{:keys [bytes package]} (rehashed-result (assoc-in package (into ["core"] path) bad))]
        (is (catches-u02? id #(export/validate-entry-request bytes package request))
            (pr-str [path bad]))))
    (doseq [[ty id] [["Bool" "U02-BOOLEAN-CONSTANT"] ["I64" "U02-INTEGER-CONSTANT"]]
            bad [true false nil "wrong" []]]
      (let [row {"id" "c0" "type" ty "datum" bad}
            malformed (assoc-in package ["core" "constants"] [row])
            checked (rehashed-result malformed)]
        (is (catches-u02? id #(export/validate-entry-request (:package checked) request))
            (pr-str [ty bad]))))))

(deftest direct-package-verifier-turns-malformed-collections-into-u02-refusals
  (let [result (export/project (selector-input))
        package (:package result)
        verify-package-with
        (fn [candidate]
          (let [bytes (uc01/canonical-bytes candidate)]
            (export/verify-package
             (assoc result :package candidate :bytes bytes
                    :digest (uc01/sha256 bytes)))))]
    (testing "the direct producer API checks request vectors before count or traversal"
      (doseq [requests [true false nil "wrong" {}]]
        (let [error (try
                      (verify-package-with (assoc package "requests" requests))
                      nil
                      (catch clojure.lang.ExceptionInfo e (ex-data e)))]
          (is (= "U02-REQUEST-COUNT" (:id error)) (pr-str requests))
          (is (= :vector (:expected error)) (pr-str requests))
          (is (not (contains? error :count)) (pr-str requests))
          (is (not (contains? error :type)) (pr-str requests)))))
    (testing "a vector with the wrong cardinality retains its observed count"
      (let [error (try
                    (verify-package-with (assoc package "requests" []))
                    nil
                    (catch clojure.lang.ExceptionInfo e (ex-data e)))]
        (is (= "U02-REQUEST-COUNT" (:id error)))
        (is (= 0 (:count error)))))
    (testing "canonical core tables remain on the diagnostic path when called directly"
      (doseq [[path expected-id]
              [[["core" "nodes"] "U02-TABLE-ORDER"]
               [["core" "constants"] "U02-TABLE-ORDER"]
               [["core" "bindings"] "U02-BINDING-TABLE"]]
              malformed [true false nil "wrong" {}]]
        (is (catches-u02? expected-id
                          #(verify-package-with (assoc-in package path malformed)))
            (pr-str [path malformed]))))))

(deftest explicit-entry-request-refuses-wrong-selection-and-coercions
  (let [package (:package (export/project (selector-input)))
        base (selector-entry-request)]
    (doseq [[id request]
            [["U04-REQUEST-SHAPE" (assoc base :unexpected true)]
             ["U04-REQUEST-STRING-FIELDS" (assoc base :entry 0)]
             ["U04-TARGET-PROFILE" (assoc base :profile "js.checked.0")]
             ["U04-PARAMETER-TYPES-SHAPE" (assoc base :parameter-types '("Bool" "I64" "I64"))]
             ["U04-PARAMETER-TYPES" (assoc base :parameter-types ["Bool" "I64" "I64" "I64"])]
             ["U04-PARAMETER-TYPES" (assoc base :parameter-types ["Bool" "I64" "Bool"])]
             ["U04-RESULT-TYPE" (assoc base :result-type "Bool")]
             ["U04-MODULE-SELECTION" (assoc base :module "convergence.other")]
             ["U04-EXPORT-SELECTION" (assoc base :export "private")]
             ["U04-ENTRY-SELECTION" (assoc base :entry "e1")]]]
      (is (catches-id? id #(export/validate-entry-request package request))
          (str "Expected " id)))
    (let [map-entry (first {:host-only "Bool"})
          error (try
                  (export/validate-entry-request
                   package (assoc base :parameter-types map-entry))
                  nil
                  (catch clojure.lang.ExceptionInfo e (ex-data e)))]
      (is (and (string? (:id error))
               (.startsWith ^String (:id error) "U04-")))
      (is (= #{:id} (set (keys error)))))
    (let [error (try
                  (export/validate-entry-request package (assoc base :entry "/secret/path"))
                  nil
                  (catch clojure.lang.ExceptionInfo e (ex-data e)))]
      (is (= {:matches 0 :id "U04-ENTRY-SELECTION"} error)))))

(deftest explicit-entry-validation-binds-exact-bytes-and-rechecks-dead-arm-scope
  (let [{:keys [package bytes]} (export/project (selector-input))
        request (selector-entry-request)
        noncanonical (byte-array (concat (seq bytes) [10]))
        dead-arm-wrong-type (assoc-in package ["core" "nodes" 4 "type"] "Bool")
        dead-arm-out-of-scope (assoc-in package ["core" "nodes" 4 "data" "binding"] "b3")]
    (is (catches-id? "U04-PACKAGE-BYTES"
                     #(export/validate-entry-request noncanonical package request)))
    (is (catches-id? "U04-PACKAGE-BYTES"
                     #(export/validate-entry-request nil package request)))
    (is (catches-u02? "U02-LOCAL-SCOPE"
                      #(export/validate-entry-request
                        (:package (rehashed-result dead-arm-wrong-type)) request)))
    (is (catches-u02? "U02-LOCAL-SCOPE"
                      #(export/validate-entry-request
                        (:package (rehashed-result dead-arm-out-of-scope)) request)))))

(deftest explicit-entry-validation-rejects-rehashed-hidden-or-ambiguous-graphs
  (let [package (:package (export/project (selector-input)))
        request (selector-entry-request)
        cases [["U02-CORE-CONTRACT" #(assoc-in % ["core" "modules" 0 "exports"] [])]
               ["U02-CORE-CONTRACT" #(update-in % ["core" "modules" 0 "exports"] conj
                                                 {"declaration" "d0" "name" "choose"})]
               ["U02-CORE-CONTRACT" #(update-in % ["core" "declarations"] conj
                                                 (get-in % ["core" "declarations" 0]))]
               ["U02-CORE-CONTRACT" #(assoc-in % ["core" "modules" 0 "imports"] ["m1"])]
               ["U02-CORE-CONTRACT" #(assoc-in % ["core" "dependencies"] ["m1"])]
               ["U02-CORE-CONTRACT" #(assoc-in % ["core" "functions" 0 "cases" 0 "params"]
                                                 ["b0" "b2" "b1"])]
               ["U02-CORE-CONTRACT" #(assoc-in % ["core" "entries" 0 "case"] "1")]
               ["U02-NODE-TAG" #(assoc-in % ["core" "nodes" 2 "tag"] "call")]
               ["U02-NODE-EDGE-ORDER" #(assoc-in % ["core" "nodes" 1 "data" "else"] "n99")]
               ["U02-BINDING-TABLE" #(assoc-in % ["core" "bindings" 3 "id"] "b2")]]]
    (doseq [[id mutate] cases]
      (is (catches-u02? id
                        #(export/validate-entry-request
                          (:package (rehashed-result (mutate package))) request))
          (str "Expected closed consumer refusal " id)))))

(deftest reconstructed-graph-retains-literal-constant-references
  (let [input (selector-input)
        [start end] (get-in input [:body :bindings 0 :init :else :span])
        text (:text input)
        updated-text (str (subs text 0 start) "7    " (subs text end))
        input (-> input
                  (assoc :text updated-text :digest (uc01/sha256 (uc01/utf8-bytes updated-text)))
                  (assoc-in [:body :bindings 0 :init :else]
                            {:tag :literal :type "I64" :span [start (inc start)] :value 7}))
        package (:package (export/project input))
        checked (export/validate-entry-request package (selector-entry-request))]
    (is (= [{"datum" {"tag" "int" "value" "7"} "id" "c0" "type" "I64"}]
           (get-in package ["core" "constants"])))
    (is (= "c0" (get-in checked [:graph :sites 4 :constant])))
    (is (= ["n2" "n3" "n5"] (mapv :site (get-in checked [:graph :reads]))))))
