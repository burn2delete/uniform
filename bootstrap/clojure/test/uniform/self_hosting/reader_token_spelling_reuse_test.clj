(ns uniform.self-hosting.reader-token-spelling-reuse-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh03-phase-lifetime-test]
            [uniform.self-hosting.sh03-compact-character-storage-test]))

;; Direct current-source semantic regressions, not authenticated C2/C5 or C14
;; admission. Existing owner helpers compile the actual Reader without repins.
(defn- owner [name]
  (var-get (ns-resolve 'uniform.self-hosting.sh03-phase-lifetime-test name)))
(defn- execute [function arguments]
  ((owner 'execute-plan) @(owner 'current-plan) function arguments))
(defn- input [text trivia?] ((owner 'input) text trivia?))
(defn- utf8-bytes [text]
  (mapv #(bit-and 255 %) (.getBytes ^String text java.nio.charset.StandardCharsets/UTF_8)))
(defn- scalar-substring [^String text start end]
  (subs text (.offsetByCodePoints text 0 start)
        (.offsetByCodePoints text 0 end)))
(def ^:private reader-conditionals-source-path
  "language/compiler/src/uniform/compiler/reader_conditionals.uform")
(def ^:private reader-conditionals-stage2-plan
  (delay
    (let [source-path reader-conditionals-source-path
          emitter (:emitter
                   (bootstrap/c-backend-stage2-plan-emitter-source-rule!
                    source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan
       emitter source-path (slurp source-path :encoding "UTF-8")))))
(defn- execute-reader-conditionals [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :reader-conditionals-module-stage2-test
    :compiler-artifact-plan? true}
   @reader-conditionals-stage2-plan function arguments))
(defn- observe [calls operation]
  (let [dispatch (ns-resolve 'uniform.bootstrap 'p15-s23-stage2-runtime-execute-function-scoped)
        original @dispatch]
    (with-redefs-fn
      {dispatch (fn [runtime plan callee arguments scope]
                  (swap! calls update callee (fnil inc 0))
                  (original runtime plan callee arguments scope))}
      operation)))
(defn- scan [text]
  (let [arguments (input text true)
        decoded (execute 'sh03-decode-source-bytes (subvec arguments 0 2))]
    (execute 'sh03-scan-tokens [(:characters decoded)])))

(deftest collection-semantic-keys-respect-structural-equality
  (let [semantic-key #(execute 'sh03-collection-semantic-key [%1 %2])
        left {:kind :set :items #{:a :b}}
        right {:kind :set :items #{:b :a}}]
    (is (= {:kind :map :entries {left :last}}
           (semantic-key :map [left :first right :last])))
    (is (= {:kind :set :items #{left}}
           (semantic-key :set [left right])))
    (is (= {:kind :vector :items [right left]}
           (semantic-key :vector [right left])))))

(deftest namespace-shape-checks-follow-metadata-wrapped-targets
  (doseq [[source status]
          [["^:private ^{:doc \"name\"} (ns sample (:doc \"a\"))" :accepted]
           ["^:private ^{:doc \"name\"} (ns 42)" :rejected]
           ["(ns sample (:requires [some.name]))" :accepted]
           ["(ns sample (:requires))" :rejected]
           ["(ns sample (:unknown :x))" :rejected]]]
    (is (= status (:status (execute 'sh03-read-source-unit (input source true)))) source)))

(deftest sh03-retains-raw-conditional-nodes-and-direct-splice-children
  (let [source "#?(:jvm [1 2] :default []) #?@(:jvm [3 4]) {:k 0 #?@(:jvm [5 6])} #{#?(:jvm :x) #?(:jvm :x)} #{[#?(:jvm :x) #?(:jvm :x)]} #?(:jvm \"café🙂\" :default \"x\")"
        result (execute 'sh03-read-source-unit (input source true))
        tree (:form-tree result)
        by-id (into {} (map (juxt :form-id identity)) tree)
        roots (mapv by-id (:top-level-form-ids result))
        [conditional splice pending-map pending-set nested-set unicode-conditional] roots
        expected-slices ["#?(:jvm [1 2] :default [])"
                         "#?@(:jvm [3 4])"
                         "{:k 0 #?@(:jvm [5 6])}"
                         "#{#?(:jvm :x) #?(:jvm :x)}"
                         "#{[#?(:jvm :x) #?(:jvm :x)]}"
                         "#?(:jvm \"café🙂\" :default \"x\")"]]
    (is (= :accepted (:status result)))
    (is (= [:reader-conditional :reader-splice :map :set :set :reader-conditional]
           (mapv :kind roots)))
    (is (= 1 (count (:children conditional))))
    (is (= :list (:kind (by-id (first (:children conditional))))))
    (let [arguments (mapv by-id
                          (:children (by-id (first (:children conditional)))))]
      (is (= 4 (count arguments)))
      (is (= [:keyword :vector :keyword :vector] (mapv :kind arguments))))
    (is (= 1 (count (:children splice))))
    (is (= :list (:kind (by-id (first (:children splice))))))
    (is (= 3 (count (:children pending-map))))
    (is (= 2 (count (:children pending-set))))
    (is (= 1 (count (:children nested-set))))
    (is (= :reader-conditional (:kind unicode-conditional)))
    (doseq [[node expected] (map vector roots expected-slices)]
      (let [slice (:raw node)
            start (:scalar-start slice)
            end (:scalar-end slice)]
        (is (= :uniform/source-slice (:artifact slice)))
        (is (= (.offsetByCodePoints ^String source 0 start)
               (get-in node [:span :start :char])))
        (is (= (.offsetByCodePoints ^String source 0 end)
               (get-in node [:span :end :char])))
        (is (= (get-in node [:span :byte-start]) (:byte-start slice)))
        (is (= (get-in node [:span :byte-end]) (:byte-end slice)))
        (is (= expected (scalar-substring source start end)))))
    (is (every? #(contains? by-id %) (mapcat :children roots)))
    (is (not-any? :reader-conditional-child? tree))))

(deftest sh03-parses-inactive-malformed-branch-syntax-before-selection
  (let [result (execute 'sh03-read-source-unit
                        (input "#?(:jvm 1 :default \"unterminated)" true))]
    (is (= :rejected (:status result)))
    (is (= :unclosed-string (get-in result [:diagnostics 0 :reader-state :reason])))))

(deftest reader-conditionals-uniform-source-dispatches-through-stage2
  (let [registry (edn/read-string
                  (slurp "contracts/reader-platforms.edn" :encoding "UTF-8"))
        descriptor {:schema-version 1 :registry (:revision registry)
                    :target :jvm :platforms {:jvm "21.0"} :locked? false}
        branches [{:selector :jvm :span {:source "stage2-conditional.uform"}}
                  {:selector :default :span {:source "stage2-conditional.uform"}}]
        registry-result (execute-reader-conditionals 'rc-registry-validate [registry])
        version-result (execute-reader-conditionals
                        'rc-version-compare ["21.10" "21.2" :decimal])
        descriptor-result (execute-reader-conditionals
                          'rc-descriptor-validate [descriptor registry :local])
        branch-result (execute-reader-conditionals
                       'rc-select-branches [branches descriptor registry])]
    (is (= :uniform/stage2-compiler-artifact-plan
           (:kind @reader-conditionals-stage2-plan)))
    (is (= :accepted (:status registry-result)))
    (is (= "uniform.platforms/1" (:registry-revision registry-result)))
    (is (= :accepted (:status version-result)))
    (is (= 1 (:comparison version-result)))
    (is (= :accepted (:status descriptor-result)))
    (is (= :accepted (:status branch-result)))
    (is (= 0 (:index branch-result)))
    (is (= :jvm (:selector branch-result)))))

(deftest registered-reader-tags-check-the-complete-payload
  (doseq [[source status]
          [["#inst \"2000-02-29\"" :accepted]
           ["#inst \"1900-02-29\"" :rejected]
           ["#inst \"2024-02-29T23:59:59.125+04:30\"" :accepted]
           ["#inst \"2024-02-29T23:59:59+24:00\"" :rejected]
           ["#inst \"2024-02-29T23:59:59.Z\"" :rejected]
           ["#uuid \"F81D4FAE-7DEC-11D0-A765-00A0C91E6BF6\"" :accepted]
           ["#uuid \"f81d4fae:7dec-11d0-a765-00a0c91e6bf6\"" :rejected]]]
    (is (= status (:status (execute 'sh03-read-source-unit (input source true)))) source)))

(deftest reader-abbreviations-retain-the-prefix-span-and-generated-child
  (let [result (execute 'sh03-read-source-unit (input "'sample" true))
        [wrapper child] (:form-tree result)
        origin (first (:generated-origin wrapper))]
    (is (= :accepted (:status result)))
    (is (= :quote (:reason origin)))
    (is (= (:surface-span wrapper) (:from origin)))
    (is (= (:form-id child) (:child-form-id origin)))))

(deftest sealed-text-invocations-retain-order-and-syntax-seeds
  (let [arguments (update (input "#text \"first\" #text \"second\"" false) 2 assoc
                          :extension-policy :uniform/sealed-pure-text-reader
                          :enabled-reader-tags [[116 101 120 116]])
        result (execute 'sh03-read-source-unit arguments)
        invocation-record (first (:reader-extension-invocation-records result))
        invocations (:invocations invocation-record)]
    (is (= :accepted (:status result)))
    (is (= 2 (:schema-version invocation-record)))
    (is (= ["form/0" "form/2"] (mapv :form-id invocations)))
    (is (= (mapv :input-seed invocations) (mapv :returned-seed invocations)))))

(deftest literal-evidence-preserves-source-order-and-deferment
  (let [result (execute 'sh03-read-source-unit (input "1/0 1/2 #inst \"2000-02-29\"" false))
        literal-records (:literal-decoding-records result)
        deferred (get-in result [:semantic-error-deferment-record :deferred-literal-records])]
    (is (= :accepted (:status result)))
    (is (= [:ratio :ratio :tagged-literal :string] (mapv :kind literal-records)))
    (is (= ["form/0"] (mapv :form-id deferred)))
    (is (= [:zero-denominator] (mapv :reason deferred)))))

(deftest checked-parser-state-preserves-rejection-order
  (doseq [[source reason]
          [["([)]" :mismatched-close-delimiter]
           ["{:key}" :odd-map-arity]
           ["(#uuid)" :reader-prefix-missing-form]
           ["#resource \"file\"" :reader-tag-not-enabled]
           ["#{[1 2] [1 2] (" :duplicate-set-entry]]]
    (let [result (execute 'sh03-read-source-unit (input source false))]
      (is (= :rejected (:status result)) source)
      (is (= reason (get-in result [:diagnostics 0 :reader-state :reason])) source))))

(deftest source-map-spans-follow-token-and-form-order
  (let [result (execute 'sh03-read-source-unit (input "(foo [bar])\r\nbaz" false))
        source-map (:reader-source-map result)]
    (is (= (mapv #(select-keys % [:token-id :span]) (:token-stream result))
           (:token-spans source-map)))
    (is (= (mapv #(select-keys % [:form-id :span :parent-form-id]) (:form-tree result))
           (:form-spans source-map)))
    (is (= (:top-level-form-ids result) (mapv :form-id (:top-level-parsed-records result))))))

(deftest reader-replay-matches-rejected-results-with-native-vector-views
  (let [arguments (input "([)]" false)
        result (execute 'sh03-read-source-unit arguments)
        verify #(execute 'sh03-verify-reader-result (conj arguments %))]
    (is (= :rejected (:status result)))
    (is (= :accepted (:status (verify result))))
    (is (= :rejected (:status (verify (assoc result :semantic-reader-template {:foreign (Object.)})))))))

(deftest semantic-artifact-projections-preserve-stored-values-and-versioned-records
  (let [entry {:value-id "value/1" :form-id "form/1" :kind :symbol
               :descriptor {:kind :symbol :raw [97] :name-codepoints [97]}
               :semantic-key {:kind :symbol :name-codepoints [97]}}
        invocation {:form-id "form/1" :payload-form-id "form/2" :raw [97] :other :omit}
        v1 {:schema-version 1 :invocations [invocation] :other :omit}
        v2 {:schema-version 2 :invocations [invocation] :other :keep}]
    (is (= (assoc-in entry [:descriptor :raw] nil)
           (execute 'sh03-semantic-value-identity [entry])))
    (is (= [v1 v2] (execute 'sh03-semantic-extension-records [[v1 v2] true])))
    (let [[first-record second-record] (execute 'sh03-semantic-extension-records [[v1 v2] false])]
      (is (= [(dissoc invocation :other)] (:invocations first-record)))
      (is (= v2 second-record)))))

(deftest integer-literals-preserve-native-and-arbitrary-representations
  (let [read-integer #(execute 'sh03-integer-value [(mapv int %)])]
    (doseq [[prefix radix native-width] [["" 10 18] ["0x" 16 15] ["0b" 2 62]]]
      (let [native-digits (apply str (repeat native-width "1"))
            arbitrary-digits (str native-digits "1")]
        (is (= (Long/parseLong native-digits (int radix))
               (read-integer (str prefix native-digits))))
        (is (= {:artifact :uniform/arbitrary-precision-integer
                :sign :negative
                :radix radix
                :digit-codepoints (mapv int arbitrary-digits)}
               (read-integer (str "-" prefix arbitrary-digits))))
        (is (= 0 (read-integer (str "-" prefix (apply str (repeat (inc native-width) "0"))))))))))

(deftest separator-split-retains-the-values-before-a-duplicate
  (let [split #(execute 'sh03-split-once [(mapv int %) (int \/)])]
    (is (= {:found false :left [49 50] :right []} (split "12")))
    (is (= {:found true :left [49] :right [50]} (split "1/2")))
    (is (= {:found :multiple :left [49] :right [50]} (split "1/2/3")))))

(deftest decimal-shapes-require-a-mantissa-and-complete-exponent
  (let [decimal-shape? #(execute 'sh03-decimal-shape? [(mapv int %)])]
    (doseq [text ["-1.05E+2" ".5" "1." "1e2"]]
      (is (true? (decimal-shape? text)) text))
    (doseq [text ["1" "." "1.2.3" "1e" "1e2E3"]]
      (is (false? (decimal-shape? text)) text))))

(deftest numeric-prefixes-and-leading-zeroes-preserve-digit-order
  (let [numeric-looking? #(execute 'sh03-numeric-looking? [(mapv int %)])
        trim #(execute 'sh03-trim-leading-zeroes [(mapv int %)])]
    (doseq [text ["0" ".5" "-1" "+.2"]]
      (is (true? (numeric-looking? text)) text))
    (doseq [text ["" "." "+" "-." "-.x"]]
      (is (false? (numeric-looking? text)) text))
    (is (= [] (trim "")))
    (is (= [48] (trim "000")))
    (is (= [49 48 50] (trim "000102")))))

(deftest trailing-zeroes-preserve-the-kept-digits-and-removed-count
  (let [trim #(execute 'sh03-trim-trailing-zeroes [(mapv int %)])
        normalize #(execute 'sh03-normalize-decimal-digits [(mapv int %)])]
    (is (= {:digits [] :removed 0} (trim "")))
    (is (= {:digits [48] :removed 2} (trim "000")))
    (is (= {:digits [49 48 50] :removed 2} (trim "10200")))
    (is (= {:digits [49 48 50] :removed 0} (trim "102")))
    (is (= [48] (normalize "")))
    (is (= [48] (execute 'sh03-normalize-decimal-digits [nil])))
    (is (= [49 48] (normalize "00010")))))

(deftest decimal-digit-extraction-preserves-arbitrary-precision
  (doseq [value [0 10 1010 Long/MAX_VALUE 1844674407370955161700N]]
    (is (= (mapv int (str value))
           (execute 'sh03-nonnegative-integer-decimal-digits [value])))))

(deftest decimal-powers-preserve-host-range-and-exact-adjustments
  (let [canonical #(execute 'sh03-canonical-decimal-power [%1 (mapv int %2)])
        adjust #(execute 'sh03-decimal-power-value [%1 (mapv int %2) %3])
        in-host-range? #(execute 'sh03-decimal-power-host-range-safe? [%])
        large-digits (apply str (repeat 19 "1"))
        deferred {:artifact :uniform/signed-decimal-power
                  :sign :negative
                  :digit-codepoints (mapv int large-digits)}]
    (is (= 0 (canonical -1 "000")))
    (is (= -12 (canonical -1 "00012")))
    (is (= deferred (canonical -1 large-digits)))
    (doseq [power [-2147483647 0 2147483647]]
      (is (true? (in-host-range? power))))
    (doseq [power [-2147483648 2147483648 deferred]]
      (is (false? (in-host-range? power))))
    (is (= 0 (adjust 1 "5" -5)))
    (is (= -3 (adjust -1 "5" 2)))
    (is (= 7 (adjust 1 "5" 2)))
    (is (= -3 (adjust 1 "5" -8)))))

(deftest decimal-digit-arithmetic-preserves-carry-borrow-and-order
  (let [digits #(mapv int %)
        operation #(execute %1 [(digits %2) (digits %3)])]
    (is (= (digits "100") (operation 'sh03-decimal-digits-add "99" "1")))
    (is (= (digits "99") (operation 'sh03-decimal-digits-subtract "100" "1")))
    (is (= (digits "0") (operation 'sh03-decimal-digits-subtract "100" "100")))
    (is (= -1 (operation 'sh03-decimal-digits-compare "0009" "10")))
    (is (= 0 (operation 'sh03-decimal-digits-compare "0009" "9")))))

(deftest ratio-normalization-preserves-exact-signed-and-deferred-values
  (let [semantic-key #(execute 'sh03-token-semantic-key [(first (:tokens (scan %)))])
        digits #(mapv int %)]
    (is (= {:kind :ratio :numerator -3 :denominator 4} (semantic-key "-6/8")))
    (is (= {:kind :ratio :numerator 0 :denominator 0} (semantic-key "0/0")))
    (is (= {:kind :ratio
            :numerator {:artifact :uniform/arbitrary-precision-integer
                        :sign :positive :radix 10 :digit-codepoints (digits "25000000000000000000")}
            :denominator 1}
           (semantic-key "125000000000000000000/5")))
    (is (= {:quotient (digits "184") :remainder (digits "17")}
           (execute 'sh03-decimal-digits-divmod [(digits "0012345") (digits "67")])))
    (is (= (digits "1584") (execute 'sh03-decimal-digits-multiply-small [(digits "99") 16])))
    (is (= {:kind :integer
            :value {:artifact :uniform/arbitrary-precision-integer
                    :sign :positive :radix 10 :digit-codepoints (digits "18446744073709551615")}}
           (semantic-key "0xffffffffffffffff")))))

(deftest decimal-descriptors-preserve-spelling-and-normalize-exact-value
  (let [descriptor #(get-in (scan %) [:tokens 0 :descriptor])
        ordinary (descriptor "-001.2300E+2")
        deferred (descriptor "1e2147483648")]
    (is (= (mapv int "-001") (:integer-spelling ordinary)))
    (is (= (mapv int "2300") (:fraction-spelling ordinary)))
    (is (= (mapv int "+2") (:exponent-spelling ordinary)))
    (is (= {:kind :decimal :sign -1 :coefficient [49 50 51] :decimal-power 0}
           (:semantic-key ordinary)))
    (is (= [:deferred :host-independent-decimal-range 2147483648]
           [(:semantic-validation deferred) (:reason deferred)
            (get-in deferred [:semantic-key :decimal-power])]))
    (is (= {:kind :decimal :sign 1 :coefficient [48] :decimal-power 0}
           (:semantic-key (descriptor "-0.000e-2300000000000000000"))))))

(deftest atom-classification-preserves-character-and-name-boundaries
  (doseq [[text escape codepoint] [["\\x" :scalar 120]
                                  ["\\newline" :named 10]
                                  ["\\u03bb" :unicode 955]
                                  ["\\o377" :octal 255]]]
    (let [descriptor (get-in (scan text) [:tokens 0 :descriptor])]
      (is (= [escape codepoint] ((juxt :escape-kind :codepoint) descriptor)) text)))
  (doseq [[text reason] [["\\ud800" :surrogate-character-literal]
                         ["\\u03bz" :invalid-unicode-character-escape]
                         ["\\o400" :octal-character-out-of-range]
                         ["\\o78" :invalid-octal-character-escape]
                         ["a/b/c" :malformed-symbol]
                         [":a/" :malformed-keyword]]]
    (is (= [:rejected reason] ((juxt :status :reason) (scan text))) text))
  (doseq [[text kind] [["/" :symbol] ["a/b" :symbol] [":/" :keyword] [":a/b" :keyword]]]
    (is (= kind (get-in (scan text) [:tokens 0 :kind])) text)))

(deftest string-escape-rejections-keep-the-failure-coordinate
  (is (= [34 92 10 13 9 8 12 955]
         (get-in (scan "\"\\\"\\\\\\n\\r\\t\\b\\f\\u03bb\"")
                 [:tokens 0 :descriptor :decoded-codepoints])))
  (doseq [[text reason] [["\"\\u12" :truncated-unicode-string-escape]
                         ["\"\\u03bz\"" :invalid-unicode-string-escape]
                         ["\"\\ud800\"" :surrogate-string-escape]]]
    (let [result (scan text)]
      (is (= [:rejected reason] ((juxt :status :reason) result)) text)
      (is (= 2 (get-in result [:span :byte-start])) text))))

(deftest reader-ids-format-exact-decimal-ordinals
  (doseq [index [0 9 10 101 9876543210 1844674407370955161700N]]
    (is (= (str "token/" index) (execute 'sh03-token-id [index])))
    (is (= (str "form/" index) (execute 'sh03-form-id [index])))))

(deftest token-value-index-keeps-the-last-reference-for-an-equal-id
  (is (= {} (execute 'sh03-semantic-value-token-index [[]])))
  (is (= {"token/1" {:artifact :uniform/semantic-value-reference
                     :schema-version 1 :value-id "value/2" :field :descriptor}}
         (execute 'sh03-semantic-value-token-index
                  [[{:token-id "token/1" :value-id "value/1"}
                    {:token-id "token/1" :value-id "value/2"}]]))))

(deftest checked-token-ranges-preserve-inclusive-endpoints
  (let [tokens (:tokens (scan "a b"))
        first-span (:span (first tokens))
        last-span (:span (last tokens))
        eof (execute 'sh03-end-of-token-stream-span [tokens])]
    (is (= 2 (execute 'sh03-skip-trivia [tokens 1])))
    (is (= 3 (execute 'sh03-skip-trivia [tokens 3])))
    (is (= {:encoding :utf-8 :bytes [97 32 98] :unicode-scalars [97 32 98]}
           (execute 'sh03-token-range-raw [tokens 0 2])))
    (is (= {:start (:start first-span) :end (:end last-span) :byte-start 0 :byte-end 3}
           (execute 'sh03-token-range-span [tokens 0 2])))
    (is (= [0 3 0 3] ((juxt :byte-start :byte-end :scalar-start :scalar-end)
                       (execute 'sh03-token-range-source-slice [tokens 0 2]))))
    (is (= [(:end last-span) (:end last-span) 3 3]
           ((juxt :start :end :byte-start :byte-end) eof)))
    (is (= [0 0] ((juxt :byte-start :byte-end)
                   (execute 'sh03-end-of-token-stream-span [[]]))))))

(deftest scanner-reuses-one-spelling-per-raw-token
  (let [pieces ["(" "foo" " " ":ns/key" " " "\"\u03bb\uD83D\uDE42\\n\"" " "
                "\\newline" " " "0x10" " " "2/3" " " "-1.5" " " "true" " " "nil"
                ")" "\r\n" ";tail" "\n"]
        kinds [:list-open :symbol :whitespace :keyword :whitespace :string :whitespace
               :character :whitespace :integer :whitespace :ratio :whitespace :decimal
               :whitespace :boolean :whitespace :nil :close :whitespace :comment :whitespace]
        text (apply str pieces) calls (atom {})
        result (observe calls #(scan text)) tokens (:tokens result)
        reference ((var-get (ns-resolve 'uniform.self-hosting.sh03-compact-character-storage-test
                                        'reference-decoded)) text)
        characters (:characters reference)]
    (is (= :accepted (:status result)))
    (is (= kinds (mapv :kind tokens)))
    (is (= (count pieces) (count tokens) (get @calls 'sh03-range-raw-spelling)))
    (is (= (count tokens) (get @calls 'sh03-character-range-codepoints)))
    (loop [index 0 scalar 0 byte 0]
      (when (< index (count pieces))
        (let [piece (pieces index) token (tokens index)
              points (vec (.toArray (.codePoints ^String piece)))
              end (+ scalar (count points)) raw (:raw token)
              first-span (:span (characters scalar))
              last-span (:span (characters (dec end)))]
          (is (= {:encoding :utf-8 :bytes (utf8-bytes piece) :unicode-scalars points} raw))
          (is (= {:start (:start first-span) :end (:end last-span)
                  :byte-start byte :byte-end (+ byte (count (utf8-bytes piece)))} (:span token)))
          (is (= [scalar end] ((juxt :scalar-start :scalar-end) token)))
          (when (contains? (:descriptor token) :raw)
            (is (= raw (get-in token [:descriptor :raw]))))
          (recur (inc index) end (+ byte (count (utf8-bytes piece)))))))
    (is (= [955 128578 10] (get-in tokens [5 :descriptor :decoded-codepoints])))
    (is (= 10 (get-in tokens [7 :descriptor :codepoint])))
    (is (= 16 (get-in tokens [9 :descriptor :value])))
    (is (true? (get-in tokens [15 :descriptor :value])))
    (is (nil? (get-in tokens [17 :descriptor :value])))))

(deftest existing-token-constructor-signature-and-extra-fields-remain-compatible
  (let [args (input "word" false)
        chars (:characters (execute 'sh03-decode-source-bytes (subvec args 0 2)))
        descriptor {:kind :symbol :name-codepoints [119 111 114 100]}
        token (execute 'sh03-make-token [chars 3 :symbol 0 4 descriptor {:custom :retained}])]
    (is (= '[characters index kind start end descriptor extra]
           (get-in @(owner 'current-plan) [:functions 'sh03-make-token :params])))
    (is (= ["token/3" 3 :symbol :retained descriptor]
           ((juxt :token-id :index :kind :custom :descriptor) token)))
    (is (= (utf8-bytes "word") (get-in token [:raw :bytes])))))

(deftest scanner-preserves-numeric-and-malformed-input-diagnostics
  (doseq [[text rule reason] [["12abc" "C2-NUMERIC" :malformed-numeric]
                             [":a/b/c" "C2-IDENTIFIER" :malformed-keyword]
                             ["\"bad\\q\"" "C2-STRING" :invalid-string-escape]
                             ["\"unfinished" "C2-STRING" :unclosed-string]]]
    (testing text
      (let [result (scan text)]
        (is (= [:rejected rule reason] ((juxt :status :rule :reason) result)))
        (is (map? (:span result)))
        (is (vector? (get-in result [:raw :bytes])))
        (when (contains? #{"12abc" ":a/b/c"} text)
          (let [size (count text)]
            (is (= {:encoding :utf-8 :bytes (utf8-bytes text)
                    :unicode-scalars (vec (.toArray (.codePoints ^String text)))} (:raw result)))
            (is (= {:start {:line 1 :column 1 :column-unit :unicode-scalar :char 0 :byte 0}
                    :end {:line 1 :column (inc size) :column-unit :unicode-scalar :char size :byte size}
                    :byte-start 0 :byte-end size} (:span result)))
            (is (= (when (= text "12abc") "STAGE1READER007")
                   (:engine result))))))))
  (doseq [[text kind] [["42" :integer] ["-3" :integer] ["0b10" :integer]
                       ["2/3" :ratio] [".5" :decimal] ["1e2" :decimal]
                       ["+" :symbol] ["-" :symbol] ["." :symbol]
                       ["\"\\u03bb\"" :string] ["\\u03bb" :character]]]
    (is (= [:accepted kind]
           ((juxt :status #(get-in % [:tokens 0 :kind])) (scan text))))))

(deftest spelling-reuse-keeps-fresh-replay-and-rejects-tampering
  (doseq [trivia? [false true]]
    (let [args (input "(foo :key \"\u03bb\uD83D\uDE42\")\r\n" trivia?)
          calls (atom {})
          result (observe calls #(execute 'sh03-read-source-unit args))
          report (observe calls #(execute 'sh03-verify-reader-result (conj args result)))
          phases '[sh03-decode-source-bytes sh03-scan-tokens sh03-parse-tokens
                   sh03-construct-parsed-source-unit]]
      (is (= :accepted (:status result) (:status report)))
      (is (true? (:verified? report)))
      (is (= (zipmap phases (repeat 2)) (select-keys @calls phases)))
      (doseq [path [[:token-stream 0 :raw :byte-end]
                    [:token-stream 0 :span :byte-start]
                    [:semantic-value-table 0 :descriptor :name-codepoints]
                    [:digest-requests 1 :preimage :logical-source-id]]]
        (let [bad (assoc-in result path :substituted)
              rejected (execute 'sh03-verify-reader-result (conj args bad))]
          (is (= :rejected (:status rejected)))
          (is (false? (:verified? rejected)))
          (is (= ["C2-HASH"] (mapv :id (:diagnostics rejected))))
          (is (= [:reader-result-replay-mismatch]
                 (mapv #(get-in % [:reader-state :reason]) (:diagnostics rejected)))))))))
