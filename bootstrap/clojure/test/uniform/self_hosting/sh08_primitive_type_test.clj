(ns uniform.self-hosting.sh08-primitive-type-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.types :as types]))

(defn- repository-root
  []
  (let [resource
        (io/resource
         "uniform/self_hosting/sh08_primitive_type_test.clj")]
    (when-not resource
      (throw
       (ex-info "SH-08 test source is not on the classpath"
                {:id "SH08-TEST-SOURCE"})))
    (loop [candidate (.getParent (.toPath (io/file (.toURI resource))))]
      (cond
        (nil? candidate)
        (throw
         (ex-info "Repository root could not be located"
                  {:id "SH08-REPOSITORY-ROOT"}))

        (.isFile (.toFile (.resolve candidate "deps.edn")))
        candidate

        :else
        (recur (.getParent candidate))))))

(def ^:private root (delay (repository-root)))

(defn- path
  [relative]
  (str (.resolve @root relative)))

(def ^:private c7-source-relative-path
  "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")

(def ^:private fixture-root
  "bootstrap/clojure/fixtures/self-hosting/sh-08")

(defn- fixture-path
  [family basename extension]
  (path (str fixture-root "/" family "/" basename extension)))

(defn- compile-plan
  []
  (let [source-path (path c7-source-relative-path)
        source-text (slurp source-path)
        emitter
        (:emitter
         (bootstrap/c-backend-stage2-plan-emitter-source-rule!
          source-path :jvm))]
    (bootstrap/p15-s23-stage2-compiler-artifact-plan
     emitter source-path source-text)))

(def ^:private c7-plan (delay (compile-plan)))

(defn- invoke-c7
  [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh08-primitive-type-leaf
    :compiler-artifact-plan? true}
   @c7-plan function arguments))

(defn- sh07-artifact
  [family basename extension]
  (bootstrap/sh07-core-file-artifact
   (fixture-path family basename extension)))

(defn- canonical-core
  [artifact]
  (get-in artifact
          [:uniform-core-boundary :canonical-core-artifact]))

(def ^:private accepted-uniform
  (delay (sh07-artifact
          "accepted" "primitive-if-join" ".uform")))

(def ^:private accepted-qst
  (delay (sh07-artifact
          "accepted" "primitive-if-join" ".qst")))

(def ^:private rejected-uniform
  (delay (sh07-artifact
          "rejected" "if-branch-type-mismatch" ".uform")))

(def ^:private rejected-qst
  (delay (sh07-artifact
          "rejected" "if-branch-type-mismatch" ".qst")))

(defn- type-result
  [artifact]
  (invoke-c7 'sh08-type-core-artifact
             [(canonical-core artifact)]))

(defn- fact-by-node-id
  [result]
  (into {} (map (juxt :core-node-id identity)) (:type-facts result)))

(defn- alternate-sha
  [digit]
  (str "sha256:" (apply str (repeat 64 digit))))

(def ^:private expected-literal-types
  {:nil :uniform.type/nil
   :boolean :uniform.type/bool
   :integer :uniform.type/integer
   :decimal :uniform.type/decimal
   :ratio :uniform.type/ratio
   :character :uniform.type/character
   :string :uniform.type/string
   :keyword :uniform.type/keyword})

(defn- current-source-core-data [family basename extension]
  (let [source (fixture-path family basename extension)
        reader (path bootstrap/sh03-reader-source-relative-path)
        syntax (path bootstrap/sh04-syntax-source-relative-path)
        invocation {:reader-source-path bootstrap/sh03-reader-source-relative-path
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                              :source-path syntax}
                    :macro-source-mode :development-current}
        inputs {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
        parent (bootstrap/compiler-c5-resolution-source-artifact
                source (slurp source :encoding "UTF-8") inputs reader invocation)
        request (bootstrap/sh07-core-authenticated-request parent :uniform.bootstrap/legacy invocation)
        binding (bootstrap/sh07-core-current-binding!)
        run (with-bindings {(ns-resolve 'uniform.bootstrap '*sh07-core-execution-binding*) binding}
              (bootstrap/sh07-core-run-request-for-test parent request invocation))]
    {:parent parent :request request :run run :binding binding}))

(deftest current-uniform-primitives-use-the-types-stage-without-admission
  ;; This explicit current-source development route does not enter the pinned
  ;; file-artifact helper used by the historical owner tests below.
  (let [source (path c7-source-relative-path)
        text (slurp source :encoding "UTF-8")
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source :jvm))
        operations {:compile-plan #'bootstrap/p15-s23-stage2-compiler-artifact-plan
                    :execute-function #'bootstrap/p15-s23-stage2-runtime-execute-function}
        runner {:engine :uniform-types-current-primitive-data}
        plan (types/compile-plan emitter source text operations)
        original (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source text)]
    (is (= original plan))
    (is (= (str "sha256:" (bootstrap/sha256-hex text)) (get-in plan [:source :sha256])))
    (doseq [extension [".uform"]
            [family basename expected-status]
            [["accepted" "primitive-if-join" :accepted]
             ["rejected" "if-branch-type-mismatch" :rejected]]]
      (let [{:keys [parent request run binding]} (current-source-core-data family basename extension)
            core (:canonical-core-artifact run)
            typed (types/check-primitives runner plan core operations)
            expected (bootstrap/p15-s23-stage2-runtime-execute-function
                      runner plan 'sh08-type-core-artifact [core])
            verified (types/verify-primitives runner plan core typed operations)
            tampered (assoc typed :type-table {})
            rejected (types/verify-primitives runner plan core tampered operations)]
        (is (= :development-unadmitted (:revision-status binding)))
        (is (= :passed (get-in run [:template-verification :status])
                       (get-in run [:resolved-verification :status])))
        (is (= (:artifact-id parent) (get-in request [:lineage :authenticated-sh06-artifact-id])
                   (get-in core [:lineage :authenticated-sh06-artifact-id])))
        (is (= expected typed))
        (is (= expected-status (:status typed)))
        (is (= :coordinator-adapter-required (:authentication-status typed)))
        (is (= :passed (:status verified)))
        (is (= :rejected (:status rejected)))
        (is (= typed (:expected rejected)))
        (is (= tampered (:candidate rejected)))
        (if (= :accepted expected-status)
          (do
            (is (= (count (:nodes core)) (count (:type-facts typed)) (count (:type-table typed))))
            (is (= :coordinator-digest-required (:identity-resolution typed)))
            (is (= (:artifact-id core) (:sh07-shaped-artifact-id typed)
                       (get-in typed [:typed-core :core-input])))
            (is (= (:identity-input typed) (:artifact-id-request typed)))
            (doseq [node (:nodes core)
                    :let [fact (first (filter #(= (:node-id node) (:core-node-id %)) (:type-facts typed)))]]
              (is (= (get-in node [:source :syntax-id]) (:syntax-id fact)))
              (is (= (get-in node [:source :semantic-span]) (:source-span fact)))
              (is (= (get-in node [:source :origin-chain]) (:origin-chain fact)))
              (is (= (get-in node [:source :generated-origin]) (:generated-origin fact)))
              (is (= (get-in node [:preserved-declarations :effects]) (:effects fact)))
              (is (= (get-in node [:preserved-declarations :capabilities]) (:capabilities fact)))))
          (is (= ["C7-TYPE-MISMATCH"] (mapv :rule (:diagnostics typed)))))))))

(deftest types-stage-preserves-production-replay-before-source-intake
  ;; These are deliberately mocked orchestration records, with no authority.
  ;; The independently executed primitive test above owns semantic evidence.
  (doseq [status [:passed :rejected]]
    (let [events (atom []) report {:status status :checks [:explicit-test-data]}
          reader {:source-unit-record {:path "retained.uform"}}
          request (assoc-in {} [:b47-context :authenticated-wrapper :sh06-resolution-artifact
                               :sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact
                               :c2-reader-artifact] reader)
          typed-input {:request request :typed {:status :accepted}}
          observations (atom []) original-compile types/compile-plan original-verify types/verify-function-result
          seed #(ns-resolve 'uniform.bootstrap %)]
      (with-redefs-fn
        {(seed 'p15-s23-stage2-compiler-artifact-source-path) (constantly "/explicit/uniform/p15_s23/emitter.uform")
         (seed 'read-uniform-source-text) (fn [source] (swap! events conj :read-compiler) source)
         (seed 'p15-s23-stage2-compiler-artifact-plan)
         (fn [_ source _] (swap! events conj :compile) {:source {:path source} :plan-id source})
         #'types/compile-plan (fn [& args] (swap! events conj :type-plan) (apply original-compile args))
         #'types/verify-function-result (fn [& args] (swap! events conj :type-replay) (apply original-verify args))
         (seed 'c2-reader-artifact-source-text)
         (fn [source actual-reader]
           (is (= ["retained.uform" reader] [source actual-reader]))
           (swap! events conj :retained-source) "retained text")
         (seed 'p15-s23-stage2-runtime-execute-function)
         (fn [_ _ function arguments]
           (case function
             sh08-verify-function-type-result
             (do (is (= [request (:typed typed-input)] arguments))
                 (swap! events conj :c7-replay) report)
             p15-s23-typed-compile-function
             (do (swap! events conj :lowering)
                 (swap! observations conj (last arguments))
                 {:status :complete :value :lowered})))}
        #(is (= :lowered ((seed 'p15-s23-stage2-typed-lowering-operation)
                           :function :emitter {:source-path "module.uform"} :definition typed-input))))
      (is (= (vec (concat [:read-compiler :read-compiler :type-plan :compile :compile :type-replay :c7-replay]
                          (when (= :passed status) [:retained-source]) [:lowering])) @events))
      (is (= report (:verification (first @observations))))
      (is (= (when (= :passed status) "retained text") (get-in (first @observations) [:source :text]))))))

(deftest sh08-fixtures-are-paired-and-c7-source-is-executable
  (is (= (slurp (fixture-path
                 "accepted" "primitive-if-join" ".uform"))
         (slurp (fixture-path
                 "accepted" "primitive-if-join" ".qst"))))
  (is (= (slurp (fixture-path
                 "rejected" "if-branch-type-mismatch" ".uform"))
         (slurp (fixture-path
                 "rejected" "if-branch-type-mismatch" ".qst"))))
  (is (= :uniform/stage2-compiler-artifact-plan (:kind @c7-plan)))
  (is (= :meta (get-in @c7-plan [:module :profile])))
  (is (= :jvm (get-in @c7-plan [:module :target])))
  (doseq [function
          '[sh08-primitive-type-from-literal-kind
            sh08-primitive-type-from-collection-kind
            sh08-type-core-artifact
            sh08-verify-type-result]]
    (is (map? (get-in @c7-plan [:functions function])) function))
  (is (= :uniform.type/integer
         (invoke-c7
          'sh08-primitive-type-from-literal-kind [:integer])))
  (is (= {:kind :uniform.type/vector
          :element :uniform.type/unknown
          :shape :literal}
         (invoke-c7
          'sh08-primitive-type-from-collection-kind [:vector]))))

(deftest structurally-validated-sh07-shaped-core-receives-primitive-type-facts
  (let [uniform-artifact @accepted-uniform
        qst-artifact @accepted-qst
        uniform-core (canonical-core uniform-artifact)
        qst-core (canonical-core qst-artifact)
        uniform (type-result uniform-artifact)
        qst (type-result qst-artifact)
        facts (fact-by-node-id uniform)
        nodes (:nodes uniform-core)
        type-table (:type-table uniform)]
    (is (= :complete
           (get-in uniform-artifact
                   [:capability-based-proof :status])))
    (is (= :complete
           (get-in qst-artifact
                   [:capability-based-proof :status])))
    (is (= :uniform/sh07-canonical-core-artifact
           (:artifact uniform-core)
           (:artifact qst-core)))
    (is (= :accepted (:status uniform)))
    (is (= :accepted (:status qst)))
    (is (= :uniform/sh08-primitive-typed-core-template
           (:artifact uniform)))
    (is (= 2 (:schema-version uniform)))
    (is (= :coordinator-adapter-required
           (:authentication-status uniform)))
    (is (= :coordinator-digest-required
           (:identity-resolution uniform)))
    (is (= (:identity-input uniform)
           (:artifact-id-request uniform)))
    (is (= :uniform/typed-core
           (get-in uniform [:typed-core :artifact])))
    (is (= (count nodes) (count type-table) (count facts)))
    (is (= (set (map :node-id nodes))
           (set (keys type-table))
           (set (keys facts))))
    (doseq [node nodes]
      (let [node-id (:node-id node)
            fact (get facts node-id)]
        (is (= node-id (:core-node-id fact)))
        (is (= (get-in node [:source :syntax-id]) (:syntax-id fact)))
        (is (= (get-in node [:source :semantic-span])
               (:source-span fact)))
        (is (= (get-in node [:source :origin-chain])
               (:origin-chain fact)))
        (is (= (get-in node [:source :generated-origin])
               (:generated-origin fact)))
        (is (= :meta (:profile fact)))
        (is (= :jvm (:target fact)))
        (is (= (get-in node [:preserved-declarations :effects])
               (:effects fact)
               (:effects (:module uniform))))
        (is (= (get-in node
                       [:preserved-declarations :capabilities])
               (:capabilities fact)
               (:capabilities (:module uniform))))
        (is (= :uniform/sh08-primitive-type-fact-v1
               (get-in fact [:fact-id-request :domain])))
        (is (= :pending-sh10 (:ownership fact)))
        (is (= :inferred (:status fact)))
        (is (= (:type fact) (get type-table node-id)))))
    (doseq [node (filter #(= :literal (:core-form %)) nodes)]
      (is (= (get expected-literal-types
                  (get-in node [:attributes :literal-kind]))
             (get type-table (:node-id node)))
          node))
    (doseq [node (filter #(= :collection-literal
                             (:core-form %))
                         nodes)]
      (let [kind (get-in node [:attributes :literal-kind])
            descriptor (get type-table (:node-id node))]
        (is (= ({:vector :uniform.type/vector
                 :map :uniform.type/map
                 :set :uniform.type/set}
                kind)
               (:kind descriptor)))
        (is (= (count (:children node))
               (count (:member-types descriptor))))
        (is (= (mapv type-table (:children node))
               (:member-types descriptor)))))
    (doseq [node (filter #(= :if (:core-form %)) nodes)]
      (let [[_ then-id else-id] (:children node)]
        (is (= (get type-table then-id)
               (get type-table else-id)
               (get type-table (:node-id node))))))
    (doseq [node (filter #(= :def (:core-form %)) nodes)]
      (is (= (get type-table (first (:children node)))
             (get type-table (:node-id node)))))
    (is (= (:identity-input uniform) (:identity-input qst)))
    (is (= uniform qst))
    (is (= :passed
           (:status
            (invoke-c7
             'sh08-verify-type-result
             [uniform-core uniform]))))
    (is (= (:artifact-id uniform-core)
           (:sh07-shaped-artifact-id uniform)
           (get-in uniform [:typed-core :core-input])))
    (is (= :primitive-literals-vector-map-set-definitions-equal-if-joins
           (:scope uniform)))
    (is (some #{:authenticated-coordinator-adapter}
              (:pending uniform)))
    (is (some #{:resolved-typed-artifact-digest}
              (:pending uniform)))
    (is (some #{:functions} (:pending uniform)))
    (is (some #{:calls} (:pending uniform)))))

(deftest structurally-validated-core-rejects-mismatched-if-branches
  (doseq [artifact [@rejected-uniform @rejected-qst]]
    (let [core (canonical-core artifact)
          result (type-result artifact)
          diagnostic (first (:diagnostics result))
          if-node
          (first (filter #(= :if (:core-form %)) (:nodes core)))]
      (is (= :complete
             (get-in artifact [:capability-based-proof :status])))
      (is (= :rejected (:status result)))
      (is (= 1 (count (:diagnostics result))))
      (is (= "C7-TYPE-MISMATCH" (:rule diagnostic)))
      (is (= :type-checking (:stage diagnostic)))
      (is (= (:node-id if-node) (:core-node-id diagnostic)))
      (is (= (get-in if-node [:source :syntax-id])
             (:syntax-id diagnostic)))
      (is (= (get-in if-node [:source :semantic-span])
             (:source-span diagnostic)))
      (is (= :uniform.type/integer (:expected-type diagnostic)))
      (is (= :uniform.type/keyword (:actual-type diagnostic)))
      (is (= :conditional-branch-type-mismatch
             (:reason diagnostic)))
      (is (= :meta (:profile diagnostic)))
      (is (= :jvm (:target diagnostic)))))
  (is (= (type-result @rejected-uniform)
         (type-result @rejected-qst))))

(deftest sh08-slice-fails-closed-on-malformed-local-carriers
  (let [core (canonical-core @accepted-uniform)
        nodes (:nodes core)
        first-node (first nodes)
        last-node (last nodes)
        wrong-kind
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc core :artifact :uniform/not-sh07-core)])
        reversed
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc core :nodes (vec (reverse (:nodes core))))])
        unknown-literal-index
        (first
         (keep-indexed
          #(when (= :literal (:core-form %2)) %1)
          (:nodes core)))
        unknown-literal-core
        (update-in
         core
         [:nodes unknown-literal-index :attributes :literal-kind]
         (constantly :future-literal))
        unknown-literal
        (invoke-c7
         'sh08-type-core-artifact [unknown-literal-core])
        duplicate-id
        (invoke-c7
         'sh08-type-core-artifact
         [(update core :nodes
                  #(assoc % (dec (count %))
                          (assoc last-node
                                 :node-id (:node-id first-node))))])
        missing-id
        (invoke-c7
         'sh08-type-core-artifact
         [(update-in core [:nodes 0] dissoc :node-id)])
        extra-node-field
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc-in core [:nodes 0 :unexpected] true)])
        def-index
        (first
         (keep-indexed
          #(when (= :def (:core-form %2)) %1)
          nodes))
        dangling-child
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc-in core [:nodes def-index :children 0]
                    (alternate-sha "f"))])
        child-bound
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc-in core [:nodes def-index :children]
                    (vec (repeat 1025 (:node-id first-node))))])
        orphan
        (invoke-c7
         'sh08-type-core-artifact
         [(update core :root-core-node-ids
                  #(vec (rest %)))])
        missing-root
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc core :root-core-node-ids
                 [(alternate-sha "e")])])
        malformed-module
        (invoke-c7
         'sh08-type-core-artifact
         [(assoc-in core [:module :effects] #{:not-a-vector})])
        forged-empty
        (invoke-c7
         'sh08-type-core-artifact
         [{:artifact :uniform/sh07-canonical-core-artifact
           :artifact-id (alternate-sha "d")
           :module (:module core)
           :nodes []
           :root-core-node-ids []}])]
    (is (= :rejected (:status wrong-kind)))
    (is (= "C7-VERIFY"
           (get-in wrong-kind [:diagnostics 0 :rule])))
    (is (= :sh07-shaped-core-artifact-required
           (get-in wrong-kind [:diagnostics 0 :reason])))
    (is (= :rejected (:status reversed)))
    (is (= "C7-VERIFY"
           (get-in reversed [:diagnostics 0 :rule])))
    (is (= :child-id-missing-or-not-before-parent
           (get-in reversed [:diagnostics 0 :reason])))
    (is (= :rejected (:status unknown-literal)))
    (is (= "C7-ANNOTATION"
           (get-in unknown-literal [:diagnostics 0 :rule])))
    (is (= :unsupported-literal-kind
           (get-in unknown-literal [:diagnostics 0 :reason])))
    (doseq [[label result reason]
            [["duplicate" duplicate-id :duplicate-core-node-id]
             ["missing id" missing-id :malformed-core-node]
             ["extra node field" extra-node-field :malformed-core-node]
             ["dangling child" dangling-child
              :child-id-missing-or-not-before-parent]
             ["child bound" child-bound :malformed-core-node]
             ["orphan" orphan :orphan-core-node]
             ["missing root" missing-root
              :malformed-or-unresolved-roots]
             ["module" malformed-module :malformed-core-module]
             ["empty forged carrier" forged-empty
              :empty-core-node-vector]]]
      (is (= :rejected (:status result)) label)
      (is (= "C7-VERIFY"
             (get-in result [:diagnostics 0 :rule]))
          label)
      (is (= reason
             (get-in result [:diagnostics 0 :reason]))
          label)
      (is (= :uniform/sh08-primitive-type-diagnostic-v2
             (get-in result
                     [:diagnostics 0
                      :diagnostic-id-request :domain]))
          label))
    (is (= :rejected
           (:status
            (invoke-c7
             'sh08-verify-type-result
             [core (assoc (type-result @accepted-uniform)
                          :status :substituted)]))))))

(deftest sh08-local-identity-does-not-claim-upstream-authentication
  (let [core (canonical-core @accepted-uniform)
        original (type-result @accepted-uniform)
        substituted-core
        (assoc core :artifact-id (alternate-sha "c"))
        substituted
        (invoke-c7
         'sh08-type-core-artifact [substituted-core])]
    (is (= :accepted (:status original)))
    (is (= :accepted (:status substituted)))
    (is (not= (:artifact-id-request original)
              (:artifact-id-request substituted)))
    (is (= :passed
           (:status
            (invoke-c7
             'sh08-verify-type-result
             [substituted-core substituted]))))
    (is (= :rejected
           (:status
            (invoke-c7
             'sh08-verify-type-result
             [core substituted]))))
    (is (= :coordinator-adapter-required
           (:authentication-status substituted)))
    (is (some #{:authenticated-coordinator-adapter}
              (:pending substituted)))))
