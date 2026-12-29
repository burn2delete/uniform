(ns sim-boot-test
  "Cross-repository fixtures for the simulator compiler. Run from uniform."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is run-tests testing]]
            [uniform.bootstrap :as b]
            [uniform.compiler.sim-boot :as boot]
            [uniform.reader :as reader]))

(def os (or (first *command-line-args*) "../uniform-os"))
(def computer (or (second *command-line-args*) "../uniform-computer"))
(def path (str os "/boot/start.uform"))
(def source (b/read-uniform-source-text path))
(def board-path (str computer "/sim/boot.edn"))
(def board (boot/read-board board-path))

(defn with-file [text f]
  (let [file (java.io.File/createTempFile "sim-boot-" ".uform")]
    (try
      (spit file text :encoding "UTF-8")
      (f (.getPath file))
      (finally (.delete file)))))

(defn diagnostic [thunk]
  (try (thunk) nil
       (catch clojure.lang.ExceptionInfo e (ex-data e))))

(defn rejected [id f]
  (let [d (diagnostic f)]
    (is (= id (:id d)))
    (is (= :kernel (:profile d)))
    (is (and (:form-id d) (:source-span d) (seq (:remediation d))))))

(deftest builds-real-snapshot
  (let [a (boot/build path board)]
    (is (= a (with-file source #(boot/build % board))))
    (is (false? (:deployable a)))
    (is (= 160 (get-in a [:frame :bytes])))
    (is (= 6 (get-in a [:frame :maxTests])))
    (is (= 8 (count (:inputs a))))
    (is (= (:sourceSha256 a) (b/sha256-hex source)))
    (is (= (:projectionSha256 a) (b/sha256-hex (:silicon a))))
    (is (= [:eq 'pc 0] (get-in a [:mir :branch])))
    (is (= ['timer/arm 4] (get-in a [:mir :yes :yes :return])))
    (is (every? integer? (get-in a [:mir :yes :yes :bytes])))
    (let [changed (with-file (str/replace source "(timer/arm 4)" "(timer/arm 9)")
                    #(boot/build % board))]
      (is (not= (:projectionSha256 a) (:projectionSha256 changed)))
      (is (str/includes? (:silicon changed) " 521 ")))))

(deftest checks-every-arm
  (doseq [[before after id]
          [["(:safety :safe)" "(:safety :unsafe)" "P7-AUTHORITY"]
           ["(:safety :safe)" "(:safety :safe) (:safety :safe)" "P7-AUTHORITY"]
           [":hardware/interrupt" ":host/io" "P7-AUTHORITY"]
           ["^Bool pending" "^I64 pending" "P7-ABI"]
           ["(if pending" "(if epoch" "P7-ABI"]
           ["(= pc 2)" "(= ready 2)" "P7-ABI"]
           ["(uart/write octet)" "(uart/write 17)" "P7-ABI"]
           ["(timer/arm 4)" "(timer/arm 0)" "P7-INTERRUPT"]
           ["(timer/arm 4)" "(timer/arm 4294967296)" "P7-INTERRUPT"]
           ["(timer/ack)" "(timer/ack generation)" "P7-INTERRUPT"]
           ["(cpu/iret)" "(cpu/wait)" "P7-INTERRUPT"]
           ["(cpu/retry)" "(step)" "P7-ABI"]
           ["(cpu/halt)" "(host/foreign-object)" "P7-ABI"]
           ["(cpu/retry)" "(if (= 0 0) (cpu/retry) (host/load))" "P7-ABI"]]]
    (testing after
      (with-file (str/replace source before after)
        (fn [p] (rejected id #(boot/build p board))))))
  (with-file (str source "\n(def helper 0)\n")
    (fn [p] (rejected "P7-ABI" #(boot/build p board)))))

(deftest authority-and-layout
  (doseq [[k value id] [[:target :hosted "P7-ABI"]
                        [:irq 1 "P7-ABI"]
                        [:rom [0 1] "P7-ABI"]
                        [:external-object "foreign.o" "P7-ABI"]
                        [:providers #{:timer0 :uart0} "P7-MMIO"]
                        [:effects #{:memory/mmio} "P7-AUTHORITY"]
                        [:capabilities #{:hardware/interrupt} "P7-AUTHORITY"]
                        [:scratch [68719476736 144] "P7-HIDDEN-ALLOC"]
                        [:scratch [68719476736 272] "P7-MMIO"]
                        [:scratch [68719476736 161] "P7-MMIO"]
                        [:timer (:uart board) "P7-MMIO"]]]
    (testing (str k)
      (rejected id #(boot/build path (assoc board k value)))))
  (is (= 160 (get-in (boot/build path (assoc-in board [:scratch 1] 160)) [:frame :bytes])))
  (is (= board (with-file (str (pr-str board) " ; end of board\n") boot/read-board))))

(deftest requires-one-edn-board
  (doseq [text ["" "[]" "{:platform " "{:irq 1 :irq 2}"
                (str (pr-str board) " {")
                (str (pr-str board) " :uniform.compiler.sim-boot/eof")]]
    (testing text
      (let [d (diagnostic #(with-file text boot/read-board))]
        (is (= "P7-ABI" (:id d)))
        (is (seq (:remediation d)))))))

(deftest uniform-os-fixtures
  (let [p "tests/boot.uform"
        text (b/read-uniform-source-text (str os "/" p))
        parsed (reader/with-stage0-host-numeric-literals
                 #(b/c2-reader-products-clojure-oracle p text b/standard-reader-options))
        rows (:value (first (:form-tree parsed)))]
    (is (= 1 (count (:root-form-ids parsed))))
    (is (vector? rows))
    (is (every? #(and (vector? %) (= 9 (count %))) rows))
    (is (= #{85 256 257 258 259 260 516} (set (map last rows))))))

(let [{:keys [fail error]} (run-tests 'sim-boot-test)]
  (when (pos? (+ fail error)) (System/exit 1)))
