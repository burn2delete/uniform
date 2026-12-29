(ns uniform.self-hosting.sh08-collection-call-inference-kernel-test
  "L5/C7 inference kernels execute current Uniform on normalized DATA."
  (:require [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as support]))

(def ^:private finite-map
  {:kind :uniform.type/map :shape :literal
   :member-types [:uniform.type/keyword :uniform.type/integer]})

(defn- with-later-caller
  ([input caller-first?] (with-later-caller input caller-first? [finite-map]))
  ([input caller-first? argument-types]
  (let [callers (mapv (fn [index]
                        {:core-node-id (support/sha (+ 600 (* 10 index)))
                         :argument-node-ids [(support/sha (+ 601 (* 10 index)))]})
                      (range (count argument-types)))
        caller-edges (mapv #(hash-map :call-core-node-id (:core-node-id %)
                                     :classification :local-function
                                     :callee-function-syntax-id (support/sha 602)) callers)
        parameter (support/sha 603)
        types (into (:types input)
                    (map (fn [call type] [(first (:argument-node-ids call)) type])
                         callers argument-types))
        functions {(support/sha 602)
                   {:function-id (support/sha 602)
                    :parameters [{:binding-id parameter :type :uniform.type/unknown}]}}
        calls (if caller-first? (conj callers (:call input)) (into [(:call input)] callers))
        edges (if caller-first? (conj caller-edges (:edge input)) (into [(:edge input)] caller-edges))
        result (support/invoke-c7
                'sh08-ft-call-constraints-with-context
                [calls edges (:nodes input) types {} functions
                 {:ordering-core (:core input) :ordering-bindings (:bindings input)}])]
    (assoc result :observed-parameter (get (:binding-types result) parameter)))))

(defn- call-constraints [receiver caller-first?]
  (with-later-caller (support/map-keys-input receiver) caller-first?))

(deftest unresolved-map-keys-does-not-starve-later-call-evidence
  (let [before (call-constraints :uniform.type/unknown false)
        after (call-constraints :uniform.type/unknown true)]
    (is (= finite-map (:observed-parameter before) (:observed-parameter after)))
    ;; This is still an unresolved replay, never an accepted keys application.
    (is (= [:map-keys-finite-keyword-map-type-required]
           (mapv :reason (:diagnostics before))
           (mapv :reason (:diagnostics after))))
    (is (= ["C7-ANNOTATION"] (mapv :rule (:diagnostics before))))
    (is (= 1 (count (:constraints before)) (count (:constraints after))))))

(deftest known-invalid-map-keys-preserves-first-rejection
  (doseq [[receiver reason]
          [[:uniform.type/string :map-keys-finite-keyword-map-type-required]
           [:uniform.type/map :private-map-keys-source-mismatch]
           [(assoc finite-map :member-types
                   [:uniform.type/string :uniform.type/integer])
            :map-keys-finite-keyword-map-type-required]]]
    (let [result (call-constraints receiver false)]
      (is (nil? (:observed-parameter result)))
      (is (empty? (:constraints result)))
      (is (= [reason]
             (mapv :reason (:diagnostics result)))))))

(deftest map-keys-diagnostics-distinguish-operand-errors-from-evidence-errors
  ;; L5/C7/C15: classify the diagnosed failure without changing check order.
  (let [derive (fn [{:keys [core node call edge nodes bindings types forms]}]
                 (support/invoke-c7 'sh08-mkeys-derive
                                   [core node call edge nodes bindings types forms]))
        render (fn [input diagnostic]
                 (first (support/invoke-c7 'sh08-ft-render-inference-diagnostics
                                          [[diagnostic] (:nodes input) (:module input)])))
        base (support/map-keys-input finite-map)
        derived (derive base)
        valid (update base :types assoc :operator (:descriptor derived) :call (:type derived))]
    (is (= :accepted (:status derived)))
    (is (empty? (:diagnostics (with-later-caller valid false []))))
    (doseq [receiver [:uniform.type/string :uniform.type/integer
                      (assoc finite-map :member-types
                             [:uniform.type/string :uniform.type/integer])]]
      (let [input (support/map-keys-input receiver)
            result (with-later-caller input false)
            diagnostic (first (:diagnostics result))]
        (is (= "C7-TYPE-MISMATCH" (:rule diagnostic)))
        (is (= :map-keys-finite-keyword-map-type-required (:reason diagnostic)))
        (is (= :validated-complete-finite-keyword-key-map (:expected diagnostic)))
        (is (= receiver (:actual diagnostic)))
        (is (= (select-keys diagnostic [:rule :reason :expected :actual])
               (select-keys (derive input) [:rule :reason :expected :actual])))
        (is (let [remediation (:remediation (render input diagnostic))]
              (and (string? remediation) (seq remediation))))
        (is (nil? (:observed-parameter result)))
        (is (empty? (:constraints result)))))
    (doseq [receiver [nil :uniform.type/unknown]]
      (let [input (support/map-keys-input receiver)
            result (with-later-caller input false [])
            diagnostic (first (:diagnostics result))]
        (is (= "C7-ANNOTATION" (:rule diagnostic)))
        (is (= :map-keys-finite-keyword-map-type-required (:reason diagnostic)))
        (is (= :validated-complete-finite-keyword-key-map (:expected diagnostic)))
        (is (= receiver (:actual diagnostic)))
        (is (= (select-keys diagnostic [:rule :reason :expected :actual])
               (select-keys (derive input) [:rule :reason :expected :actual])))
        (is (let [remediation (:remediation (render input diagnostic))]
              (and (string? remediation) (seq remediation))))
        (is (nil? (:observed-parameter result)))
        (is (empty? (:constraints result)))))
    (doseq [input [(assoc-in (support/map-keys-input :uniform.type/unknown)
                            [:bindings :ordering-binding :namespace] 'other.core)
                   (assoc-in valid [:nodes :call :source :form-id] nil)
                   (assoc-in valid [:edge :classification] :local-function)
                   (support/map-keys-input
                    (assoc finite-map :member-types [:uniform.type/keyword]))
                   (support/map-keys-input
                    (assoc finite-map :member-types
                           [:uniform.type/keyword :uniform.type/unknown]))]]
      (let [result (with-later-caller input false)
            diagnostic (first (:diagnostics result))]
        (is (= "C7-VERIFY" (:rule diagnostic)))
        (is (= :fresh-map-keys-application (:expected diagnostic)))
        (is (= :mismatched-application (:actual diagnostic)))
        (is (nil? (:observed-parameter result)))
        (is (empty? (:constraints result)))))
    ;; The owner diagnoses missing/wrong operand types before complete edge
    ;; reconstruction. Mixed-invalid inputs still reject; once the operand is
    ;; established, the same corrupt edge must fail the source check.
    (doseq [receiver [:uniform.type/unknown :uniform.type/string]]
      (let [input (assoc-in (support/map-keys-input receiver)
                            [:edge :classification] :local-function)
            result (with-later-caller input false [])
            grounded (assoc-in input [:types :arg0] finite-map)]
        (is (seq (:diagnostics result)))
        (is (= :rejected (:status (derive input))))
        (is (= "C7-VERIFY" (:rule (derive grounded))))
        (is (= ["C7-VERIFY"]
               (mapv :rule (:diagnostics (with-later-caller grounded false [])))))))))

(deftest later-call-evidence-retains-conflicts-and-requires-a-witness
  (let [input (support/map-keys-input :uniform.type/unknown)
        incompatible (assoc finite-map :member-types
                            [:uniform.type/keyword :uniform.type/string])
        conflict (with-later-caller input false [finite-map incompatible])
        missing (with-later-caller input false [])]
    (is (= finite-map (:observed-parameter conflict)))
    (is (= [:map-keys-finite-keyword-map-type-required :call-argument-type-mismatch]
           (mapv :reason (:diagnostics conflict))))
    (is (= incompatible (:actual (last (:diagnostics conflict)))))
    (is (nil? (:observed-parameter missing)))
    (is (empty? (:constraints missing)))
    (is (= [:map-keys-finite-keyword-map-type-required]
           (mapv :reason (:diagnostics missing))))))

(deftest unresolved-core-set-does-not-starve-later-call-evidence
  (let [input (support/list-set-input :uniform.type/unknown)
        before (with-later-caller input false)
        after (with-later-caller input true)]
    (is (= finite-map (:observed-parameter before) (:observed-parameter after)))
    ;; The existing Set constructor owner handles its operand diagnostics.
    (is (= []
           (mapv :reason (:diagnostics before))
           (mapv :reason (:diagnostics after))))
    (is (= 1 (count (:constraints before)) (count (:constraints after))))))

(deftest unresolved-unary-helper-distinguishes-missing-and-transferring-types
  (let [invoke #(support/invoke-c7 'sh08-ft-unresolved-unary-argument? [%1 %2])
        call {:argument-node-ids [:argument]}]
    (doseq [types [{} {:argument nil} {:argument :uniform.type/unknown}]]
      (is (true? (invoke call types))))
    (doseq [type [:uniform.type/never :uniform.type/string :uniform.type/map finite-map
                  (assoc finite-map :member-types
                         [:uniform.type/keyword :uniform.type/unknown])]]
      (is (false? (invoke call {:argument type}))))
    (doseq [[bad-call bad-types] [[nil {}] [[] {}] [call []] [call nil]
                                 [{:argument-node-ids []} {}]
                                 [{:argument-node-ids [:argument :other]} {}]
                                 [{:argument-node-ids '(:argument)} {}]
                                 [{:argument-node-ids [99]} {}]
                                 [{:argument-node-ids [nil]} {}]]]
      (is (false? (invoke bad-call bad-types))))
    (let [callbacks (atom 0)
          opaque (proxy [Object] []
                   (hashCode [] (swap! callbacks inc) (throw (AssertionError. "unexpected hash")))
                   (equals [_] (swap! callbacks inc) (throw (AssertionError. "unexpected equality")))
                   (toString [] (swap! callbacks inc) (throw (AssertionError. "unexpected formatting"))))]
      (doseq [[bad-call bad-types] [[opaque {}] [call opaque]
                                   [call {:argument opaque}]
                                   [{:argument-node-ids [opaque]} {}]
                                   [{:argument-node-ids
                                     (lazy-seq (swap! callbacks inc)
                                               (throw (AssertionError. "unexpected seq")))} {}]]]
        (is (false? (invoke bad-call bad-types))))
      (is (zero? @callbacks)))))

(deftest malformed-or-spoofed-calls-do-not-defer-validation
  (doseq [base [(support/map-keys-input :uniform.type/unknown)]
          change [#(assoc-in % [:bindings :ordering-binding :binding-class] :namespace)
                  #(assoc-in % [:bindings :ordering-binding :namespace] 'other.core)
                  #(assoc-in % [:call :argument-node-ids] [])
                  #(assoc-in % [:call :argument-node-ids] [:arg0 :other])
                  #(assoc-in % [:call :argument-node-ids] [99])
                  #(assoc-in % [:types :arg0] :uniform.type/integer)
                  #(assoc-in % [:types :arg0] :uniform.type/never)]]
    (let [result (with-later-caller (change base) false)]
      (is (nil? (:observed-parameter result)))
      (is (empty? (:constraints result)))
      (is (seq (:diagnostics result))))))

(defn- fixture [family basename extension]
  (support/path (str "bootstrap/clojure/fixtures/self-hosting/sh-08/"
                     family "/" basename extension)))

(deftest collection-caller-source-extension-parity
  (doseq [[family basename] [["accepted" "collection-caller-inference"]
                             ["rejected" "collection-caller-string-key"]]
          :let [path (fixture family basename ".uform")
                text (bootstrap/read-uniform-source-text path)]]
    (is (= (slurp path :encoding "UTF-8") text))
    (is (= (symbol (str "self-hosting.sh08." basename))
           (second (first (bootstrap/read-forms path text)))))
    (doseq [extension [".txt" ".UFORM" ".uform.bak"]]
      (is (false? (bootstrap/uniform-source? (fixture family basename extension)))))))
