(ns uniform.tooling.reader-conditionals-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [uniform.reader.conditionals :as reader-conditionals]
            [uniform.tooling.reader-conditionals :as tooling]))

(defn- span [source text]
  (let [start (.indexOf ^String source ^String text)]
    {:char-start start :char-end (+ start (.length ^String text))}))

(def ^:private source
  "(ns codec (:requires #?(:jvm [impl.jvm] :default [impl.portable])) (:exports [encode]) (def encode 1))")

(def ^:private conditional-source
  (str "(ns tooling.codec\n"
       "  (:target :jvm)\n"
       "  (:requires #?(:jvm [impl.jvm :as impl]\n"
       "                 :default [impl.portable :as impl]))\n"
       "  (:exports [encode]))\n"
       "(defn encode [x] (impl/encode x))\n"
       "#?(:jvm (def label \"jvm\")\n"
       "   :default (def label \"portable\")) ; preserved comment\n"))

(def ^:private jvm-destination
  {:schema-version 1
   :registry "uniform.platforms/1"
   :target :jvm
   :platforms {:jvm "21"}
   :locked? false})

(def ^:private explicit-jvm-destination
  (assoc jvm-destination :locked? true))

(def ^:private unconditional-product
  {:form-tree [{:form-id :definition :kind :list :children []}]
   :root-form-ids [:definition]
   :parsed-values ['(def value 1)]})

(def ^:private raw-product
  (let [jvm-span (span source "impl.jvm")
        portable-span (span source "impl.portable")]
    {:form-tree
     [{:form-id :top :kind :list :children [:conditional]
       :span {:char-start 0 :char-end (.length ^String source)}}
      {:form-id :conditional :kind :reader-conditional :children [:branches]
       :span (let [start (.indexOf ^String source "#?")]
               {:char-start start
                :char-end (+ (str/last-index-of source ")") 1)})}
      {:form-id :branches :kind :list
       :children [:jvm-selector :jvm-payload :default-selector :default-payload]
       :span {:char-start (.indexOf ^String source "(")
              :char-end (.length ^String source)}}
      {:form-id :jvm-selector :kind :keyword :span (span source ":jvm")}
      {:form-id :jvm-payload :kind :vector :children [:jvm-symbol]
       :span jvm-span}
      {:form-id :jvm-symbol :kind :symbol :span jvm-span}
      {:form-id :default-selector :kind :keyword :span (span source ":default")}
      {:form-id :default-payload :kind :vector :children [:portable-symbol]
       :span portable-span}
      {:form-id :portable-symbol :kind :symbol :span portable-span}]
     :top-level-form-ids [:top]
     :parsed-values []}))

(def ^:private selected-product
  {:form-tree [{:form-id :top :kind :list :children [:conditional]
                :span {:char-start 0 :char-end (.length ^String source)}}
               {:form-id :conditional :kind :reader-conditional
                :children [:branches] :span (span source "#?(:jvm [impl.jvm] :default [impl.portable])")}
               {:form-id :jvm-payload :kind :vector :children [:jvm-symbol]
                :span (span source "impl.jvm")}
               {:form-id :jvm-symbol :kind :symbol :span (span source "impl.jvm")}]
   :top-level-form-ids [:top]
   :parsed-values [(list 'ns 'codec
                         (list :requires '[impl.jvm])
                         (list :exports '[encode]))
                   '(def encode impl.jvm/encode)]
   :reader-selection
   {:descriptor {:target :jvm :platforms {:jvm "21"} :locked? true}
    :selected-occurrences [:top :conditional :jvm-payload :jvm-symbol]
    :decisions [{:form-id :conditional :selector-id :jvm-selector
                 :branch-id :jvm-payload :inserted [:jvm-payload]
                 :span (span source "#?(:jvm [impl.jvm] :default [impl.portable])")}]}
   :unselected-products raw-product})

(deftest semantic-tokens-mark-selectors-and-inactive-branches
  (let [tokens (tooling/semantic-tokens source selected-product)
        by-text (into {} (map (juxt :text identity) tokens))]
    (is (= [:reader-active] (:modifiers (get by-text "#?"))))
    (is (= [:conditional-selector] (:modifiers (get by-text ":jvm"))))
    (is (= [:conditional-selector] (:modifiers (get by-text ":default"))))
    (is (= [:reader-active] (:modifiers (get by-text "impl.jvm"))))
    (is (= [:reader-inactive] (:modifiers (get by-text "impl.portable"))))
    (is (= :reader-conditional (:type (get by-text "#?"))))
    (is (= 0 (:line (get by-text "ns"))))))

(deftest inspection-exposes-selected-dependencies-exports-and-repl-forms
  (let [inspection (tooling/inspect-view "codec.uform" source selected-product)]
    (is (= :accepted (:status inspection)))
    (is (= :jvm (get-in inspection [:target-descriptor :target])))
    (is (= 'codec (:namespace inspection)))
    (is (= '[[impl.jvm]]
           (get-in inspection [:selected-dependencies :requires])))
    (is (= '[encode] (:exports inspection)))
    (is (= ['(def encode impl.jvm/encode)] (:repl-forms inspection)))
    (is (= 9 (count (:all-form-tree inspection))))
    (is (= 4 (count (:selected-form-tree inspection))))))

(deftest inspection-accepts-active-c2-wrapper-and-c5-projections
  (let [dependency-graph {:module 'codec :dependencies [{:module 'impl.jvm}]}
        import-export-table {:requires [{:module 'impl.jvm :alias 'impl}]
                             :imports [] :exports ['encode]}
        products {:full-c2-artifact raw-product
                  :selected-products (select-keys selected-product
                                                  [:form-tree :root-form-ids
                                                   :top-level-form-ids
                                                   :parsed-records :parsed-values])
                  :reader-selection (:reader-selection selected-product)
                  :import-export-table import-export-table
                  :dependency-graph dependency-graph}
        inspection (tooling/inspect-view "codec.uform" source products)]
    (is (= 9 (count (:all-form-tree inspection))))
    (is (= 4 (count (:selected-form-tree inspection))))
    (is (= import-export-table (:import-export-table inspection)))
    (is (= dependency-graph (:dependency-graph inspection)))
    (is (= [{:module 'impl.jvm :alias 'impl}]
           (get-in inspection [:selected-dependencies :requires])))
    (is (= ['encode] (:exports inspection)))))

(deftest semantic-token-positions-use-lsp-utf16-columns
  (let [text "😀 #?(:jvm value :default fallback)"
        tokens (tooling/semantic-tokens text {})
        conditional (first (filter #(= "#?" (:text %)) tokens))
        value-token (first (filter #(= "value" (:text %)) tokens))]
    (is (= 3 (:character conditional)))
    (is (= 11 (:character value-token)))
    (is (= 2 (:length (first tokens))))))

(deftest semantic-tokens-recognize-reader-splice-dispatch
  (let [tokens (tooling/semantic-tokens "#?@(:jvm [x] :default [y])" {})
        splice (first tokens)]
    (is (= :reader-splice (:type splice)))
    (is (= 3 (:length splice)))
    (is (= "#?@" (:text splice)))))

(deftest inspection-preserves-reader-diagnostics
  (let [bad-source "#?(:jvm x)"
        diagnostic {:id "RC-NO-MATCH"
                    :message "No branch matches the descriptor."
                    :source-span (span bad-source "#?")}
        inspection (tooling/inspect-view "bad.uform" bad-source
                                         {:status :rejected
                                          :diagnostics [diagnostic]})]
    (is (= :rejected (:status inspection)))
    (is (= [diagnostic] (:diagnostics inspection)))
    (is (= {:start {:line 0 :character 0} :end {:line 0 :character 2}}
           (get-in inspection [:editor-data :diagnostics 0 :range])))))

(deftest inspection-exposes-descriptors-carried-by-diagnostics
  (let [descriptor {:schema-version 1 :registry "uniform.platforms/1"
                    :target :jvm :platforms {:jvm "not-a-version"} :locked? false}
        diagnostic {:id "RC-DESCRIPTOR"
                    :message "Invalid explicit destination descriptor."
                    :facts {:descriptor descriptor}}
        inspection (tooling/inspect-view "bad-descriptor.uform" "#?(:jvm x)"
                                         {:status :rejected
                                          :diagnostics [diagnostic]})]
    (is (= :rejected (:status inspection)))
    (is (= descriptor (:target-descriptor inspection)))
    (is (= [diagnostic] (:diagnostics inspection)))))

(deftest inspection-retains-scoped-explicit-destination-for-unselected-source
  (let [source-path "ordinary.uform"
        expected (reader-conditionals/validate-destination!
                  explicit-jvm-destination :reproducible)
        inspection
        (reader-conditionals/with-build
         source-path [explicit-jvm-destination] :reproducible
         #(tooling/inspect-view source-path "(def value 1)" unconditional-product))]
    (is (= :accepted (:status inspection)))
    (is (= expected (:target-descriptor inspection)))
    (is (= expected (get-in inspection [:lint-input :target-descriptor])))
    ;; Reporting the requested view is presentation data, not R2 selection authority.
    (is (nil? (:reader-selection inspection)))
    (is (= [:definition] (:active-form-ids inspection)))))

(deftest inspection-does-not-borrow-destination-from-another-source-scope
  (let [owner-path "owner.uform"
        other-path "other.uform"
        inspection
        (reader-conditionals/with-build
         owner-path [explicit-jvm-destination] :reproducible
         #(tooling/inspect-view other-path "(def value 1)" unconditional-product))]
    (is (= :accepted (:status inspection)))
    (is (nil? (:target-descriptor inspection)))
    (is (nil? (get-in inspection [:lint-input :target-descriptor])))
    (is (nil? (:reader-selection inspection)))))

(deftest inspection-does-not-overlay-request-destination-on-selected-products
  (let [source-path "selected-without-reader-receipt.uform"
        selected-products {:form-tree [{:form-id :selected :kind :list :children []}]
                           :root-form-ids [:selected]
                           :parsed-values ['(def selected 1)]}
        products (assoc unconditional-product :selected-products selected-products)
        inspection
        (reader-conditionals/with-build
         source-path [explicit-jvm-destination] :reproducible
         #(tooling/inspect-view source-path "(def selected 1)" products))]
    (is (= :accepted (:status inspection)))
    (is (= [:selected] (mapv :form-id (:selected-form-tree inspection))))
    (is (nil? (:reader-selection inspection)))
    (is (nil? (:target-descriptor inspection)))
    (is (nil? (get-in inspection [:lint-input :target-descriptor])))))

(deftest inspection-prefers-reader-and-diagnostic-descriptors-over-request-scope
  (let [request-descriptor explicit-jvm-destination
        product-descriptor (assoc-in explicit-jvm-destination [:platforms :jvm] "22")
        diagnostic-descriptor (assoc-in explicit-jvm-destination [:platforms :jvm] "23")
        selected (-> selected-product
                     (assoc :descriptor product-descriptor)
                     (assoc-in [:reader-selection :descriptor] jvm-destination))
        inspect-in-scope
        (fn [path products]
          (reader-conditionals/with-build
           path [request-descriptor] :reproducible
           #(tooling/inspect-view path source products)))
        selected-inspection (inspect-in-scope "selected.uform" selected)
        described-inspection
        (inspect-in-scope "described.uform"
                          (assoc unconditional-product :descriptor product-descriptor))
        nested-described-inspection
        (inspect-in-scope "nested-described.uform"
                          (assoc unconditional-product :selected-products
                                 (assoc unconditional-product :descriptor
                                        product-descriptor)))
        diagnostic-inspection
        (inspect-in-scope "diagnosed.uform"
                          {:status :rejected
                           :diagnostics [{:id "RC-NO-MATCH"
                                          :facts {:descriptor diagnostic-descriptor}}]})]
    (is (= jvm-destination (:target-descriptor selected-inspection)))
    (is (= product-descriptor (:target-descriptor described-inspection)))
    (is (= product-descriptor (:target-descriptor nested-described-inspection)))
    (is (= diagnostic-descriptor (:target-descriptor diagnostic-inspection)))
    (is (= diagnostic-descriptor
           (get-in diagnostic-inspection [:lint-input :target-descriptor])))))

(deftest inspection-does-not-reuse-explicit-destination-after-request-ends
  (let [source-path "same-path.uform"
        scoped (reader-conditionals/with-build
                source-path [explicit-jvm-destination] :reproducible
                #(tooling/inspect-view source-path "(def value 1)"
                                       unconditional-product))
        later (tooling/inspect-view source-path "(def value 1)"
                                    unconditional-product)]
    (is (= explicit-jvm-destination (:target-descriptor scoped)))
    (is (nil? (:reader-selection scoped)))
    (is (nil? (:target-descriptor later)))
    (is (nil? (get-in later [:lint-input :target-descriptor])))))

(deftest inspection-retains-explicit-descriptor-from-no-match-diagnostic
  (let [file (java.io.File/createTempFile "uniform-reader-no-match-" ".uform")
        path (.toPath file)
        input "#?(:bun/v19 (def mode \"bun\"))\n"]
    (try
      (spit file input)
      (reader-conditionals/with-destination
       jvm-destination
       #(let [inspection (tooling/inspect-file! path)]
          (is (= :rejected (:status inspection)))
          (is (= jvm-destination (:target-descriptor inspection)))
          (is (= "RC-NO-MATCH" (get-in inspection [:diagnostics 0 :id])))
          (is (= input (:source-text inspection)))
          (is (seq (:all-form-tree inspection)))
          (is (= [:unresolved] (mapv :state (:conditional-branches inspection))))
          (is (some (fn [t] (= [:reader-unresolved] (:modifiers t)))
                    (:semantic-tokens inspection)))
          (is (= "RC-NO-MATCH" (get-in inspection [:lint-input :diagnostics 0 :id])))
          (is (= :error (get-in inspection [:lint-input :diagnostics 0 :severity])))
          (is (= (get-in inspection [:diagnostics 0 :source-span])
                 (get-in inspection [:lint-input :diagnostics 0 :source-span])))
          (is (every? empty? [(:active-form-ids inspection) (:inactive-form-ids inspection)
                              (:repl-forms inspection) (:selected-form-tree inspection)
                              (get-in inspection [:lint-input :semantic-roots])]))))
      (finally (.delete file)))))

(deftest explicit-invalid-destination-is-rejected-without-inference
  (let [descriptor {:schema-version 1 :registry "uniform.platforms/1"
                    :target :jvm :platforms {:jvm "not-a-version"} :locked? false}
        error (try
                (reader-conditionals/validate-destination! descriptor :local)
                nil
                (catch clojure.lang.ExceptionInfo error error))]
    (is (instance? clojure.lang.ExceptionInfo error))
    (is (= descriptor (get-in (ex-data error) [:facts :descriptor])))))

(deftest tooling-rejects-non-uform-paths-before-reading
  (doseq [path ["does-not-exist.txt" "folder/.uform" ".uform" "legacy.qst"]]
    (let [inspection (tooling/inspect-file! path)
          error (try
                  (tooling/format-file path)
                  nil
                  (catch clojure.lang.ExceptionInfo error error))]
      (is (= :rejected (:status inspection)))
      (is (= "RC-TOOLING-PATH" (get-in inspection [:diagnostics 0 :id])))
      (is (= "RC-TOOLING-PATH" (get-in inspection [:editor-data :diagnostics 0 :code])))
      (is (= "RC-TOOLING-PATH" (:id (ex-data error)))))))

(deftest inspection-marks-unconditional-forms-active-and-reports-file-errors
  (let [inspection (tooling/inspect-view "plain.uform" "(def value 1)"
                                         {:form-tree [{:form-id :definition
                                                       :kind :list
                                                       :children []}]
                                          :root-form-ids [:definition]
                                          :parsed-values ['(def value 1)]})
        missing-file (java.io.File/createTempFile "uniform-reader-tooling-missing-" ".uform")
        _ (.delete missing-file)
        missing (tooling/inspect-file! missing-file)]
    (is (= [:definition] (:active-form-ids inspection)))
    (is (= [] (:inactive-form-ids inspection)))
    (is (= :rejected (:status missing)))
    (is (= "RC-TOOLING-IO" (get-in missing [:diagnostics 0 :id])))
    (is (= "RC-TOOLING-IO" (get-in missing [:editor-data :diagnostics 0 :code])))))

(deftest formatter-preserves-comments-strings-and-branch-order
  (let [input (str "#?(\n:jvm\n[alpha\n      beta]\n:default\n; keep this comment\n"
                   "[portable \"line one\n  line two\"] )\n")
        output (tooling/format-source input)]
    (is (= (tooling/format-source output) output))
    (is (str/includes? output "; keep this comment"))
    (is (str/includes? output "\"line one\n  line two\""))
    (is (< (.indexOf output ":jvm") (.indexOf output ":default")))
    (is (< (.indexOf output "alpha") (.indexOf output "portable")))
    (is (= "    :jvm" (nth (str/split-lines output) 1)))
    (is (= "    :default" (nth (str/split-lines output) 4)))
    (is (= "    ; keep this comment" (nth (str/split-lines output) 5)))))

(deftest formatter-keeps-source-lexemes-and-does-not-rewrite-file
  (let [input "(def message \"one\\n  two\")  ; tail\n"
        output (tooling/format-source input)]
    (is (str/includes? output "\"one\\n  two\""))
    (is (str/includes? output "; tail"))
    (is (= 1 (count (re-seq #"message" output))))
    (is (= "(def message \"one\\n  two\")  ; tail\n" output))))

(deftest format-file-returns-indented-text-without-writing-the-source
  (let [file (java.io.File/createTempFile "uniform-reader-tooling-" ".uform")
        path (.toPath file)
        input "(do\n    (def value 1)\n   )\n"]
    (try
      (spit file input)
      (is (= "(do\n  (def value 1)\n)\n" (tooling/format-file path)))
      (is (= input (slurp file)))
      (let [inspection (tooling/inspect-file! path)]
        (is (= :accepted (:status inspection)))
        (is (= ['(do (def value 1))] (:repl-forms inspection)))
        (is (seq (get-in inspection [:editor-data :semantic-tokens]))))
      (finally (.delete file)))))

(deftest format-file-preserves-comments-and-unmatched-branches-without-a-destination
  (let [file (java.io.File/createTempFile "uniform-reader-unmatched-" ".uform")
        path (.toPath file)
        input (str "#?(:bun/v19 (def mode \"bun\")\n"
                   "   :deno/v21 (def mode \"deno\")) ; preserve both alternatives\n")]
    (try
      (spit file input)
      (let [formatted (tooling/format-file path)]
        (is (str/includes? formatted ":bun/v19"))
        (is (str/includes? formatted ":deno/v21"))
        (is (str/includes? formatted "; preserve both alternatives"))
        (is (str/includes? formatted "\"bun\""))
        (is (str/includes? formatted "\"deno\""))
        (is (< (.indexOf formatted ":bun/v19") (.indexOf formatted ":deno/v21")))
        (is (= (tooling/format-source formatted) formatted))
        (is (= input (slurp file))))
      (finally (.delete file)))))

(deftest actual-file-tooling-retains-and-classifies-unselected-branches
  (let [file (java.io.File/createTempFile "uniform-reader-conditionals-" ".uform")
        path (.toPath file)]
    (try
      (spit file conditional-source)
      (reader-conditionals/with-destination
       jvm-destination
       #(let [inspection (tooling/inspect-file! path)
              formatted (tooling/format-file path)
              tokens (:semantic-tokens inspection)
              token-state (fn [text]
                            (set (mapcat :modifiers
                                         (filter (fn [token] (= text (:text token)))
                                                 tokens))))]
          (is (= :accepted (:status inspection)))
          (is (= 'tooling.codec (:namespace inspection)))
          (is (= '[[impl.jvm :as impl]]
                 (get-in inspection [:selected-dependencies :requires])))
          (is (= '[encode] (:exports inspection)))
          (is (= '(def label "jvm") (second (:repl-forms inspection))))
          (is (contains? (token-state "impl.jvm") :reader-active))
          (is (contains? (token-state "impl.portable") :reader-inactive))
          (is (contains? (token-state ":jvm") :conditional-selector))
          (is (str/includes? formatted "impl.portable"))
          (is (str/includes? formatted "; preserved comment"))
          (is (= conditional-source (slurp file)))))
      (finally (.delete file)))))

(deftest inspect-documentation-follows-selected-public-occurrences
  (let [source-text (str "(ns tooling.doc (:target :jvm) (:exports [encode])\n"
                         "  (:doc #?(:jvm/v22 \"Exact module\" :jvm \"Legacy module\")))\n"
                         "(def ^{:doc \"Private note\"} helper 0)\n"
                         "#?@(:jvm/v22 [(defn ^{:doc \"Exact implementation\"} encode [value] value)]\n"
                         "    :jvm [(defn ^{:doc \"Legacy implementation\"} encode [value] value)])")
        path "tooling.doc.uform"
        inspect (fn [version]
                  (reader-conditionals/with-destination
                    (assoc-in jvm-destination [:platforms :jvm] version)
                    #(tooling/inspect-view path source-text
                                           (reader-conditionals/read-views! path source-text))))
        exact (inspect "22")
        legacy (inspect "17")
        exact-docs (:documentation-input exact)
        legacy-docs (:documentation-input legacy)
        exact-id (get-in exact-docs [:definitions 0 :form-id])
        legacy-id (get-in legacy-docs [:definitions 0 :form-id])]
    (is (= 'tooling.doc (:module exact-docs)))
    (is (= "Exact module" (:doc exact-docs)))
    (is (= "Legacy module" (:doc legacy-docs)))
    (is (= [{:name 'encode :kind :function :doc "Exact implementation"}]
           (mapv #(select-keys % [:name :kind :doc]) (:definitions exact-docs))))
    (is (= ["Legacy implementation"] (mapv :doc (:definitions legacy-docs))))
    (is (not (str/includes? (pr-str exact-docs) "Private note")))
    (is (not= exact-id legacy-id))
    (is (some #{exact-id} (:active-form-ids exact)))
    (is (some #{exact-id} (get-in exact [:lint-input :semantic-roots])))
    (is (not-any? #{legacy-id} (get-in exact [:lint-input :semantic-roots])))
    (is (= [] (get-in exact [:lint-input :diagnostics])))
    (is (some #{legacy-id} (:inactive-form-ids exact)))
    (is (= (get-in exact [:reader-selection :source-hash])
           (:source-hash exact-docs) (:source-hash legacy-docs)))
    (is (= (:target-descriptor exact) (:target-descriptor exact-docs)))
    (is (= (:target-descriptor legacy) (:target-descriptor legacy-docs)))
    (is (integer? (get-in exact-docs [:definitions 0 :source-span :byte-start])))
    (is (nil? (:documentation-input
               (tooling/inspect-view path source-text
                                     {:status :rejected :diagnostics [{:id "RC-NO-MATCH"}]}))))))

(deftest tokens-distinguish-metadata-and-adjacent-selection
  (let [source-text ";; note\r\n^#?(:jvm :active :default :inactive) value\r\n"
        tokens (tooling/semantic-tokens source-text {})]
    (is (= [["^" :operator 1 0] ["#?" :reader-conditional 1 1]]
           (mapv (juxt :text :type :line :character) (take 2 (rest tokens))))))
  (let [diagnostic {:id "RC-SPLICE" :source-span {:char-start 1 :char-end 4}}
        result (tooling/inspect-view "a.uform" "\r\n#?@" {:diagnostics [diagnostic]})]
    (is (= {:start {:line 0 :character 0} :end {:line 1 :character 2}}
           (get-in result [:editor-data :diagnostics 0 :range])))))

(deftest lossless-views-do-not-authorize-semantic-tooling
  (let [path "unresolved.uform"
        text (str "(ns demo (:targets #{:jvm :js-ts}) (:exports [message]))\n"
                  "#?(:jvm (def message 1) :default (def message 2))\n"
                  "#?@(:jvm [(def extra 3)] :default [])")
        raw (reader-conditionals/read-lossless-views! path text)
        tokens (tooling/semantic-tokens text raw)
        inspected (tooling/inspect-view path text raw)]
    (is (= :unresolved (:status inspected)))
    (is (empty? (:diagnostics inspected)))
    (is (= (:form-tree raw) (:all-form-tree inspected)))
    (is (= (repeat 4 :unresolved) (map :state (:conditional-branches inspected))))
    (is (= tokens (:semantic-tokens inspected)))
    (is (= [:operator] (mapv :type (filter #(= "#{" (:text %)) tokens))))
    (is (not-any? #(= "#" (:text %)) tokens))
    (is (every? #{[:reader-unresolved] [:conditional-selector]} (map :modifiers tokens)))
    (is (nil? (:documentation-input inspected)))
    (is (every? empty? [(:active-form-ids inspected) (:inactive-form-ids inspected)
                        (:selected-form-tree inspected) (:repl-forms inspected)
                        (:exports inspected) (get-in inspected [:lint-input :semantic-roots])]))))
