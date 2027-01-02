(ns uniform.formal.replay-test
  "Exercise the real Stage2 kernel, the caller/proof boundary and the source CLI."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.c10-safety-analysis :as c10]
            [uniform.cli.dispatch :as dispatch]
            [uniform.formal.cli :as cli]
            [uniform.formal.module :as module]))

(def ^:private formal "bootstrap/clojure/fixtures/formal/")
(def ^:private logic "language/stdlib/src/uniform/formal/logic.uform")
(def ^:private plan (delay (#'cli/compiler!)))

(defn- paths [id]
  [(str formal id ".uform") "--request" (str formal id ".request.uform") "--library" logic])

(defn- fixture [id]
  (let [[proof _ request] (paths id)]
    [(module/read-text! request) (module/read-text! proof) (module/read-text! logic)]))

(defn- prepare [[request proof library]]
  (module/prepare! (module/read-source! :request "request.uform" request)
                   (module/read-source! :proof "proof.uform" proof)
                   [(module/read-source! :library "logic.uform" library)]))

(defn- replay [{:keys [request evidence]}]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-formal-kernel :compiler-artifact-plan? true}
   @plan 'replay [request evidence]))

(defn- problem [f]
  (try (:diagnostic (f))
       (catch clojure.lang.ExceptionInfo e (:id (ex-data e)))))

(defn- replace! [s from to]
  (let [out (str/replace s from to)]
    (is (not= s out) (str "No occurrence of " from))
    out))

(deftest closed-replay
  (is (= :clojure-stage0-seed (get-in @plan [:compiler :compiled-by])))
  (is (= :uniform-source (get-in @plan [:compiler :owner])))
  (is (pos? (get-in @plan [:instruction-summary :function-call])))
  (doseq [[id expected] [["result-unique" '[result-unique]]
                         ["nat-equality" '[add-zero-left add-zero-right]]]]
    (let [input (prepare (fixture id))
          out (replay input)]
      (is (= :checked (:status out)))
      (is (= module/kernel-id (:kernel out)))
      (is (= expected (mapv :name (:claims out))))
      (is (= (get-in input [:request :claims])
             (mapv #(select-keys % [:name :type]) (:claims out))))
      (is (= (mapv module/proof-object (get-in input [:evidence :proofs])) (:claims out)))
      (is (false? (:check-elision-eligible? out)))
      (is (= [] (:assumptions out)))
      (is (every? #(= [] (:axioms %)) (:claims out)))
      (when (= "nat-equality" id)
        (is (= [nil 0] (mapv :decreasing-index (:claims out)))))))
  (testing "a different derivation of precisely the same statement"
    (let [base (fixture "nat-equality")
          alternative (update base 1 replace! "(refl Nat n)" "(refl Nat (add (zero) n))")
          out (replay (prepare alternative))]
      (is (= :checked (:status out)))
      (is (not= (:claims out) (:claims (replay (prepare base))))))))

(deftest judgment-and-term-controls
  (let [input (prepare (fixture "result-unique"))
        other (prepare (fixture "nat-equality"))
        proof (get-in input [:evidence :proofs 0])
        changed (fn [suffix value] (assoc-in input (into [:evidence :proofs 0] suffix) value))]
    (doseq [[label trial diagnostic]
            [[:crossed (assoc input :evidence (:evidence other)) "DOM19-STALE"]
             [:policy (assoc-in input [:evidence :binding :profile] :hosted) "DOM19-STALE"]
             [:both (-> input (assoc-in [:evidence :binding :target] :js)
                        (assoc-in [:request :binding :target] :js)) "DOM19-STALE"]
             [:assumption (assoc-in input [:request :assumptions] ['ax]) "P12-ASSUMPTION"]
             [:supplied (assoc-in input [:evidence :proof-certificates] [proof]) "P12-PROOF"]
             [:extra (update-in input [:evidence :proofs] conj proof) "P12-PROOF"]
             [:missing (assoc-in input [:evidence :proofs] []) "P12-PROOF"]
             [:identity (changed [:name] 'unrelated) "P12-PROOF"]
             [:oracle (changed [:value] {:op :solver :status :unsat}) "P12-PROOF"]
             [:flag (changed [:value] true) "P12-PROOF"]
             [:empty (changed [:value] nil) "P12-PROOF"]
             [:hole (changed [:value] {:op :var :name '_}) "P12-PROOF"]
             [:hidden-hole (changed [:value] {:op :const :name '_}) "P12-PROOF"]
             [:non-vector (assoc-in input [:evidence :proofs] (list proof)) "P12-PROOF"]
             [:bad-binding (assoc-in input [:evidence :binding :request-sha256] "sha256:fake") "DOM19-STALE"]
             [:unchecked-induction (changed [:kind] :induction) "P12-PROOF"]
             [:erased (changed [:value] {:op :erased}) "P12-PROOF"]
             [:extra-fields (changed [:value :success] true) "P12-PROOF"]
             [:unbound (changed [:value] {:op :var :name 'q}) "L5-TYPE-MISMATCH"]
             [:closed (changed [:value] {:op :const :name 'result-unique}) "L5-TYPE-MISMATCH"]
             [:swapped (changed [:value] (get-in other [:evidence :proofs 0 :value])) "L5-TYPE-MISMATCH"]
             [:wrong-claim (assoc-in input [:request :claims 0 :type] {:op :const :name 'True})
              "L5-TYPE-MISMATCH"]
             [:not-prop (assoc-in input [:request :claims 0 :type] {:op :sort :level 0})
              "L5-TYPE-MISMATCH"]
             [:axiom (update-in input [:request :definitions] conj {:kind :axiom :name 'answer})
              "P12-ASSUMPTION"]]]
      (let [result (replay trial)]
        (is (= diagnostic (:diagnostic result)) label)
        (is (not (contains? result :claims)) label)))
    (testing "the library itself must replay even for a fresh copy of a good proof"
      (let [broken (update-in input [:request :definitions]
                              #(mapv (fn [d] (if (= 'eq-sym (:name d))
                                               (assoc d :value {:op :const :name 'tt}) d)) %))]
        (is (= "L5-TYPE-MISMATCH" (:diagnostic (replay broken))))))))

(deftest source-identity-and-grammar
  (let [[request proof library :as original] (fixture "result-unique")]
    (doseq [[i from to expected]
            [[0 "fallback A" "fallback B" "C5-UNRESOLVED"]
             [0 "[(success v) v]" "[(success v) fallback]" "DOM19-STALE"]
             [0 ":assumptions []" ":assumptions [ax]" "P12-ASSUMPTION"]
             [0 ":assumptions []" ":assumptions [ax] :assumptions []" "P12-PROOF"]
             [0 ":effects #{}" ":effects #{:io/write}" "P12-EFFECT"]
             [0 ":capabilities #{}" ":capabilities #{:fs/read}" "L14-PROFILE"]
             [0 ":safety :safe" ":safety :unsafe" "P12-UNSAFE"]
             [0 ":target :proof-kernel" ":target :js" "L14-PROFILE"]
             [0 ":profile :formal" ":profile :hosted" "L14-PROFILE"]
             [0 ":profile :formal" ":profile :formal) (:profile :formal" "P12-PROOF"]
             [1 "formal.examples.result-unique" "formal.other" "DOM19-STALE"]
             [1 "defthm" "defaxiom" "P12-ASSUMPTION"]
             [1 "defthm" "def" "P12-ASSUMPTION"]
             [1 "eq-sym" "sorry" "P12-ASSUMPTION"]
             [1 "eq-sym" "admit" "P12-ASSUMPTION"]
             [1 "eq-sym" "_" "P12-ASSUMPTION"]
             [1 "eq-sym" "tt" "C5-UNRESOLVED"]
             [1 "eq-sym" "^:verified eq-sym" "P12-PROOF"]
             [1 "eq-sym" "^{} eq-sym" "P12-PROOF"]
             [1 "eq-sym" "#?(:jvm eq-sym :default sorry)" "P12-PROOF"]
             [1 "eq-sym" "unknown" "C5-UNRESOLVED"]
             [1 "eq-sym" "eq-trans" "L5-TYPE-MISMATCH"]
             [1 "(Eq A left right)" "(Eq A left left)" "L5-TYPE-MISMATCH"]
             [2 "defthm ex-falso" "defthm  ex-falso" "DOM19-STALE"]
             [2 "(:profile :formal)" "(:profile :formal) (:requires [uniform.formal.logic :refer [Eq]])"
              "C5-UNRESOLVED"]]]
      (is (= expected (problem #(replay (prepare (update original i replace! from to)))))
          (str from " -> " to)))
    (is (= "C5-UNRESOLVED"
           (problem #(module/prepare! (module/read-source! :request "r.uform" request)
                                      (module/read-source! :proof "p.uform" proof) []))))
    (testing "change the projection and update the citation, leaving the old proof"
      (let [changed (replace! request "[(success v) v]" "[(success v) fallback]")
            cited (replace! proof (module/sha request) (module/sha changed))]
        (is (= "L5-TYPE-MISMATCH" (problem #(replay (prepare [changed cited library])))))))))

(defn- standalone [definitions claims proofs]
  (let [header "(ns demo (:profile :formal) (:target :proof-kernel)
                    (:safety :safe) (:facets #{:uniform.facet.proof})
                    (:effects #{}) (:capabilities #{}) "
        request (str header "(:metadata {:assumptions [] :libraries {}}))\n" definitions "\n" claims)
        proof (str header "(:metadata {:request-sha256 " (pr-str (module/sha request)) "}))\n" proofs)]
    (replay (module/prepare! (module/read-source! :request "r.uform" request)
                             (module/read-source! :proof "p.uform" proof) []))))

(deftest input-scope-and-conversion
  (let [props "(definductive True [] :sort Prop (tt [])) (definductive False [] :sort Prop)"
        goal "(claim id (forall [P Prop p P] P))"
        identity-proof "(defthm id (forall [P Prop p P] P) (fn [Q Prop q Q] q))"
        try-proof #(problem (fn [] (standalone %1 %2 %3)))]
    (is (= :checked (:status (standalone "" goal identity-proof))))
    (is (= "P12-PROOF" (try-proof "" goal (replace! identity-proof "[Q Prop q Q] q" "[Q Prop q Q] (q)"))))
    (is (= "P12-PROOF" (try-proof "(definductive _ [] :sort Prop)" goal identity-proof)))
    (is (= "P12-PROOF" (try-proof "(definductive Bad [] :sort Prop (_ []))" goal identity-proof)))
    (testing "nested shadowing must not let a witness change type"
      (is (= "L5-TYPE-MISMATCH"
             (try-proof props "(claim contradiction False)"
                        "(defthm contradiction False
                           (((fn [P Prop] (fn [p P] (fn [P Prop] p))) True) (tt) False))"))))
    (testing "substitution under both a binder and a constructor pattern is capture avoiding"
      (let [swap "(forall [P Prop Q Prop x P y Q] P)"
            wrap (fn [body]
                   (standalone "(definductive Wrap [Q Prop] :sort Prop (wrap [z Q]))"
                               (str "(claim first-proof " swap ")")
                               (str "(defthm first-proof " swap
                                    " (fn [P Prop Q Prop x P y Q] " body "))")))]
        (is (= :checked (:status (wrap "((fn [z P x Q] z) x y)"))))
        (is (= :checked (:status (wrap "((fn [z P] (match (wrap Q y)
                                 :motive (fn [_ (Wrap Q)] P) [(wrap x) z])) x)"))))
        (is (= "L5-TYPE-MISMATCH" (:diagnostic (wrap "(match (wrap Q y)
                                 :motive (fn [_ (Wrap Q)] P) [(wrap x) x])"))))))
    (testing "large elimination, unsaturated types, hidden recursion and invalid sorts"
      (doseq [[decl expected]
              [["(definductive Bad [] :sort (Type 0) (bad [x (-> Bad False)]))" "L5-TYPE-MISMATCH"]
               ["(definductive Bad [A Type] :sort Type (bad [A Prop]))" "P12-PROOF"]
               ["(definductive Bad [] :sort Type (bad [A Type]))" "P12-UNIVERSE"]
               ["(definductive Bad [] :sort Prop (bad [x Prop x Prop]))" "P12-PROOF"]
               ["(definductive Bad [] :sort Prop (tt []))" "P12-PROOF"]
               ["(definductive Bad [] :indices [x True] :sort Prop (bad []))" "L5-TYPE-MISMATCH"]
               ["(definductive Bad [] :indices [x True] :sort Prop (bad [] False))" "L5-TYPE-MISMATCH"]
               ["(def large (-> False Type)
                    (fn [p False] (match p :motive (fn [_ False] Type))))" "P12-UNIVERSE"]
               ["(def type-in-type Type Type)" "L5-TYPE-MISMATCH"]
               ["(def open P tt)" "C5-UNRESOLVED"]
               ["(def no-match True (match tt :motive (fn [_ True] True)))" "P12-TOTALITY"]
               ["(def bad-motive True (match tt :motive (fn [_ False] True) [(tt) tt]))"
                "L5-TYPE-MISMATCH"]]]
        (is (= expected (try-proof (str props " " decl) goal identity-proof)) decl)))))

(deftest structural-recursion
  (let [[request proof library] (fixture "nat-equality")]
    (doseq [[from to expected]
            [["(add k n)" "(add m n)" "P12-TOTALITY"]
             ["(add k n)" "(add (succ k) n)" "P12-TOTALITY"]
             ["(add k n)" "((fn [f (-> Nat Nat Nat)] (f k n)) add)" "P12-TOTALITY"]
             ["(add k n)" "((fn [k Nat] (add k n)) m)" "P12-TOTALITY"]
             ["{:decreasing m}" "{:decreasing n}" "P12-TOTALITY"]
             ["[(zero) n]" "" "P12-TOTALITY"]
             ["[(zero) n]" "[(succ j) j]" "P12-TOTALITY"]
             ["[(zero) n]" "[(zero i) n]" "L5-TYPE-MISMATCH"]
             ["(succ [n Nat])" "(succ [n (-> Nat Nat)])" "L5-TYPE-MISMATCH"]]]
      (let [changed (replace! request from to)
            cited (replace! proof (module/sha request) (module/sha changed))]
        (is (= expected (problem #(replay (prepare [changed cited library])))) to)))
    (is (= "P12-TOTALITY"
           (problem #(replay (prepare [request (replace! proof "{:decreasing n}" "{:decreasing k}")
                                       library])))))))

(deftest receipt-replay-and-command
  (let [args (paths "result-unique")
        raw (cli/prove! args)
        receipt (edn/read-string raw)
        file (java.io.File/createTempFile "uniform-proof" ".edn")
        verify #(cli/prove! (into args ["--replay" (str file)]))]
    (try
      (is (= :checked (:status receipt)))
      (is (= :uniform/explicit-proof-v1 (:artifact receipt)))
      (is (= [:library :request :proof] (mapv :role (:inputs receipt))))
      (is (true? (:clojure-seed-boundary? receipt)))
      (is (false? (:self-hosted? receipt)))
      (is (false? (:check-elision-eligible? receipt)))
      (is (= (get-in @plan [:source :sha256]) (get-in receipt [:checker :source :sha256])))
      (is (= #{"uniform/formal/cli.clj" "uniform/formal/module.clj"}
             (set (keys (:host-adapters receipt)))))
      (is (= [3] (mapv :form-index (:claim-locations receipt))))
      (is (= [1] (mapv :form-index (:proof-locations receipt))))
      (spit file raw)
      (is (= raw (verify)))
      (is (= raw (with-out-str (dispatch/dispatch! nil (into ["prove"] args)))))
      (testing "even an internally consistent success record cannot grant elision"
        (let [altered (assoc (dissoc receipt :receipt-sha256) :check-elision-eligible? true)]
          (spit file (prn-str (assoc altered :receipt-sha256 (module/sha (pr-str altered)))))
          (is (= "DOM19-STALE" (problem verify)))))
      (testing "an old receipt cannot bypass the checker"
        (spit file raw)
        (doseq [fake [true :verified {:ok? true} (assoc receipt :claims [])]]
          (with-redefs [bootstrap/p15-s23-stage2-runtime-execute-function (constantly fake)]
            (is (= "P12-TRUST" (problem verify)))))
        (with-redefs [bootstrap/p15-s23-stage2-runtime-execute-function
                      (fn [& _] (throw (StackOverflowError.)))]
          (is (= "P12-RESOURCE" (problem verify)))))
      (doseq [bad [[] [(first args)] (conj args "--allow-sorry")
                   (into args ["--solver" "trusted"]) (into args ["--destination" "a.edn"])
                   (into args ["--replay" "a" "--replay" "b"])]]
        (is (= "B1-INPUT" (problem #(cli/prove! bad)))))
      (finally (.delete file)))))

(defn- safety-artifact [additional]
  ;; Exercise the C10 decision path with the same injected source and C9
  ;; inputs as the M3 integration test. Only the supplied summaries vary.
  (c10/with-operations
    {:read-source-form-records (fn [_ _] [{:form '(ns demo (:profile :formal)
                                                      (:facets #{:uniform.facet.proof}))}])
     :validate-ns-syntax! (fn [_ _] nil)
     :parse-module (fn [_ _] (merge module/policy {:module 'demo :metadata {}} additional))
     :compiler-c9-ownership-source-artifact
     (fn [_ _] {:kind :uniform/stage0-c9-ownership-checker-artifact :artifact-id "sha256:c9"
                :capability-based-proof {:status :complete}})}
    #(c10/compiler-c10-safety-source-artifact "demo.uform" "demo")))

(deftest supplied-summaries-have-no-safety-authority
  (let [base (safety-artifact {})
        receipt (edn/read-string (cli/prove! (paths "result-unique")))]
    (is (= [7 3 3] (mapv #(count (get-in base [% :records]))
                         [:proof-obligation-list :proof-certificate-references :runtime-check-list])))
    (doseq [k [:formal-certificates :proof-certificates]
            cert [receipt (assoc receipt :check-elision-eligible? true)
                  {:status :verified :axioms ['hypothesis]} {:status :unsat}]]
      (is (= base (safety-artifact {k [cert]}))))))

(deftest replay-library-closure-and-scripts
  (let [[proof _ request] (paths "imported-proofs")
        modules (mapv #(str "language/stdlib/src/uniform/formal/" % ".uform")
                      ["logic" "nat" "bool" "list"])
        args (into [proof "--request" request] (mapcat #(vector "--library" %) modules))
        receipt (edn/read-string (cli/prove! args))
        req (module/read-text! request)
        src (module/read-text! proof)
        libs (mapv #(module/read-source! :library % (module/read-text! %)) modules)
        run (fn [input terms libraries]
              (replay (module/prepare! (module/read-source! :request request input)
                                       (module/read-source! :proof proof terms) libraries)))]
    (is (= '[imported-add-zero-right imported-add-comm-example imported-bnot-twice
             imported-list-append-nil imported-list-length-nil decide-ground-add imp-id]
           (mapv :name (:claims receipt))))
    (is (= [:library :library :library :library :request :proof] (mapv :role (:inputs receipt))))
    (is (= 'refl (get-in receipt [:claims 5 :proof :fn :fn :name])))
    (is (= :lam (get-in receipt [:claims 6 :proof :op])))
    (is (= "C5-UNRESOLVED" (problem #(run req src (reverse libs)))))
    (is (= "C5-UNRESOLVED" (problem #(run req src (pop libs)))))
    (is (= "P12-PROOF" (problem #(run req src (conj libs (first libs))))))
    (doseq [[from to] [["(intro n)" "(intro m)"] ["(intros a b)" "(intros b a)"]
                       ["(exact (add-zero-right n))" "assumption"]
                       ["(by rfl)" "(by rfl rfl)"] ["(by decide)" "(by)"]
                       ["(by decide)" "(by omega)"] ["(by decide)" "(by sorry)"]
                       ["(by decide)" "(by {:status :verified})"]]]
      (is (= "P12-TACTIC" (problem #(run req (replace! src from to) libs))) to))
    (testing "a generated term still has to prove the exact goal"
      (let [change #(replace! % "(succ (succ (succ (succ (succ (zero))))))" "(succ (zero))")
            changed (change req)
            cited (replace! (change src) (module/sha req) (module/sha changed))]
        (is (= "L5-TYPE-MISMATCH" (problem #(run changed cited libs))))))
    (testing "the caller can provide a real proof without using any tactic"
      (let [explicit (replace! src "(by (intros a b) (exact (add-comm a b)))"
                               "(fn [a Nat b Nat] (add-comm a b))")]
        (is (= (:claims receipt) (:claims (run req explicit libs))))))))
