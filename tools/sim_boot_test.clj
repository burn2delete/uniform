(ns sim-boot-test
  "Cross-repository fixtures for the simulator compiler. Run from uniform."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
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

(deftest protected-memory-preserves-the-boot-abi
  ;; Match the independently recorded first simulated boot. No repair port,
  ;; metadata handle, additional word or effect belongs in the projection.
  (let [image (boot/build path board)]
    (is (= "7131bc1ba14a02e8700f19b5d36a35122ec43cc3e1dd041ee0674b6341ef0ad0"
           (b/sha256-hex (:silicon image))))
    (is (= '[[pc I64] [octet I64] [ready Bool] [pending Bool]
             [epoch I64] [generation I64] [eventEpoch I64] [eventGeneration I64]]
           (:inputs image)))
    (is (= {:allocation "static" :inputWords 8 :savedWords 2 :bytes 160
            :maxTests 6 :reentrant false :unsafe []}
           (:frame image))))
  (doseq [[k value id] [[:ecc :single "P7-ABI"]
                        [:providers (conj (:providers board) :scrubber) "P7-MMIO"]
                        [:effects (conj (:effects board) :memory/repair) "P7-AUTHORITY"]
                        [:capabilities (conj (:capabilities board) :hardware/ecc) "P7-AUTHORITY"]]]
    (testing (str k)
      (rejected id #(boot/build path (assoc board k value)))))
  (doseq [[before after] [["^Bool ready" "^Bool ready ^Bool corrected"]
                          ["(cpu/retry)" "(gc/repair)"]
                          ["(cpu/halt)" "(if ready (cpu/halt) (gc/read-mask))"]]]
    (testing after
      (is (str/includes? source before))
      (with-file (str/replace source before after)
        (fn [p] (rejected "P7-ABI" #(boot/build p board)))))))

(deftest retirement-does-not-extend-the-kernel-interface
  ;; P7. The existing cpu/retry command remains visible to the guest.
  ;; Internal receipt tokens and acknowledgements stay in the controller.
  (let [image (boot/build path board)
        arms [:yes :no :no]
        emitted (edn/read-string (:silicon image))
        leaf (reduce (fn [expr arm]
                       (when (and (list? expr) (= 'if (first expr)) (= 4 (count expr)))
                         (nth expr ({:yes 2 :no 3} arm))))
                     emitted arms)]
    (is (= ['cpu/retry] (:return (get-in (:mir image) arms))))
    (is (= 256 leaf))
    (is (= (:providers board) (get-in image [:board :providers]))))
  (doseq [[k value id] [[:receipt 0 "P7-ABI"]
                        [:providers (conj (:providers board) :retirement) "P7-MMIO"]
                        [:effects (conj (:effects board) :memory/replay) "P7-AUTHORITY"]
                        [:capabilities (conj (:capabilities board) :hardware/commit) "P7-AUTHORITY"]]]
    (testing (str k)
      (rejected id #(boot/build path (assoc board k value)))))
  (doseq [[before after] [["^I64 epoch" "^I64 epoch ^I64 sequence"]
                          ["(cpu/retry)" "(cpu/retry epoch)"]
                          ["(cpu/retry)" "(gc/replay)"]
                          ["(cpu/halt)" "(if ready (cpu/halt) (gc/ack))"]]]
    (testing after
      (is (str/includes? source before))
      (with-file (str/replace source before after)
        (fn [p] (rejected "P7-ABI" #(boot/build p board)))))))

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

(defn projected-word
  "Exercise the emitted scalar grammar without evaluating arbitrary host code."
  [inputs column]
  (letfn [(operand [x]
            (cond
              (integer? x) x
              (contains? inputs x) (get inputs x)
              :else (throw (ex-info "Unexpected boot operand" {:operand x}))))
          (guard [x]
            (cond
              (#{'ready 'pending} x) (operand x)
              (and (list? x) (= '= (first x)) (= 3 (count x)))
              (= (operand (second x)) (operand (last x)))
              :else (throw (ex-info "Unexpected boot guard" {:guard x}))))]
    (loop [expr column]
      (if (and (list? expr) (= 'if (first expr)) (= 4 (count expr)))
        (recur (nth expr (if (guard (second expr)) 2 3)))
        (operand expr)))))

(deftest uniform-os-fixtures
  (let [p "tests/boot.uform"
        text (b/read-uniform-source-text (str os "/" p))
        parsed (reader/with-stage0-host-numeric-literals
                 #(b/c2-reader-products-clojure-oracle p text b/standard-reader-options))
        rows (:value (first (:form-tree parsed)))
        ;; Pin the original P7 stream independently of the OS fixture.
        expected [85 256 516 257 258 260 260 260 260 259 260]
        image (boot/build path board)
        ports (mapv first (:inputs image))
        program (edn/read-string (:silicon image))]
    (is (= 1 (count (:root-form-ids parsed))))
    (is (vector? rows))
    (is (every? #(and (vector? %) (= 9 (count %))) rows))
    (is (= expected (mapv last rows)))
    (is (= expected
           (mapv #(projected-word (zipmap ports (butlast %)) program) rows)))))

(deftest memory-service-is-private
  ;; A missed grant may delay the controller. It cannot add a P7
  ;; input, a board grant, a capability or a guest instruction.
  (doseq [[k value id] [[:missed-grants 1 "P7-ABI"]
                        [:receipt-ticks 2 "P7-ABI"]
                        [:effects (conj (:effects board) :memory/scrub) "P7-AUTHORITY"]
                        [:capabilities (conj (:capabilities board) :gc/reclaim) "P7-AUTHORITY"]]]
    (testing (str k)
      (rejected id #(boot/build path (assoc board k value)))))
  (doseq [[before after] [["^Bool ready" "^Bool ready ^Bool missed"]
                          ["(cpu/retry)" "(gc/receipt)"]
                          ["(cpu/halt)" "(if ready (cpu/halt) (gc/relocate))"]]]
    (testing after
      (is (str/includes? source before))
      (with-file (str/replace source before after)
        (fn [p] (rejected "P7-ABI" #(boot/build p board)))))))

(let [{:keys [fail error]} (run-tests 'sim-boot-test)]
  (when (pos? (+ fail error)) (System/exit 1)))
