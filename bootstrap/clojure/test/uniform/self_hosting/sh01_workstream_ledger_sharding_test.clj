(ns uniform.self-hosting.sh01-workstream-ledger-sharding-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.string :as str])
  (:import (java.nio.charset StandardCharsets)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)))

(System/setProperty "uniform.workstream-governance.library" "true")
(load-file "tools/validate_workstream_governance.clj")
(alias 'governance 'uniform.workstream-governance)

(def ^:private contract-path "contracts/workstream-governance.json")
(def ^:private manifest-path "contracts/workstream-ledger.json")

(defn- errors-have? [errors diagnostic]
  (boolean (some #(str/starts-with? % (str diagnostic " ")) errors)))

(deftest canonical-sharded-ledger-and-migration-parity-pass
  (testing "the compact manifest decodes every migrated v1 record"
    (let [manifest (governance/load-json manifest-path)]
      (is (= 2 (get manifest "schema_version")))
      (is (= "uniform/workstream-ledger-v2" (get manifest "contract_id")))
      (is (= (count (get manifest "records"))
             (get manifest "record_count")))
      (is (= (count (filter #(get % "terminal")
                            (get manifest "records")))
             (get manifest "terminal_count")))
      (is (= (count (remove #(get % "terminal")
                            (get manifest "records")))
             (get manifest "active_count")))
      (is (= "exact" (get-in manifest ["migration" "parity"])))
      (is (= 114 (get-in manifest ["migration" "decoded_record_count"]))))
    (is (empty? (governance/validate-documents contract-path manifest-path)))))

(deftest active-reservations-retain-candidate-identity
  (let [manifest (governance/load-json manifest-path)
        active (filter #(not (get % "terminal")) (get manifest "records"))]
    (is (= (get manifest "active_count") (count active)))
    (is (= (count active)
           (count (set (map #(get % "id") active)))))
    (is (every? #(str/starts-with? (get % "path") "contracts/workstream-active/")
                active))))

(deftest sharded-manifest-tamper-fails-with-wg013
  (let [manifest (governance/load-json manifest-path)
        changed-path (assoc-in manifest ["records" 0 "path"] "../outside.json")]
    (is (errors-have? (governance/validate-ledger changed-path) "WG013"))))

(deftest historical-source-id-is-specific-to-the-retained-v1-bytes
  (let [manifest (governance/load-json manifest-path)]
    (is (= "gravity/workstream-ledger-v1" (get-in manifest ["migration" "source_contract_id"])))
    (doseq [[field change] [["source_path" "../unrelated.json"]
                            ["parity" "unchecked"]
                            ["decoded_record_count" -1]
                            ["decoded_record_count" (inc (get manifest "record_count"))]
                            ["source_sha256" (apply str (repeat 64 "0"))]
                            ["source_contract_id" "uniform/workstream-ledger-v1"]]]
      (is (errors-have? (governance/validate-ledger
                         (assoc-in manifest ["migration" field] change))
                        "WG013")))))

(deftest content-tamper-is-detected-through-filesystem-validation
  (let [manifest (governance/load-json manifest-path)
        tampered (assoc manifest "aggregate_sha256" (apply str (repeat 64 "0")))
        temporary (Files/createTempFile "uniform-workstream-ledger-" ".json"
                                        (make-array FileAttribute 0))]
    (try
      (Files/write temporary
                   (.getBytes (str (governance/canonical-json tampered) "\n")
                              StandardCharsets/UTF_8)
                   (make-array java.nio.file.OpenOption 0))
      (is (errors-have? (governance/validate-documents
                         contract-path (str temporary))
                        "WG013"))
      (finally
        (Files/deleteIfExists temporary)))))
