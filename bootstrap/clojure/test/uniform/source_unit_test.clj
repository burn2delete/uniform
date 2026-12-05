(ns uniform.source-unit-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.source-unit :as source-unit]))

(deftest canonical-source-extension-policy-is-extracted
  (testing "the policy allows only the canonical case-sensitive .uform extension"
    (is (= #{".uform"}
           source-unit/canonical-source-extensions))
    (is (= 1 (count source-unit/canonical-source-extensions)))
    (doseq [extension [".uform"]]
      (is (contains? source-unit/canonical-source-extensions extension))
      (is (true? (source-unit/uniform-source?
                  (str "module" extension)))))
    (doseq [extension [".qst" ".QST" ".UFORM"]]
      (is (false? (source-unit/uniform-source?
                  (str "module" extension)))))))

(deftest source-extension-and-kind-preserve-bootstrap-edge-cases
  (testing "ordinary and path-like names use the final dot"
    (doseq [[path expected-extension expected-kind]
            [["module.uform" ".uform" :uniform-branded-source]
             ["module.qst" ".qst" :uniform-source]
             ["src/nested/module.uform" ".uform" :uniform-branded-source]
             ["/tmp/nested/module.qst" ".qst" :uniform-source]
             ["module.uform.backup" ".backup" :uniform-source]
             ["module..uform" ".uform" :uniform-branded-source]
             ["module." "." :uniform-source]
             ["module" nil :uniform-source]
             [".uform" nil :uniform-source]
             [".qst" nil :uniform-source]
             ["" nil :uniform-source]
             [nil nil :uniform-source]]]
      (is (= expected-extension
             (source-unit/uniform-source-extension path))
          path)
      (is (= expected-kind
             (source-unit/uniform-source-kind path))
          path)))
  (testing "invalid extensions are not accidentally accepted"
    (doseq [path ["module.txt"
                  "module.qst"
                  "module.QST"
                  "module.UFORM"
                  "module"
                  ".uform"]]
      (is (false? (source-unit/uniform-source? path)) path)
      (is (= :uniform-source
             (source-unit/uniform-source-kind path))
          path)))
  (testing "the existing File name semantics are retained for separators"
    (doseq [path ["dir/module.uform"
                  "dir\\module.uform"
                  "dir/with.dots/module.uform"]]
      (is (= (source-unit/uniform-source-extension path)
             (source-unit/uniform-source-extension (java.io.File. path)))
          path))))

(deftest source-extension-functions-are-deterministic-and-provenance-preserving
  (let [paths [nil
               "module.uform"
               "module.qst"
               "module.txt"
               "/checkout/src/module.uform"
               "./src/../src/module.uform"]
        snapshot (mapv (fn [path]
                         [(source-unit/uniform-source-extension path)
                          (source-unit/uniform-source-kind path)
                          (source-unit/uniform-source? path)])
                       paths)]
    (is (= snapshot
           (mapv (fn [path]
                   [(source-unit/uniform-source-extension path)
                    (source-unit/uniform-source-kind path)
                    (source-unit/uniform-source? path)])
                 paths)))
    (is (= ".uform"
           (source-unit/uniform-source-extension
            (java.io.File. "/checkout/src/module.uform"))))
    (is (= :uniform-branded-source
           (source-unit/uniform-source-kind
            (java.io.File. "/checkout/src/module.uform"))))))

(deftest source-unit-namespace-contract-is-narrow-and-acyclic
  (let [contract-var
        (get (ns-interns 'uniform.source-unit) 'namespace-contract)
        contract (var-get contract-var)]
    (is (true? (:private (meta contract-var))))
    (is (= 'uniform.source-unit (:namespace contract)))
    (is (= :stage0-canonical-source-extension-metadata
           (:contract-boundary contract)))
    (is (= #{'canonical-source-extensions
             'uniform-source-extension
             'uniform-source?
             'uniform-source-kind}
           (set (keys (:public-api contract)))))
    (is (= [:supplied-source-path] (:artifact-inputs contract)))
    (is (= [:source-extension :source-kind]
           (:artifact-outputs contract)))
    (is (= ['clojure.core 'java.io.File]
           (get-in contract [:dependency-direction :requires])))
    (is (= ['uniform.bootstrap 'uniform.diagnostics]
           (get-in contract [:dependency-direction :forbids])))
    (is (some #{:source-unit-identity}
              (get-in contract [:ownership :does-not-own])))
    (is (empty? (ns-aliases 'uniform.source-unit)))
    (is (= #{'canonical-source-extensions
             'uniform-source-extension
             'uniform-source?
             'uniform-source-kind}
           (set (keys (ns-publics 'uniform.source-unit)))))
    (is (true? (:bootstrap-hosted? contract)))
    (is (true? (:clojure-seed-boundary? contract)))
    (is (false? (:self-hosted? contract)))))
