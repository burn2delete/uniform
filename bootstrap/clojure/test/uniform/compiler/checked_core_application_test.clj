(ns uniform.compiler.checked-core-application-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.backend.js :as js]
            [uniform.backend.js-checked-mir :as backend]
            [uniform.c2-pass-cache :as cache]
            [uniform.cli.compile-request :as compile-request]
            [uniform.compiler.checked-targets :as targets]
            [uniform.compiler.silicon-target :as silicon]
            [uniform.compiler.application :as application]
            [uniform.compiler.checked-core-binding-report :as bindings]
            [uniform.compiler.checked-core-export :as export]
            [uniform.compiler.checked-core-identity :as identities]
            [uniform.compiler.selector-evidence :as selector-evidence]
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

(defn- application-private [name]
  (deref (ns-resolve 'uniform.compiler.application name)))

(defn- checked-core-c11-input-for [job request]
  (let [payload ((application-private 'checked-core-target-payload) job)
        context ((application-private 'checked-core-target-context)
                 payload "js-ts" request)]
    ((application-private 'checked-core-c11-input)
     (get-in payload [:candidate :package]) (:evidence payload)
     (:preauthorization payload) (:selected context) request)))

(defn- reseal-evidence [report]
  (let [bytes (uc01/canonical-bytes report)]
    {:report report :bytes bytes :digest (uc01/sha256 bytes)
     :report-id (uc01/identity "uniform-evidence-join" report)}))

(defn- reseal-plan [plan]
  (let [bytes (uc01/canonical-bytes plan)]
    {:plan plan :bytes bytes :digest (uc01/sha256 bytes)
     :plan-id (uc01/identity "uniform-checked-core-preauthorization-plan" plan)}))

(defn- reseal-producer [result producer]
  ;; Rebind both complete reports, including the identity rows which
  ;; consume the binding report. An outer-digest refusal is insufficient.
  (let [binding (bindings/project (:binding-producer-tables producer) (:package result))
        previous (:binding-report-digest producer)
        rebind (fn [row]
                 (update row "inputs" #(mapv (fn [id] (if (= id previous) (:digest binding) id)) %)))
        report (update (:identity-report producer) "rows" #(mapv rebind %))
        changed (assoc producer :binding-report (:report binding)
                       :binding-report-digest (:digest binding)
                       :identity-report report
                       :identity-report-digest (uc01/sha256 (uc01/canonical-bytes report)))]
    (assoc result :producer changed
           :producer-id (bootstrap/p15-s23-c6c10-canonical-digest selector changed))))

(defn- rebind-core [result core]
  ;; The changed graph is still a legal UC01 program. Regenerate its
  ;; envelope and both request IDs while holding the C6 producer fixed.
  (let [old (:package result)
        id (uc01/identity "core" core)
        evidence (assoc (get old "evidence") "coreId" id)
        links {"coreId" id "evidenceId" (uc01/identity "evidence" evidence)}
        requests (mapv #(merge % links) (get old "requests"))
        package (-> old (assoc "core" core "evidence" evidence "requests" requests)
                    (update "integrity" merge links))
        bytes (uc01/canonical-bytes package)
        candidate {:package package :bytes bytes :digest (uc01/sha256 bytes)
                   :request-ids (mapv #(uc01/identity "request" %) requests)}]
    (is (export/verify-package candidate))
    (reseal-producer candidate
                     (-> (:producer result)
                         (assoc :requests (selector-evidence/commitments candidate)
                                :package-digest (:digest candidate))
                         (assoc-in [:binding-producer-tables :core-id] id)
                         (assoc-in [:identity-report "coreId"] id)))))

(defn- check-local-reprojection [result evidence]
  (let [{:keys [producer package digest]} result
        check (fn [changed]
                (let [candidate (reseal-producer result changed)
                      p (:producer candidate)
                      wrapper (reseal-evidence
                               (-> (:report evidence)
                                   (assoc "identityReport" (:identity-report p)
                                          "bindingReport" (:binding-report p))
                                   (update "subjects" assoc
                                           "bindingReportId" (:binding-report-digest p)
                                           "identityReportId" (:identity-report-digest p)
                                           "producerId" (:producer-id candidate))))]
                  (:missing-fact
                   (refusal #(application/validate-checked-core-evidence candidate wrapper)))))]
    (testing "the C6 root must hash request zero before any downstream comparison"
      (is (= :exact-c6-artifact-id
             (check (-> producer
                        (assoc-in [:checked-core :artifact-id] digest)
                        (assoc-in [:graph :root-digests] [digest]))))))
    (testing "all identity rows and roots are reconstructed even after rehashing"
      (doseq [[path value] [[["roots"] []] [["rows" 0 "node"] digest]
                            [["rows" 0 "operands"] []] [["rows" 0 "inputs"] []]
                            [["rows" 0 "rule"] "changed"]]]
        (is (= [:u05-identity-reprojection "U03-LOCAL-REPORT"]
               (check (assoc-in producer (into [:identity-report] path) value))) (str path)))
      (is (= [:u05-identity-reprojection "U03-LOCAL-IDENTITIES"]
             (check (assoc-in producer [:producer-identities 0 :node] digest)))))
    (testing "the read and definition projections must match C5, C6 and the package"
      (doseq [[path value] [[[:locals 0 :producer-use :symbol-index] "77"]
                            [[:bindings 0 :mode] "move"] [[:resolved-uses] []]
                            [[:lexical-definitions] []]]]
        (is (= [:u05-identity-reprojection "U03-BINDING-LOCAL-TABLES"]
               (check (assoc-in producer (into [:binding-producer-tables] path) value))) (str path))))
    (testing "a rehashed envelope cannot change admissions, provenance or digest-graph evidence"
      (let [physical (assoc (:physical producer) "sourceId" digest)]
        (doseq [altered [(assoc producer :physical physical
                                :physical-id (uc01/identity "physical" physical))
                         (assoc-in producer [:graph :graph-proof-id] digest)
                         (assoc-in producer [:admissions 0 :policy :safety] :unsafe)
                         (update producer :admissions
                                 #(mapv (fn [a] (assoc-in a [:source :byte-count] 1)) %))]]
          (is (= :u05-producer-reprojection (check altered))))))
    (testing "another in-scope I64 read is valid in isolation but disagrees with C6"
      (let [core (assoc-in (get package "core") ["nodes" 3 "data" "binding"] "b2")
            changed (rebind-core result core)]
        (is (= [:u05-identity-reprojection "U03-LOCAL-PAYLOAD"]
               (:missing-fact (refusal #(application/validate-checked-core-evidence
                                         changed evidence)))))))
    (testing "the local comparison independently checks the order of if and let edges"
      (doseq [[path value reason] [[["nodes" 1 "data" "then"] "n4" "U03-IF-PAYLOAD"]
                                   [["nodes" 0 "data" "body"] "n1" "U03-LET-PAYLOAD"]]]
        (let [core (assoc-in (get package "core") path value)
              changed (-> package (assoc "core" core)
                          (assoc-in ["integrity" "coreId"] (uc01/identity "core" core)))]
          (is (= reason (:id (refusal #(identities/verify-local-projection!
                                       changed producer))))))))
    (testing "the source-facing projectors still require matching source bytes"
      (let [input {:package package :checked-core (:checked-core producer)
                   :resolved (get-in producer [:parent-projection :resolved])
                   :verification (:verification producer)
                   :binding-report-digest (:binding-report-digest producer)
                   :source {:digest (get-in producer [:checked-core :parents :source])
                            :function-span (get-in producer [:checked-core :function :span])
                            :text "different"}}]
        (is (= "U03-PRODUCER-CONTEXT" (:id (refusal #(identities/producer-identities input)))))
        (is (= "U03-SCALAR-SHAPE" (:id (refusal #(identities/project input)))))))))

(defn- check-producer-reports [{:keys [producer package]}]
  (let [{:keys [identity-report binding-report identity-report-digest binding-report-digest]} producer
        rows (get identity-report "rows")
        joins (get binding-report "bindingJoins")
        core (get package "core")
        ids #(mapv (fn [r] (get r "id")) (get core %))
        shared ["coreId" "sourceId" "provenanceId"]]
    (is (= "uniform.export.subjects.0" (get identity-report "kind")))
    (is (= "uniform.export.bindings.0" (get binding-report "kind")))
    (is (= (select-keys (get package "integrity") shared)
           (select-keys identity-report shared)
           (select-keys binding-report shared)))
    (is (= identity-report-digest (uc01/sha256 (uc01/canonical-bytes identity-report))))
    (is (= binding-report-digest (uc01/sha256 (uc01/canonical-bytes binding-report))))
    (is (= ["m0" "d0" "e0"] (mapv #(get % "subject") (get identity-report "roots"))))
    (is (= (into ["f0"] (concat (ids "bindings") (ids "nodes")))
           (mapv #(get % "subject") rows)))
    (is (= (mapv str (range (count rows))) (mapv #(get % "index") rows)))
    (is (= (count rows) (count (set (map #(get % "node") rows)))))
    (is (= (ids "bindings") (mapv #(get % "canonicalBinding") joins)))
    (is (= (mapv #(get % "id") (filter #(= "local" (get % "tag")) (get core "nodes")))
           (mapv #(get % "canonicalNode")
                 (sort-by #(parse-long (get % "sourceOrder")) (mapcat #(get % "uses") joins)))))))

(deftest file-identity-travels-with-the-secure-snapshot
  (let [text (slurp selector :encoding "UTF-8")
        read-bound cache/file-bound-source-snapshot!]
    (with-source text
      (fn [path]
        (let [original (read-bound path)
              ordinary (cache/source-snapshot! path)
              observed (atom [])]
          (is (seq (:file-key original)))
          (is (not (contains? ordinary :file-key)))
          (is (= (dissoc original :bytes :file-key) (dissoc ordinary :bytes)))
          (with-source text
            (fn [replacement]
              ;; Replace the file after reading the requested path and before
              ;; reading its canonical spelling. Neither path nor bytes change.
              (with-redefs [cache/file-bound-source-snapshot!
                            (fn [source]
                              (let [snap (read-bound source)]
                                (when (= 1 (count (swap! observed conj (:file-key snap))))
                                  (Files/move (.toPath (java.io.File. ^String replacement))
                                              (.toPath (java.io.File. ^String path))
                                              (into-array java.nio.file.CopyOption
                                                          [java.nio.file.StandardCopyOption/REPLACE_EXISTING])))
                                snap))]
                (is (= :same-source-at-canonical-path
                       (:missing-fact (refusal #(application/export-checked-core path))))))))
          (is (= 2 (count (distinct @observed))))
          (is (= (:file-key original) (first @observed)))
          (is (= (:bytes-hash original) (:bytes-hash (read-bound path)))))))))

(deftest source-only-checked-core-export
  (let [{:keys [checked-core evidence preauthorization authority]}
        (application/export-checked-core-evidence selector)
        {:keys [producer package digest request-ids bytes] :as result} checked-core
        core (:checked-core producer)
        parents (:parents core)
        body (get-in core [:function :body])
        choice (get-in body [:bindings 0 :init])]
    (is (= :none authority))
    (check-local-reprojection result evidence)
    (is (= "uniform.checked-core.evidence-join"
           (get-in evidence [:report "kind"])))
    (is (= "0.1.0" (get-in evidence [:report "schema"])))
    (is (= "none" (get-in evidence [:report "authority"])))
    (is (= "validated" (get-in evidence [:report "status"])))
    (is (= "1" (get-in evidence [:report "producerReport" "requestCount"])))
    (is (= 2 (count (get-in evidence [:report "requests"]))))
    (is (= (get-in package ["provenance" "sources" 0 "digest"])
           (get-in evidence [:report "subjects" "sourceDigest"])))
    (is (= (get-in producer [:verification :diagnostics])
           (mapv keyword (get-in evidence [:report "producerReport" "diagnostics"]))))
    (is (= {:status :validated :authority :none :source-freshness :not-checked
            :digest (:digest evidence) :report-id (:report-id evidence)}
           (application/validate-checked-core-evidence result evidence)))
    (testing "local evidence validation recomputes the outer producer identity"
      (let [forged (assoc result :producer-id digest)]
        (is (= "U02-VERIFY"
               (:id (refusal #(application/validate-checked-core-evidence
                              forged evidence)))))))
    (testing "a rehashed changed C6 template fails its local structural join"
      (let [altered (assoc-in producer [:c6-report :artifact-template :artifact-id]
                              {:digest-ref 1})
            forged (assoc result :producer altered
                          :producer-id (bootstrap/p15-s23-c6c10-canonical-digest
                                        selector altered))]
        (is (= "U02-VERIFY"
               (:id (refusal #(application/validate-checked-core-evidence
                               forged evidence)))))))
    (testing "U05 rejects rehashed unknown receipt fields and inconsistent producer tables"
      (doseq [altered [(assoc producer :unregistered-private-field true)
                       (assoc producer :physical-id nil)
                       (update-in producer
                                  [:binding-producer-tables :resolution-index-projection
                                   "definitions"]
                                  conj digest)]]
        (let [forged (assoc result :producer altered
                            :producer-id (bootstrap/p15-s23-c6c10-canonical-digest
                                          selector altered))]
          (is (= "U02-VERIFY"
                 (:id (refusal #(application/validate-checked-core-evidence
                                 forged evidence))))))))
    (testing "malformed owner and builder parent keys are refused before digest projection"
      (doseq [parents [(-> (:parents core)
                           (update :owners #(-> % (dissoc :reader) (assoc :unexpected digest))))
                       (update (:parents core) :builder dissoc :plan)]]
        (let [altered (assoc-in producer [:checked-core :parents] parents)
              forged (assoc result :producer altered
                            :producer-id (bootstrap/p15-s23-c6c10-canonical-digest
                                          selector altered))]
          (is (= "U02-VERIFY"
                 (:id (refusal #(application/validate-checked-core-evidence
                                 forged evidence))))))))
    (let [plan (:plan preauthorization)
          pass-rows (get-in plan ["evidence" "passes"])
          c6-row (first (filter #(= "C6" (get % "stage")) pass-rows))
          export-row (first (filter #(= "export" (get % "stage")) pass-rows))
          evidence-id (get-in plan ["integrity" "evidenceId"])
          plan-requests (get plan "requests")]
      (is (= "uniform.checked-core.preauthorization-plan" (get plan "kind")))
      (is (= "proposal" (get plan "status")))
      (is (= "none" (get plan "authority")))
      (is (= digest (get plan "studyPackageDigest")))
      (is (= (get-in evidence [:report "producerReport" "id"]) (get c6-row "digest")))
      (is (= (uc01/sha256 (uc01/canonical-bytes (get plan "exportJoin")))
             (get export-row "digest")))
      (is (= (uc01/identity "evidence" (get plan "evidence")) evidence-id))
      (is (= ["js-ts" "silicon-i64"] (mapv #(get % "target") plan-requests)))
      (is (= (mapv #(assoc % "evidenceId" evidence-id) (get package "requests"))
             plan-requests))
      (is (= (mapv #(uc01/identity "request" %) plan-requests) (get plan "requestIds")))
      (is (= {:status :proposal :authority :none :source-freshness :not-checked
              :digest (:digest preauthorization) :plan-id (:plan-id preauthorization)
              :evidence-id evidence-id :request-ids (get plan "requestIds")}
             (application/validate-checked-core-preauthorization
              result evidence preauthorization)))
      (testing "rehashed plan changes are rejected"
        (let [tampered (assoc-in plan ["integrity" "evidenceId"] digest)]
          (is (= "U02-VERIFY"
                 (:id (refusal #(application/validate-checked-core-preauthorization
                                result evidence (reseal-plan tampered))))))))
      (testing "report and owner updates alter both derived request IDs"
        (doseq [field ["digest" "producer"]]
          (let [changed (update-in plan ["evidence" "passes"]
                                   (fn [rows]
                                     (mapv #(if (= "C6" (get % "stage"))
                                              (assoc % field digest) %) rows)))
                next-evidence-id (uc01/identity "evidence" (get changed "evidence"))
                next-requests (mapv #(assoc % "evidenceId" next-evidence-id)
                                    (get changed "requests"))
                next-ids (mapv #(uc01/identity "request" %) next-requests)]
            (is (= 2 (count (remove true? (map = next-ids (get plan "requestIds")))))
                field))))
      (testing "canonical map order keeps the export input list stable"
        (let [reverse-array-map #(into (array-map) (reverse (seq %)))
              reordered-report
              (-> (:report evidence)
                  (update "ownerHashes" reverse-array-map)
                  (update "builderPins" reverse-array-map)
                  (update-in ["producerReport" "ownerHashes"] reverse-array-map)
                  (update-in ["producerReport" "builderPins"] reverse-array-map))
              reordered-evidence (reseal-evidence reordered-report)]
          (is (java.util.Arrays/equals ^bytes (:bytes evidence)
                                       ^bytes (:bytes reordered-evidence)))
          (is (= {:status :proposal :authority :none :source-freshness :not-checked
                  :digest (:digest preauthorization) :plan-id (:plan-id preauthorization)
                  :evidence-id evidence-id :request-ids (get plan "requestIds")}
                 (application/validate-checked-core-preauthorization
                  result reordered-evidence preauthorization)))))
    (testing "sidecar tampering is rejected after its bytes and identity are recomputed"
      (let [report (:report evidence)
            mutations
            [[(assoc-in report ["sites" 0 "tag"] "local") "site tag"]
             [(update-in report ["sites" 0 "producerFacts"] dissoc "effects") "missing effects"]
             [(update-in report ["sites" 0 "producerFacts" "effects"] conj "io") "effect"]
             [(update-in report ["sites" 0 "producerFacts"] dissoc "capabilities") "missing capabilities"]
             [(update-in report ["sites" 0 "producerFacts"] dissoc "checks") "missing checks"]
             [(assoc-in report ["sites" 0 "producerFacts" "ownership"] "borrow") "ownership"]
             [(assoc-in report ["sites" 0 "producerFacts" "lifetime"] "static") "lifetime"]
             [(assoc-in report ["sites" 0 "producerFacts" "safety"] "unsafe") "safety"]
             [(assoc-in report ["sites" 0 "producerFacts" "type"] "Bool") "type"]
             [(update report "builderPins" assoc "builder" digest) "builder pin"]
             [(update report "ownerHashes" assoc "reader" digest) "owner hash"]
             [(assoc-in report ["producerReport" "diagnostics"] ["invented"]) "diagnostics"]
             [(assoc-in report ["subjects" "sourceDigest"] digest) "source digest"]
             [(assoc-in report ["bindings" 0 "producerMapping" "bindingId"] digest) "binding mapping"]
             [(assoc-in report ["requests" 0 "requestId"] digest) "request identity"]
             [(update report "requests" #(vec (reverse %))) "request order"]]]
        (doseq [[tampered label] mutations]
          (is (not= report tampered) label)
          (let [error (refusal #(application/validate-checked-core-evidence
                                 result (reseal-evidence tampered)))]
            (is (= "U02-VERIFY" (:id error)) label)
            (is (not= :validated (:status error)) label)))))
    (testing "malformed private sidecar values become stable refusals"
      (is (= "U02-VERIFY"
             (:id (refusal #(application/validate-checked-core-evidence
                             result (assoc evidence :report true)))))))
    (is (java.util.Arrays/equals ^bytes bytes ^bytes (:bytes checked-core))
        "the sidecar leaves UC01 bytes unchanged")
    (check-producer-reports result)
    (is (= [["n2"] ["n3"] ["n4"] ["n5"]]
           (mapv (fn [row] (mapv #(get % "canonicalNode") (get row "uses")))
                 (get-in producer [:binding-report "bindingJoins"]))))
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
    (is (= 2 (:version producer)))
    (is (= (:physical-id producer) (uc01/identity "physical" (:physical producer))))
    (is (= (.getCanonicalPath (java.io.File. selector))
           (get-in producer [:physical "bindings" 0 "path"])))
    (is (= (:source parents) (get-in producer [:physical "bindings" 0 "digest"])))
    (is (= (get-in package ["integrity" "sourceId"]) (get-in producer [:physical "sourceId"])))
    (is (not (str/includes? (String. ^bytes bytes "UTF-8") (get-in producer [:physical "workspace"]))))
    (let [verified (application/verify-checked-core-evidence!
                    selector result evidence preauthorization)]
      (is (= :proposal (:status verified)))
      (is (= :passed (:source-freshness verified)))
      (is (= :none (:authority verified)))
      (is (= (:plan-id preauthorization) (:plan-id verified))))
    (testing "a receipt from the original location cannot authorize an identical copy"
      (with-source (slurp selector :encoding "UTF-8")
        (fn [path]
          (is (= :exact-fresh-source-export
                 (:missing-fact (refusal #(application/verify-checked-core-export! path result))))))))
    (testing "tampering with the local receipt, any portable identity or a job is refused"
      (doseq [[path value]
              [[[:producer :checked-core :parents :source] digest]
               [[:producer :checked-core :parents :owners :reader] digest]
               [[:producer :checked-core :function :body :facts :span] [0 1]]
               [[:producer :checked-core :function :body :body :ordinal] 1]
               [[:producer :checked-core :policy :profile] :hosted]
               [[:producer :verification :status] :failed]
               [[:producer :identity-report "roots" 2 "subject"] "e1"]
               [[:producer :identity-report "rows" 0 "node"] digest]
               [[:producer :binding-report "bindingJoins" 1 "uses" 0 "canonicalNode"] "n4"]
               [[:producer :identity-report-digest] digest]
               [[:producer :physical-id] digest]
               [[:producer :binding-report-digest] digest]
               [[:producer :binding-producer-tables :subject-index-projection "bindings" 0 "node"] digest]
               [[:producer :binding-producer-tables :resolution-index-projection "rows" 0 "index"] "1"]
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
    (testing "recomputing both local hashes cannot transfer the entry to another producer"
      (let [report (assoc-in (:identity-report producer) ["rows" 0 "node"] digest)
            altered (assoc producer :identity-report report
                                    :identity-report-digest (uc01/sha256 (uc01/canonical-bytes report)))
            forged (assoc result :producer altered
                          :producer-id (bootstrap/p15-s23-c6c10-canonical-digest selector altered))]
        (is (= :exact-fresh-source-export
               (:missing-fact (refusal #(application/verify-checked-core-export! selector forged)))))))
    (testing "a fresh hash of a hand-edited local record is no substitute for replay"
      (let [altered (assoc-in producer [:checked-core :function :body :body :ordinal] 2)
            forged (assoc result :producer altered
                          :producer-id (bootstrap/p15-s23-c6c10-canonical-digest selector altered))]
        (is (= :exact-c6-report-subject
               (:missing-fact (refusal #(application/verify-checked-core-export! selector forged))))))))))

(deftest local-literal-comparison-preserves-the-exact-i64-value
  (with-source (str/replace (slurp selector :encoding "UTF-8")
                            "(if flag left right)" "9007199254740993")
    (fn [path]
      (let [{:keys [checked-core evidence]} (application/export-checked-core-evidence path)
            core (get-in checked-core [:package "core"])
            changed (rebind-core checked-core
                                 (assoc-in core ["constants" 0 "datum" "value"] "9007199254740992"))]
        (is (= [:u05-identity-reprojection "U03-LITERAL-PAYLOAD"]
               (:missing-fact (refusal #(application/validate-checked-core-evidence
                                         changed evidence)))))))))

(deftest explicit-consumer-request-validates-package-without-producer-receipt
  (let [{:keys [package bytes]} (application/export-checked-core selector)
        request {:module "convergence.scalar" :export "choose" :entry "e0"
                 :target "silicon-i64" :profile "silicon.inet-i64-uma64.0"
                 :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}
        checked (application/verify-checked-core-entry bytes package request)]
    (is (= :validated (:status checked)))
    (is (= :none (:authority checked)))
    (is (= ["b0" "b1" "b2"] (mapv :binding (:parameters checked))))
    (is (= ["n2" "n3" "n4" "n5"]
           (mapv :site (get-in checked [:graph :reads]))))
    (is (not (contains? checked :producer)))
    (is (uc01/digest-string? (:request-id checked)))
    (is (uc01/digest-string? (:core-id checked)))
    (is (= (uc01/sha256 bytes) (:package-digest checked)))))

(deftest one-checked-core-job-specializes-js-and-forwards-silicon
  (let [request {:module "convergence.scalar" :export "choose" :entry "e0"
                 :target "js-ts" :profile "js.checked.0"
                 :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}
        prepared (application/prepare-checked-core-targets selector)
        js (application/specialize-checked-core-js (:job prepared) request)
        silicon (application/forward-checked-core-silicon (:job prepared))
        receipt (:receipt js)]
    (is (:job prepared))
    (is (:evidence-bound prepared))
    (is (= :none (:authority prepared)))
    (is (uc01/digest-string? (:package-id prepared)))
    (is (uc01/digest-string? (:core-id prepared)))
    (is (= (:package-id prepared) (:package-id silicon)))
    (is (= (:core-id prepared) (:core-id js) (:core-id silicon)))
    (is (= (:package-request-ids prepared)
           [(:package-request-id js) (:package-request-id silicon)]))
    (is (= (:request-ids prepared)
           [(:evidence-request-id js) (:evidence-request-id silicon)]))
    (is (not= (:request-ids prepared) (:package-request-ids prepared)))
    (is (:evidence-bound js))
    (is (= :none (:authority js)))
    (is (= :uniform/mir-module (get-in js [:mir :artifact])))
    (is (= :passed (get-in js [:verification :status])))
    (is (= :core (get-in js [:mir :profile])))
    (is (= "js.checked.0" (get-in js [:mir :execution-profile])))
    (is (= "convergence.scalar" (get receipt "moduleId")))
    (is (= #{"f0"} (set (keys (get receipt "functionMap")))))
    (let [function-id (first (get-in js [:mir :function-order]))
          function-source (get-in js [:mir :functions function-id :source])
          producer-id (:producer-subject-id function-source)]
      (is (uc01/digest-string? producer-id))
      (is (= producer-id (get-in receipt ["functionMap" "f0" "producerSubjectId"])))
      (is (= producer-id (get-in js [:mir :source-map "f0" :producer-subject-id]))))
    (is (uc01/digest-string? (get receipt "mirContentId")))
    (is (uc01/digest-string? (get receipt "verificationId")))
    (is (= #{"n0" "n1" "n2" "n3" "n4" "n5"}
           (set (keys (get receipt "siteMap")))))
    (is (= [] (get-in receipt ["siteMap" "n1" "supportingProducerSubjectIds"])))
    (is (= #{"b0" "b1" "b2" "b3"}
           (set (keys (get receipt "bindingMap")))))
    (is (= 0 (:c11-products silicon)))
    (is (= (uc01/sha256 (:bytes silicon)) (:package-id prepared)))
    (is (:evidence-bound silicon))
    (is (= :none (:authority silicon)))
    (let [verified (application/verify-checked-core-js-specialization
                    (:job prepared) (:mir js) receipt)]
      (is (= :passed (:status verified)))
      (is (= (get receipt "mirContentId") (:mir-content-id verified)))
      (is (= (:receipt-id js) (:receipt-id verified))))
    (is (= "U07-TARGET-REQUEST"
           (:id (refusal #(application/specialize-checked-core-js
                           (:job prepared) (assoc request :profile "hosted"))))))
    (is (= "U07-TARGET-REQUEST"
           (:id (refusal #(application/specialize-checked-core-js
                           (:job prepared)
                           (assoc request :target "silicon-i64"
                                  :profile "silicon.inet-i64-uma64.0"))))))
    (doseq [types [nil (list "Bool" "I64" "I64")
                   ["Bool" "I64"] ["Bool" "I64" "I64" "I64"]]]
      (is (= "U07-TARGET-REQUEST"
             (:id (refusal #(application/specialize-checked-core-js
                             (:job prepared) (assoc request :parameter-types types)))))))
    (is (= "U07-RECEIPT-VERIFY"
           (:id (refusal #(application/verify-checked-core-js-specialization
                           (:job prepared) (assoc (:mir js) :execution-profile "other")
                           receipt)))))
    (is (= "U07-RECEIPT-VERIFY"
           (:id (refusal #(application/verify-checked-core-js-specialization
                           (:job prepared) (:mir js)
                           (assoc receipt "target" "silicon-i64"))))))
    (let [function-id (first (get-in js [:mir :function-order]))
          reordered (update-in (:mir js) [:functions function-id :block-order]
                               #(vec (reverse %)))
          rehashed-receipt
          (assoc receipt "mirContentId"
                 (bootstrap/p15-s23-c6c10-canonical-digest selector reordered))
          type-table (get-in js [:mir :type-table])
          type-fact-id (first (keys type-table))
          missing-type-row (update (:mir js) :type-table dissoc type-fact-id)
          rehashed-missing-type-receipt
          (assoc receipt "mirContentId"
                 (bootstrap/p15-s23-c6c10-canonical-digest selector missing-type-row))
          changed-profile (assoc (:mir js) :execution-profile "js.checked.other")
          rehashed-profile-receipt
          (assoc receipt "mirContentId"
                 (bootstrap/p15-s23-c6c10-canonical-digest selector changed-profile))
          retargeted (assoc (:mir js) :source-target :silicon-i64
                            :target-request :silicon-i64)
          rehashed-retargeted-receipt
          (assoc receipt "mirContentId"
                 (bootstrap/p15-s23-c6c10-canonical-digest selector retargeted))]
      (is (uc01/digest-string? (get rehashed-receipt "mirContentId")))
      (is (= "U07-RECEIPT-VERIFY"
             (:id (refusal #(application/verify-checked-core-js-specialization
                             (:job prepared) reordered rehashed-receipt)))))
      (is (map? type-table))
      (is (contains? type-table type-fact-id))
      (is (uc01/digest-string? (get rehashed-missing-type-receipt "mirContentId")))
      (is (= "U07-RECEIPT-VERIFY"
             (:id (refusal #(application/verify-checked-core-js-specialization
                             (:job prepared) missing-type-row
                             rehashed-missing-type-receipt)))))
      (is (= "U07-RECEIPT-VERIFY"
             (:id (refusal #(application/verify-checked-core-js-specialization
                             (:job prepared) changed-profile rehashed-profile-receipt)))))
      (is (= "U07-RECEIPT-VERIFY"
             (:id (refusal #(application/verify-checked-core-js-specialization
                             (:job prepared) retargeted rehashed-retargeted-receipt)))))
      (is (= "U07-RECEIPT-VERIFY"
             (:id (refusal #(application/verify-checked-core-js-specialization
                             (:job prepared) (:mir js)
                             (assoc-in receipt ["c11Owner" "sourceContentHash"]
                                       (str "sha256:" (apply str (repeat 64 "0")))))))))
      (let [owner-var (ns-resolve 'uniform.compiler.application
                                  'checked-core-target-c11-owner-binding)
            current-owner @owner-var
            stale-owner (fn [payload]
                          (assoc (current-owner payload) :source-content-hash
                                 (str "sha256:" (apply str (repeat 64 "1")))))
            drift (with-redefs-fn {owner-var stale-owner}
                    #(refusal (fn []
                                (application/verify-checked-core-js-specialization
                                 (:job prepared) (:mir js) receipt))))]
        (is (= "U07-RECEIPT-VERIFY" (:id drift)))))))

(deftest c11-adapter-preserves-nested-sites-and-unqualified-slash-binding
  (let [text (str/replace (slurp selector :encoding "UTF-8")
                          "(let [chosen (if flag left right)]\n    chosen)"
                          "(let [/ (if flag (if false left right) right)]\n    /)")]
    (with-source text
      (fn [path]
        (let [request {:module "convergence.scalar" :export "choose" :entry "e0"
                       :target "js-ts" :profile "js.checked.0"
                       :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}
              prepared (application/prepare-checked-core-targets path)
              result (application/specialize-checked-core-js (:job prepared) request)
              receipt (:receipt result)
              slash-binding (get-in receipt ["bindingMap" "b3"])
              nested-site-ids (keys (get receipt "siteMap"))]
          (is (= :passed (get-in result [:verification :status])))
          (is (= "let" (get slash-binding "role")))
          (is (<= 8 (count nested-site-ids)))
          (is (every? #(uc01/digest-string? (get % "producerSubjectId"))
                      (vals (get receipt "siteMap"))))
          (is (= (:core-id prepared) (:core-id result))))))))

(defn- assert-scalar-owners [binding js]
  (let [receipt (get-in js [:receipt "c11Owner"])
        functions (get-in binding [:plan :functions])
        hash-of (fn [f] (bootstrap/p15-s23-c11-mir-digest (get functions f)))
        function-hash (application-private 'checked-core-c11-function-hash)]
    (doseq [[field selected transport]
            [["builderSemanticHash" 'c11-build-scalar-functions-mir
              'c11-build-target-independent-mir]
             ["verifierSemanticHash" 'c11-verify-scalar-functions-mir
              'verify-c11-mir-module]]]
      (is (= (hash-of selected) (get receipt field)))
      (is (not= (hash-of transport) (get receipt field)))
      (doseq [invalid [(update-in binding [:plan :functions] dissoc selected)
                       (assoc-in binding [:plan :functions selected :arity] 0)]]
        (is (= "U07-C11-OWNER-IDENTITY"
               (:id (refusal #(function-hash invalid selected)))))))))

(defn- assert-capability-links [input mir]
  (let [table (:capability-table mir)
        function (get-in mir [:functions 'choose])
        operations (mapcat :instructions (vals (:blocks function)))]
    (is (seq operations))
    (is (= (set (map #(str (:node-id %) ":capability-fact") (:core-nodes input)))
           (set (keys table))))
    (doseq [subject (cons function operations)]
      (let [fact-id (get-in subject [:facts :capability-fact-id])
            fact (get table fact-id)]
        (is (string? fact-id))
        (is (= fact-id (:fact-id fact)))
        (is (= (get-in subject [:source :origin-id]) (:origin-id fact)))
        (is (= [#{} #{}] [(:required fact) (:granted fact)]))))))

(defn- assert-canonical-function-guards [invoke binding input mir]
  (let [root [:core-nodes (dec (count (:core-nodes input)))]
        attrs (conj root :attributes)]
    (doseq [bad [(dissoc input :root-node-ids)
                 (assoc input :root-node-ids [])
                 (assoc input :root-node-ids ["n0"])
                 (assoc input :root-node-ids ["f0" "f0"])
                 (assoc input :exports [])
                 (assoc input :exports ['other])
                 (assoc input :entrypoint 'other)
                 (assoc-in input [:source-core-input :module] 'other)
                 (assoc-in input (conj attrs :name) 'other)
                 (assoc-in input (conj attrs :exported?) false)
                 (assoc-in input (conj attrs :parameter-node-ids) ["b0" "b2" "b1"])
                 (assoc-in input (into root [:type :return]) :uniform/bool)
                 (assoc-in input (conj root :operands) [])
                 (assoc-in input [:core-nodes 1 :attributes :parameter-index] 2)
                 (assoc-in input [:capability-facts "f0" :fact-id] "b0:capability-fact")]]
      (doseq [report [(invoke binding 'c11-build-scalar-functions-mir [bad])
                      (invoke binding 'c11-verify-scalar-functions-mir [bad mir])]]
        (is (= :rejected (:status report)))
        (is (= "C11-MODULE" (get-in report [:diagnostics 0 :rule])))))))

(deftest silicon-first-forwarding-cross-job-receipts-and-c11-ingress-guards
  (let [request {:module "convergence.scalar" :export "choose" :entry "e0"
                 :target "js-ts" :profile "js.checked.0"
                 :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}
        nested-text (str/replace (slurp selector :encoding "UTF-8")
                                 "(if flag left right)"
                                 "(if flag (if false left right) right)")
        first-job (application/prepare-checked-core-targets selector)
        invoke-var (ns-resolve 'uniform.compiler.application
                               'checked-core-target-c11-invoke)
        current-invoke @invoke-var
        calls (atom [])]
    (doseq [bad-job [nil {} [] "not-a-job" :not-a-job (Object.)]]
      (is (= "U07-JOB"
             (:id (refusal #(application/forward-checked-core-silicon bad-job)))))
      (is (= "U07-JOB"
             (:id (refusal #(application/specialize-checked-core-js bad-job request))))))
    (with-redefs-fn
      {invoke-var (fn [binding function arguments]
                    (swap! calls conj function)
                    (current-invoke binding function arguments))}
      (fn []
        (let [silicon-first (application/forward-checked-core-silicon (:job first-job))]
          (is (= [] @calls))
          (is (= 0 (:c11-products silicon-first)))
          (is (:evidence-bound silicon-first))
          (is (= (:package-id first-job) (uc01/sha256 (:bytes silicon-first))))
          (let [first-js (application/specialize-checked-core-js (:job first-job) request)
                first-call-list @calls
                first-mir (:mir first-js)
                payload ((application-private 'checked-core-target-payload) (:job first-job))
                input (checked-core-c11-input-for (:job first-job) request)
                binding ((application-private 'checked-core-target-c11-owner-binding) payload)
                invoke (application-private 'checked-core-target-c11-invoke)
                bad-target (assoc input :source-target :silicon-i64)
                bad-target-product
                (invoke binding 'c11-build-scalar-functions-mir [bad-target])
                if-index (first (keep-indexed #(when (= :if (:source-operation %2)) %1)
                                             (:core-nodes input)))
                unsupported-operations [:throw :cleanup :global :closure]
                bad-carriers [nil false {} #{} '() "not-a-vector"]]
            (is (= ['c11-build-scalar-functions-mir
                    'c11-verify-scalar-functions-mir] first-call-list))
            (assert-scalar-owners binding first-js)
            (assert-capability-links input first-mir)
            (assert-canonical-function-guards invoke binding input first-mir)
            (is (:target-independent? first-mir)
                "target-independent MIR operations do not authorize retargeting a sealed JS product")
            (is (= :rejected (:status bad-target-product)))
            (doseq [operation unsupported-operations]
              (let [unsupported (update-in input [:core-nodes if-index]
                                           assoc :source-operation operation)
                    direct (invoke binding 'c11-scalar-core-problem [unsupported])
                    product (invoke binding 'c11-build-scalar-functions-mir [unsupported])]
                (is (= ["C11-MODULE" :canonical-scalar-operation-set] direct))
                (is (= :rejected (:status product)))
                (is (= "C11-MODULE" (get-in product [:diagnostics 0 :rule])))
                (is (= :canonical-scalar-operation-set
                       (get-in product [:diagnostics 0 :missing-fact])))))
            (doseq [carrier bad-carriers]
              (let [malformed (assoc input :core-nodes carrier)
                    direct (invoke binding 'c11-scalar-core-problem [malformed])
                    product (invoke binding 'c11-build-scalar-functions-mir [malformed])]
                (is (= ["C11-MODULE" :canonical-core-node-carrier] direct))
                (is (= :rejected (:status product)))
                (is (= "C11-MODULE" (get-in product [:diagnostics 0 :rule])))))
            (with-source nested-text
              (fn [path]
                (let [second-job (application/prepare-checked-core-targets path)
                      before-forward @calls
                      second-silicon (application/forward-checked-core-silicon (:job second-job))
                      after-forward @calls
                      second-js (application/specialize-checked-core-js (:job second-job) request)]
                  (is (= before-forward after-forward))
                  (is (= 2 (- (count @calls) (count after-forward))))
                  (is (= ['c11-build-scalar-functions-mir
                          'c11-verify-scalar-functions-mir]
                         (subvec @calls (count after-forward))))
                  (is (= 0 (:c11-products second-silicon)))
                  (is (not= (:package-id first-job) (:package-id second-job)))
                  (is (not= (get-in first-js [:receipt "mirContentId"])
                            (get-in second-js [:receipt "mirContentId"])))
                  (is (= :passed
                         (:status (application/verify-checked-core-js-specialization
                                   (:job first-job) (:mir first-js) (:receipt first-js)))))
                  (is (= :passed
                         (:status (application/verify-checked-core-js-specialization
                                   (:job second-job) (:mir second-js) (:receipt second-js)))))
                  (is (= "U07-RECEIPT-VERIFY"
                         (:id (refusal #(application/verify-checked-core-js-specialization
                                         (:job first-job) (:mir second-js)
                                         (:receipt second-js))))))
                  (is (= "U07-RECEIPT-VERIFY"
                         (:id (refusal #(application/verify-checked-core-js-specialization
                                         (:job second-job) (:mir first-js)
                                         (:receipt first-js)))))))))))))))

(deftest prepared-target-job-does-not-reread-application-source
  (let [source-path (Files/createTempFile "scalar-export-detached-" ".uform"
                                          (make-array FileAttribute 0))
        request {:module "convergence.scalar" :export "choose" :entry "e0"
                 :target "js-ts" :profile "js.checked.0"
                 :parameter-types ["Bool" "I64" "I64"] :result-type "I64"}]
    (try
      (spit (.toFile source-path) (slurp selector :encoding "UTF-8") :encoding "UTF-8")
      (let [prepared (application/prepare-checked-core-targets (str source-path))
            job (:job prepared)]
        (is (true? (Files/deleteIfExists source-path)))
        (let [forwarded (application/forward-checked-core-silicon job)
              specialized (application/specialize-checked-core-js job request)
              replay (application/verify-checked-core-js-specialization
                      job (:mir specialized) (:receipt specialized))]
          (is (:evidence-bound forwarded))
          (is (= (:package-id prepared) (uc01/sha256 (:bytes forwarded))))
          (is (= :passed (get-in specialized [:verification :status])))
          (is (= :passed (:status replay)))
          (is (= (:core-id prepared) (:core-id specialized)))))
      (finally (Files/deleteIfExists source-path)))))

(deftest source-authority-before-construction
  (let [text (slurp selector :encoding "UTF-8")]
    (doseq [[before after]
            [["convergence.scalar" "unapproved.scalar"]
             ["#{:js-ts :silicon-i64}" "#{:js-ts}"]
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
      (let [{:keys [package producer] :as export} (application/export-checked-core path)
            body (get-in producer [:checked-core :function :body])]
        (check-producer-reports export)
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

(deftest nested-initializer-precedes-the-next-outer-binder
  (with-source (str/replace (slurp selector :encoding "UTF-8")
                            "(let [chosen (if flag left right)]\n    chosen)"
                            "(let [x (let [y left] y) z x] z)")
    (fn [path]
      (let [x (application/export-checked-core path)
            graph (application/verify-checked-core-entry
                   (:bytes x) (:package x)
                   {:module "convergence.scalar" :export "choose" :entry "e0"
                    :target "silicon-i64" :profile "silicon.inet-i64-uma64.0"
                    :parameter-types ["Bool" "I64" "I64"] :result-type "I64"})
            sites (get-in graph [:graph :sites])
            joins (get-in x [:producer :binding-report "bindingJoins"])]
        (check-producer-reports x)
        (is (= ["b3" "b4" "b5"] (mapv #(get % "canonicalBinding") (drop 3 joins))))
        (is (= ["n0" "n1" "n0"] (mapv #(get % "definingSite") (drop 3 joins))))
        (is (= [{:binding "b3" :initializer "n1"}
                {:binding "b5" :initializer "n4"}]
               (:definitions (first sites))))
        (is (= [{:binding "b4" :initializer "n2"}]
               (:definitions (second sites))))
        (is (= ["b0" "b1" "b2" "b3" "b4" "b5"]
               (mapv :id (:bindings graph))))
        (is (= [["n4"] ["n3"] ["n5"]]
               (mapv (fn [row] (mapv #(get % "canonicalNode") (get row "uses")))
                     (drop 3 joins))))))))

(deftest same-spelling-has-three-distinct-definitions
  (let [text (str/replace (slurp selector :encoding "UTF-8")
                          "(let [chosen (if flag left right)]\n    chosen)"
                          "(let [left left left (if flag left right)] left)")]
    (with-source text
      (fn [path]
        (let [x (application/export-checked-core path)
              entry-check
              (application/verify-checked-core-entry
               (:bytes x) (:package x)
               {:module "convergence.scalar" :export "choose" :entry "e0"
                :target "silicon-i64" :profile "silicon.inet-i64-uma64.0"
                :parameter-types ["Bool" "I64" "I64"] :result-type "I64"})
              f (get-in x [:producer :checked-core :function])
              [initial last-binding] (get-in f [:body :bindings])
              uses [(get-in initial [:init :use]) (get-in last-binding [:init :then :use])
                    (get-in f [:body :body :use])]]
          (check-producer-reports x)
          (is (= [["n3"] ["n1"] ["n5"] ["n4"] ["n6"]]
                 (mapv (fn [row] (mapv #(get % "canonicalNode") (get row "uses")))
                       (get-in x [:producer :binding-report "bindingJoins"]))))
          (is (apply distinct? uses))
          (is (= [(get-in f [:parameters 1 :binding]) (:binding initial) (:binding last-binding)]
                 uses))
          (is (= ["b1" "b3" "b4"]
                 (mapv #(get-in x [:package "core" "nodes" % "data" "binding"]) [1 4 6])))
          (is (= ["b1" "b0" "b3" "b2" "b4"]
                 (mapv :binding (get-in entry-check [:graph :reads])))))))))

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

(deftest checked-target-grammar-is-closed-and-separate
  (let [args (fn [& flags] (into ["compile" selector "-o" "target/result"] flags))
        parse (fn [& flags]
                (compile-request/checked-shape!
                 (apply args flags) #(throw (ex-info "invalid" %))))
        js (parse "--target" "js-ts" "--lowering" "checked-core")
        joint (parse "--target" "silicon-i64" "--calendar" "scheduled" "--target" "js")]
    (is (= [:js-ts] (:targets js)))
    (is (nil? (:calendar js)))
    (is (= [:js-ts :silicon-i64] (:targets joint)))
    (is (= "scheduled" (:calendar joint)))
    (is (= [:silicon-i64] (:targets (parse "--calendar" "fixed" "--target" "silicon-i64"))))
    (is (not (compile-request/checked-targets? (args "--target" "js"))))
    (is (not (compile-request/checked-targets? (args "--target" "silicon-i64"))))
    (is (not (compile-request/checked-targets? (args "--target" "c" "--lowering" "verified-mir"))))
    (doseq [flags [["--target" "js" "--target" "js-ts" "--lowering" "checked-core"]
                   ["--target" "silicon-i64" "--lowering" "checked-core"]
                   ["--target" "silicon-i64" "--calendar" "auto"]
                   ["--target" "silicon-i64" "--calendar" "scheduled" "--calendar" "fixed"]
                   ["--target" "js" "--target" "c" "--calendar" "scheduled"]
                   ["--target" "js" "--calendar" "fixed"]
                   ["--target" "silicon-i64" "--calendar" "fixed" "--lowering" "runtime-derived"]
                   ["--target" "silicon-i64" "--calendar" "fixed" "--target" "silicon-i64"]
                   ["--target" "jvm" "--lowering" "checked-core"]
                   ["--target" "js" "--lowering" "checked-core" "--destination" "other.edn"]
                   ["--target" "js" "--lowering" "checked-core" "--output" "target/other"]
                   ["--target" "js" "--lowering" "checked-core" "--"]
                   ["--target" "js" "--lowering" "checked-core" "extra"]]]
      (is (seq (:missing-fields (refusal #(apply parse flags)))) (str flags)))
    (with-redefs [silicon/available? (constantly false)]
      (is (= [:js-ts] (targets/supported-targets)))
      (is (not (str/includes? (targets/help-text) "silicon-i64"))))
    (with-redefs [silicon/available? (constantly true)]
      (is (str/includes? (targets/help-text) "silicon-i64")))))

(deftest checked-target-refusals-before-compilation
  (let [path (str "target/checked-refusal-" (java.util.UUID/randomUUID))
        options {:source-path selector :targets [:js-ts :silicon-i64]
                 :calendar "scheduled" :output-path path}]
    (is (= "U08-REQUEST" (:id (refusal #(targets/compile-source! [:source-path selector])))))
    (let [counted (atom 0)
          using-comparator (into (sorted-map-by (fn [a b] (swap! counted inc) (compare a b))) options)]
      (reset! counted 0)
      (is (= "C11-MODULE" (:id (refusal #(targets/compile-source! using-comparator)))))
      (is (zero? @counted)))
    (with-redefs [application/prepare-checked-core-targets
                  (fn [_] (throw (AssertionError. "invalid request reached source construction")))
                  silicon/register!
                  (fn [_] (throw (ex-info "driver absent" {:id "U08-SILICON"
                                                            :missing-fact :registered-silicon-i64})))]
      (doseq [[k value] [[:calendar nil] [:calendar "scheduled-or-fixed"] [:targets [:jvm]]
                         [:targets [:silicon-i64 :js-ts]] [:targets [:js-ts :js-ts]]
                         [:targets [:js-ts]] [:targets []] [:receipt {:status :passed}]
                         [:authority :installed]]]
        (is (= "U08-REQUEST" (:id (refusal #(targets/compile-source! (assoc options k value)))))))
      (is (= "C14-INPUT" (:id (refusal #(targets/compile-source!
                                           (assoc options :output-path "target/../outside"))))))
      (let [failure (refusal #(targets/compile-source! options))]
        (is (= "U08-SILICON" (:id failure)))
        (is (= selector (get-in failure [:source-span :source])))
        (is (= 1 (get-in failure [:source-span :start :line]))))
      (is (not (.exists (java.io.File. path)))))))

(deftest target-artifact-uc01-carriers
  (let [value {"b" [nil false true {} [] "000" "-9223372036854775808" "9007199254740993"]
               "a" {"k" "a\u0000\t\n\"\\\ud83c\udf09"}}
        raw (uc01/canonical-bytes value)]
    (is (= value (uc01/decode-canonical raw)))
    (is (java.util.Arrays/equals ^bytes raw ^bytes (uc01/canonical-bytes (uc01/decode-canonical raw))))
    (doseq [seed [{} [] nil false {"\ue000" "BMP" "\ud800\udc00" "supplementary"}]
            n [47 48 49 128]]
      (let [nested (nth (iterate vector seed) n)]
        (is (= nested (uc01/decode-canonical (uc01/canonical-bytes nested))))))
    (let [depth 12000
          open (apply str (repeat depth "[{\"k\":"))
          close (apply str (repeat depth "}]"))
          result (uc01/decode-canonical (uc01/utf8-bytes (str open "false" close)))]
      (is (false? (nth (iterate #(get-in % [0 "k"]) result) depth)))
      (is (some? (refusal #(uc01/decode-canonical (uc01/utf8-bytes (str open "null")))))))
    (doseq [text ["" " " "{} " "{}{}" "0" "-1" "1e2" "nil" "[true,]" "[,]" "[null"
                  "[false,null,1]" "{\"z\":true,\"b\":false}" "{\"a\":null,\"a\":false}"
                  "{\"a\": true}" "{foo:true}" "\"\\n\"" "\"\\u0061\"" "\"\\ud800\""
                  "{\"a\":true,}" "{\"\":false,\"\":null}" "[{}{}]" "[null}" "\"x\ny\""
                  "{\"\\u001A\":false}" "{\"a\":1}" "\"\\u007f\"" "\"\\u0020\""
                  "{\"\ud800\udc00\":false,\"\ue000\":null}"]]
      (is (some? (refusal #(uc01/decode-canonical (uc01/utf8-bytes text)))) text))
    (is (some? (refusal #(uc01/decode-canonical (byte-array [(unchecked-byte 0xff)])))))))

(deftest checked-target-publication-is-atomic-on-late-refusal
  (let [path (str "target/checked-late-" (java.util.UUID/randomUUID))
        directory (.toPath (java.io.File. path))
        output (str path "/one")
        options {:source-path selector :targets [:js-ts] :calendar nil :output-path output}
        original backend/recheck-checked-module!
        entered (atom 0)]
    (try
      (with-redefs [silicon/register! (fn [_] (throw (AssertionError. "JS relied on Silicon")))
                    backend/recheck-checked-module!
                    (fn [job module]
                      (swap! entered inc)
                      (is (not (.exists (java.io.File. output))))
                      (original job module)
                      (throw (ex-info "Test refusal after staging" {:id "late-refusal"})))]
        (is (= "late-refusal" (:id (refusal #(targets/compile-source! options)))))
        (is (= 1 @entered))
        (is (empty? (seq (.listFiles (.toFile directory))))))
      (finally (js/delete-tree! directory)))))

;; A public transport fixture. Only the declared port layout is a target
;; constant. These synthetic identities and zero words test the compiler's
;; checks without reproducing a board, assembler or private test product.
(def ^:private selector-ports
  {"id" "silicon.inet-i64-uma64.port-adapter.0"
   "argumentOrder" (mapv (fn [n type offset width]
                           {"bindingId" (str "b" n) "position" n "selectorOffset" offset
                            "selectorWidth" width "slot" n "type" type})
                         ["0" "1" "2"] ["Bool" "I64" "I64"] ["2" "3" "3"] ["1" "0" "0"])
   "rawBankOrder" "one-word-per-argument-in-declaration-order"
   "rawWordEncoding" {"Bool" {"false" "1" "true" "2"}
                      "I64" {"formula" "18446744073709551616+n" "wordWidth" "128"
                             "minimum" "-9223372036854775808" "maximum" "9223372036854775807"}}
   "selectorLayout" {"argumentKinds" ["Bool"] "prefix" [false true] "suffix" [true]}})

(defn- image-fixture [packet calendar]
  (let [digest #(uc01/sha256 (uc01/canonical-bytes %))
        conf {"profile" "silicon.inet-i64-uma64.0" "machine" "uniform-silicon-inet-i64-uma64-128b-v0"
              "calendar" calendar "descriptor" (digest "descriptor")}
        registration (assoc conf "configurationDigest" (digest conf)
                            "interchangeLock" (digest "lock") "registry" (digest "registry"))
        hash (uc01/sha256 (byte-array (* 16 63)))]
    {"kind" "uniform.selector.static-image/0.1.0" "registration" registration
     "authority" "none" "admitted" false "installed" false "installable" false
     "romHex" (apply str (repeat (* 32 63) "0"))
     "manifest"
     (merge (packet "integrity")
            {"kind" "uniform.selector.install-subject/0.1.0" "authority" "none" "deployment" false
             "entry" "e0" "target" "silicon-i64" "schema" "0.1.0" "edition" "uniform.foundation.0"
             "coreFeatures" (get-in packet ["core" "requiredFeatures"]) "requiredFeatures" []
             "packageDigest" (digest packet) "sourceDigest" (get-in packet ["provenance" "sources" 0 "digest"])
             "requestId" (uc01/identity "request" (get-in packet ["requests" 1]))
             "fragment" "scalar-select.0" "registry" "0.2.0" "registryId" export/registry-digest
             "registryDigest" (registration "registry") "interchangeLock" (registration "interchangeLock")
             "configurationIdentity" (digest conf) "configuration" conf "portLayout" selector-ports
             "requirements" {"romWords" "63" "depth" "2" "stackWords" "16" "coldCallHeapWords" "12"}
             "format" "uniform-h-rom-le128/0.1" "imageLength" "63" "imageRawDigest" hash
             "segments" [{"kind" "rom" "base" "0" "length" "63" "wordBits" "128" "digest" hash}]})}))

(defn- with-image-transport [packet mutate replay run]
  (let [calendars ["scheduled" "fixed"]
        images (zipmap calendars (map #(image-fixture packet %) calendars))
        host (fn [cal] {:calendar cal :registration (get-in images [cal "registration"])})
        pins (into {} (for [cal calendars]
                        [cal (uc01/sha256 (uc01/canonical-bytes (:registration (host cal))))]))
        read-file #(Files/readAllBytes (.toPath (java.io.File. ^String %)))
        events (atom [])
        invoke (fn [{:keys [calendar]} op [pkg src claim]]
                 (swap! events conj op)
                 (is (= packet (uc01/decode-canonical (read-file pkg))))
                 (is (= (get-in packet ["provenance" "sources" 0 "digest"]) (uc01/sha256 (read-file src))))
                 (let [image (mutate (images calendar))]
                   (case op
                     "--build" (uc01/canonical-bytes image)
                     "--verify" (do (is (= image (uc01/decode-canonical (read-file claim))))
                                    (uc01/canonical-bytes (replay image))))))]
    (with-redefs-fn {#'silicon/register! host
                     (ns-resolve 'uniform.compiler.silicon-target 'registrations) pins
                     (ns-resolve 'uniform.compiler.silicon-target 'run-driver!) invoke}
      #(run events))))

(deftest silicon-images-require-the-selected-request-calendar-and-fresh-replay
  (let [job (:job (application/prepare-checked-core-targets selector))
        {:keys [package package-bytes source-bytes]} (application/checked-core-artifacts job)
        forwarded (application/forward-checked-core-silicon job)
        substitute (uc01/identity "request" (get-in package ["requests" 0]))
        scratch #(Files/createTempDirectory "selector-wire-" (make-array FileAttribute 0))
        mismatch #(assoc % "installed" true)
        exercise
        (fn [calendar mutate replay expected]
          (let [dir (scratch)]
            (try
              (doseq [[file raw] [["checked-core.uc01" package-bytes] ["source.uform" source-bytes]]]
                (Files/write (.resolve dir ^String file) ^bytes raw (make-array java.nio.file.OpenOption 0)))
              (with-image-transport package mutate replay
                (fn [events]
                  (let [build #(silicon/build! (silicon/register! calendar) package forwarded dir)]
                    (if expected
                      (let [failure (refusal build)]
                        (is (= ["U08-SILICON" expected] ((juxt :id :missing-fact) failure))))
                      (let [product (build)]
                        (is (= (* 63 16) (alength ^bytes (:rom product))))
                        (is (= (image-fixture package calendar) (uc01/decode-canonical (:bytes product))))))
                    (is (= (if (or (nil? expected) (= :independent-image-replay expected))
                             ["--build" "--verify"] ["--build"]) @events)))))
              (finally (js/delete-tree! dir)))))]
    (doseq [cal ["scheduled" "fixed"]]
      (testing cal
        (exercise cal identity identity nil)
        (doseq [[path value reason]
                [[["manifest" "requestId"] substitute :source-core-and-silicon-request]
                 [["manifest" "configurationIdentity"] substitute :single-context-calendar-and-abi]
                 [["manifest" "configuration" "calendar"] (if (= cal "fixed") "scheduled" "fixed")
                  :single-context-calendar-and-abi]
                 [["manifest" "portLayout" "argumentOrder" 1 "slot"] "2" :single-context-calendar-and-abi]
                 [["manifest" "imageLength"] "262145" :resource-bounds]
                 [["manifest" "requirements" "stackWords"] "8" :image-segment-and-resources]
                 [["manifest" "segments" 0 "length"] "62" :image-segment-and-resources]
                 [["manifest" "imageRawDigest"] substitute :image-segment-and-resources]
                 [["romHex"] "00" :le128-rom]
                 [["romHex"] (apply str (repeat (* 32 63) "1")) :image-segment-and-resources]]]
          (testing (pr-str path)
            (exercise cal #(assoc-in % path value) identity reason)))
        (exercise cal identity mismatch :independent-image-replay)))
    ;; Cross the actual joint driver boundary after JS has been staged.
    ;; No directory or sibling product may become visible on disagreement.
    (let [path (str "target/checked-replay-" (java.util.UUID/randomUUID))
          directory (.toPath (java.io.File. path))]
      (try
        (with-image-transport package identity mismatch
          (fn [events]
            (let [failure (refusal #(targets/compile-source!
                                     {:source-path selector :targets [:js-ts :silicon-i64]
                                      :calendar "fixed" :output-path (str path "/joint")}))]
              (is (= ["U08-SILICON" :independent-image-replay]
                     ((juxt :id :missing-fact) failure)))
              (is (= ["--build" "--verify"] @events))
              (is (empty? (seq (.listFiles (.toFile directory))))))))
        (finally (js/delete-tree! directory))))))
