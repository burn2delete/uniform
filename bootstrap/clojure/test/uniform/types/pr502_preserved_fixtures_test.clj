(ns uniform.types.pr502-preserved-fixtures-test
  "Exact source preservation controls for the remaining PR502 fixture families.

  These files are deliberately outside accepted fixtures. The test proves
  byte conservation and .uform/.qst pairing only; it does not claim reader,
  C7, verifier, lowering, runtime, or source-product acceptance."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]))

(def ^:private fixture-digests
  {"compact-source-proof-interval" "b73cb794e6ef937a8fa786c6a6d5ae91afced2457d34367e07ce50f72306ccec"
   "compact-source-proof-minimum" "cb92409e01b28c9218c631327a104a07dcb14c4c9d867d4b97557b074e832e6b"
   "function-verifier-qualified-map-get" "b439f8e6d9c61514b43f2dfdc1b9fa24098fb4b572bceaf6258b788abef3f8c2"
   "function-verifier-work-ledger" "e6b94351a53e5be02a1471bdeeae4952a79902bf456cb940a12cadcf89712f1b"
   "local-runtime-bare-set-equality" "a65f559b1bb75251268783e6addc406a5eea5359f97ea041b008157631f0f373"})

(defn- fixture-path [stem extension]
  (str "bootstrap/clojure/fixtures/self-hosting/sh-08/preserved/"
       stem extension))

(defn- sha256 [path]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (.update digest (java.nio.file.Files/readAllBytes
                     (java.nio.file.Paths/get path (make-array String 0))))
    (format "%064x" (java.math.BigInteger. 1 (.digest digest)))))

(deftest preserved-fixtures-are-exact-and-byte-paired
  (doseq [[stem expected] fixture-digests]
    (let [uniform (fixture-path stem ".uform")
          qst (fixture-path stem ".qst")]
      (is (.exists (io/file uniform)) (str "missing preserved source: " uniform))
      (is (.exists (io/file qst)) (str "missing preserved companion: " qst))
      (is (= expected (sha256 uniform)) (str "source changed: " uniform))
      (is (= expected (sha256 qst)) (str "companion changed: " qst))
      (is (= (slurp uniform) (slurp qst))
          (str "source and companion differ: " stem)))))
