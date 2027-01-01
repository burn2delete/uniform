(ns uniform.self-hosting.sh03-unmetered-reader-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]))

(def ^:private source-path "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
(def ^:private current-plan
  (delay
    (bootstrap/p15-s23-stage2-compiler-artifact-plan
     (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))
     source-path (slurp source-path))))

(defn- execute [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh03-unmetered-current-source-test :compiler-artifact-plan? true}
   @current-plan function arguments))

(defn- input
  ([text] (input text "src/unmetered.uform" "/declared/unmetered.uform"))
  ([text retain-trivia] (assoc-in (input text) [2 :retain-trivia] retain-trivia))
  ([text logical path]
   (let [bytes (.getBytes ^String text java.nio.charset.StandardCharsets/UTF_8)]
     [{:artifact :uniform/sh03-source-unit :schema-version 1
       :project-root-id (str "sha256:" (apply str (repeat 64 "0")))
       :logical-source-id logical
       :source-content-hash (str "sha256:" (bootstrap/sha256-bytes-hex bytes))
       :source-byte-count (alength bytes) :encoding :utf-8
       :actual-path-provenance {:path path :extension ".uform" :source-kind :uniform}}
      (mapv #(bit-and 255 %) bytes)
      {:artifact :uniform/sh03-reader-policy :schema-version 1
       :retain-trivia true :enabled-reader-tags [[105 110 115 116] [117 117 105 100]]}])))

(deftest envelope-selection-comes-from-the-host-invocation
  (let [path "src/invocation-context.uform"
        bytes (.getBytes "[1]" java.nio.charset.StandardCharsets/UTF_8)
        project (bootstrap/reader-project-context-for-source path)
        relative bootstrap/sh03-reader-source-relative-path
        explicit {:reader-source-path relative
                  :authenticated-envelope-options {:source :development-current}}
        selected (bootstrap/sh03-reader-resolved-result!
                  path bytes project bootstrap/standard-reader-options relative)
        absolute (.getCanonicalPath (java.io.File. relative))
        selected-absolute (bootstrap/sh03-reader-resolved-result!
                           path bytes project bootstrap/standard-reader-options absolute)
        owner-bytes (java.nio.file.Files/readAllBytes (.toPath (io/file absolute)))
        owner-hash (str "sha256:" (bootstrap/sha256-bytes-hex owner-bytes))
        default (try
                  (bootstrap/sh03-reader-resolved-result!
                   path bytes project bootstrap/standard-reader-options)
                  (catch clojure.lang.ExceptionInfo error (ex-data error)))
        options (deref (ns-resolve 'uniform.bootstrap 'sh03-reader-authenticated-envelope-options))
        failure (fn [context]
                  (try (options path context) nil
                       (catch clojure.lang.ExceptionInfo error (ex-data error))))]
    (is (= (assoc explicit :reader-source-path absolute) (:invocation-context selected)))
    (is (= (assoc explicit :reader-source-path absolute) (:invocation-context selected-absolute)))
    (is (= absolute (get-in selected [:plan-binding :source-path])
                    (get-in selected-absolute [:plan-binding :source-path])))
    (is (= {:source :development-current}
           (options path (assoc explicit :reader-source-path absolute))))
    ;; A default request uses the historical pin, including when a current
    ;; invocation has just populated a cache. The two source cohorts diverged
    ;; after 905391042. Never fall back from the pin to development-current.
    (is (= owner-hash (get-in selected [:plan-binding :source-content-hash])))
    (if (= bootstrap/sh03-reader-expected-source-content-hash owner-hash)
      (do (is (nil? (:invocation-context default)))
          (is (= owner-hash (get-in default [:plan-binding :source-content-hash])))
          (is (= bootstrap/sh03-reader-expected-plan-semantic-hash
                 (get-in default [:plan-binding :plan-semantic-hash]))))
      (do (is (= "C2-HASH" (:id default)))
          (is (= [(if (= bootstrap/sh03-reader-expected-source-byte-count (alength owner-bytes))
                    :pinned-sh03-reader-source-identity
                    :exact-regular-pinned-sh03-reader-source)]
                 (:missing-fields default)))
          (is (= (alength owner-bytes) (get-in default [:facts :observed-source-byte-count])))
          (is (nil? (:plan-binding default)))))
    (is (= {:source :development-current} (options path explicit)))
    (is (nil? (options path nil)))
    (doseq [invalid [{:artifact :uniform/sh03-current-source-reader-plan-binding}
                     (assoc explicit :extra true)
                     (assoc explicit :reader-source-path "/other/reader.uform")
                     (assoc explicit :authenticated-envelope-options {})
                     (assoc explicit :authenticated-envelope-options {:source :unknown})]]
      (is (= "C2-HASH" (:id (failure invalid)))))
    (let [calls (atom 0)
          foreign (proxy [java.util.HashMap] []
                    (entrySet [] (swap! calls inc) (throw (ex-info "foreign" {}))))]
      (is (= "C2-HASH" (:id (failure foreign))))
      (is (zero? @calls)))))

(deftest public-current-reader-reaches-the-real-envelope-verifier
  (let [path "src/public-current-context.uform"
        text "(ns reader.current (:profile :core) (:target :jvm) (:effects #{}) (:capabilities #{})) (defn value [] 1)"
        reader (.getCanonicalPath (java.io.File. bootstrap/sh03-reader-source-relative-path))
        project (bootstrap/reader-project-context-for-source path)
        before (slurp reader :encoding "UTF-8")
        invocation {:reader-source-path reader
                    :authenticated-envelope-options {:source :development-current}}
        artifact (bootstrap/compiler-c2-reader-source-artifact path text project nil nil reader)
        envelope (get-in artifact [:uniform-reader-boundary :authenticated-envelope])
        authority (var-get (ns-resolve 'uniform.bootstrap 'sh03-reader-internal-product-authority))
        verifier (var-get (ns-resolve 'uniform.bootstrap 'sh03-c3-precomputed-c2-verify!))
        failure (fn [f] (try (f) nil (catch clojure.lang.ExceptionInfo error (ex-data error))))]
    (is (= :uniform/stage0-c2-reader-document-artifact (:kind artifact)))
    (is (= 2 (get-in envelope [:sealed-artifact :schema-version])))
    (is (= :development-unadmitted (get-in envelope [:source-rule :admission-status])))
    (is (= artifact (verifier authority path artifact invocation)))
    (is (map? (failure #(verifier authority path artifact))))
    (is (map? (failure #(verifier authority path artifact
                                 (assoc invocation :authenticated-envelope-options {})))))
    (is (map? (failure #(verifier authority path artifact
                                 (assoc invocation :reader-source-path "other/reader.uform")))))
    (is (map? (failure #(verifier authority path
                                 (assoc-in artifact [:uniform-reader-boundary :authenticated-envelope
                                                     :semantic-envelope-id] "sha256:changed")
                                 invocation))))
    (is (map? (failure #(bootstrap/compiler-c2-reader-source-artifact path text project))))
    ;; The selected source really changes between production and verification.
    ;; This isolated-test worktree's original bytes are restored even on error.
    (try
      (spit reader (str before "\n; invocation source changed\n") :encoding "UTF-8")
      (is (map? (failure #(verifier authority path artifact invocation))))
      (finally (spit reader before :encoding "UTF-8")))
    (is (= before (slurp reader :encoding "UTF-8")))
    (is (= artifact (verifier authority path artifact invocation)))))

(deftest unmetered-reader-preserves-products-and-fresh-tamper-rejection
  (let [arguments (input "; comment\n[1 :a \"\u00e9\ud83d\ude00\" 2/3] ^:private x")
        result (execute 'sh03-read-source-unit arguments)]
    (is (= :accepted (:status result)))
    (is (= {} (:bounds result)))
    (is (not (contains? (:semantic-reader-template result) :semantic-work-units)))
    (is (= 6 (count (:digest-requests result))))
    (is (= :accepted (:status (execute 'sh03-verify-reader-result (conj arguments result)))))
    (doseq [changed [(assoc result :bounds {:work-allowance 1})
                     (assoc-in result [:token-stream 0 :kind] :fabricated)
                     (assoc-in result [:source-unit :bytes-hash]
                               (str "sha256:" (apply str (repeat 64 "f"))))]]
      (is (= :rejected (:status (execute 'sh03-verify-reader-result
                                         (conj arguments changed))))))))

(deftest current-sh03-adapter-keeps-conditional-occurrence-identity-and-raw-slices
  (let [path "src/reader-conditionals-adapter.uform"
        text "#?(:jvm [1 2] :default []) #?@(:jvm [3 4]) {:k 0 #?@(:jvm [5 6])} #{#?(:jvm :x) #?(:jvm :x)} #{[#?(:jvm :x) #?(:jvm :x)]} #?(:jvm \"café🙂\" :default \"x\")"
        reader (.getCanonicalPath (io/file source-path))
        products (bootstrap/c2-reader-products
                  path text bootstrap/standard-reader-options
                  (bootstrap/reader-project-context-for-source path) reader)
        tree (:form-tree products)
        by-id (into {} (map (juxt :form-id identity)) tree)
        roots (mapv by-id (:root-form-ids products))
        source-id (get-in products [:source-unit :source-id])
        [conditional splice pending-map pending-set nested-set unicode-conditional] roots
        conditional-arguments (by-id (first (:children conditional)))
        conditional-argument-nodes (mapv by-id (:children conditional-arguments))
        expected-slices ["#?(:jvm [1 2] :default [])"
                         "#?@(:jvm [3 4])"
                         "{:k 0 #?@(:jvm [5 6])}"
                         "#{#?(:jvm :x) #?(:jvm :x)}"
                         "#{[#?(:jvm :x) #?(:jvm :x)]}"
                         "#?(:jvm \"café🙂\" :default \"x\")"]]
    (is (= [:reader-conditional :reader-splice :map :set :set :reader-conditional]
           (mapv :kind roots)))
    (is (= :form-0 (:form-id conditional)))
    (is (= :list (:kind (by-id (first (:children conditional))))))
    (is (= 4 (count (:children conditional-arguments))))
    (is (= [:keyword :vector :keyword :vector]
           (mapv :kind conditional-argument-nodes)))
    (is (= 4 (count (set (map :form-id conditional-argument-nodes)))))
    (is (= [:reader-conditional :reader-splice]
           (mapv :kind [conditional splice])))
    (is (= 3 (count (:children pending-map))))
    (is (= 2 (count (:children pending-set))))
    (is (= 1 (count (:children nested-set))))
    (is (= :reader-conditional (:kind unicode-conditional)))
    (doseq [[node expected] (map vector roots expected-slices)]
      (let [start (get-in node [:span :start :char])
            end (get-in node [:span :end :char])]
        (is (= expected (:raw node)))
        (is (= expected (subs text start end)))
        (is (= (:byte-start (:span node))
               (bootstrap/utf8-byte-count (subs text 0 start))))
        (is (= (:byte-end (:span node))
               (bootstrap/utf8-byte-count (subs text 0 end))))
        (is (= source-id (get-in node [:span :file])))))
    (doseq [id (mapcat :children roots)]
      (is (= id (:form-id (by-id id))))
      (is (= source-id (get-in by-id [id :span :file]))))))

(deftest current-sh03-defers-raw-namespace-dispatch-shapes
  (let [text (str "(ns #?(:jvm reader.example.raw-namespace\n"
                  "       :default reader.example.other)\n"
                  "  (:profile :meta) (:target :jvm)\n"
                  "  #?(:jvm (:requires [reader.example.jvm :as api])\n"
                  "     :default (:requires [reader.example.portable :as api]))\n"
                  "  #?@(:jvm [(:imports [java.time.Instant])] :default [])\n"
                  "  (:exports #?(:jvm [main] :default [fallback]))\n"
                  "  (:effects #?(:jvm #{} :default #{}))\n"
                  "  (:capabilities #?(:jvm #{:io/stdout} :default #{}))\n"
                  "  (:safety :safe))")
        result (execute 'sh03-read-source-unit (input text))
        raw-dispatch-kinds
        (->> (:form-tree result)
             (map :kind)
             (filter #{:reader-conditional :reader-splice})
             vec)
        malformed-text
        (str "(ns reader.example.raw-namespace (:profile :meta) (:target :jvm)\n"
             "  #?(:jvm (:requires [reader.example.jvm])\n"
             "     :default (:requires [reader.example.inactive)))")
        malformed (execute 'sh03-read-source-unit (input malformed-text))]
    (is (= :accepted (:status result)))
    (is (= 5 (count (filter #{:reader-conditional} raw-dispatch-kinds))))
    (is (= 1 (count (filter #{:reader-splice} raw-dispatch-kinds))))
    ;; Raw validation still parses every branch before target selection.
    (is (= :rejected (:status malformed)))
    (is (= "C2-DELIMITER" (get-in malformed [:diagnostics 0 :id])))))

(deftest selected-current-c2-view-retains-sparse-source-ids-and-authenticated-raw-artifact
  (let [path "src/reader-conditionals-selected-view.uform"
        text (str "(ns reader.conditionals.selected (:profile :core) (:target :jvm) "
                  "(:effects #{}) (:capabilities #{})) "
                  "#?(:jvm (def selected :jvm) :default (def selected :default))")
        reader bootstrap/sh03-reader-source-relative-path
        project (bootstrap/reader-project-context-for-source path)
        invocation {:reader-source-path reader
                    :authenticated-envelope-options {:source :development-current}}
        descriptor {:schema-version 1 :registry "uniform.platforms/1"
                    :target :jvm :platforms {:jvm "21.0"} :locked? false}
        artifact (bootstrap/compiler-c2-reader-source-artifact
                  path text project nil nil reader)
        active (bootstrap/active-c2-reader-view path text artifact descriptor)
        raw-by-id (into {} (map (juxt :form-id identity) (:form-tree artifact)))
        raw-ids (set (map :form-id (:form-tree artifact)))
        selected-products (:selected-products active)
        selected-ids (set (map :form-id (:form-tree selected-products)))
        decision (first (get-in active [:reader-selection :decisions]))
        selected-branch (:branch-id decision)
        conditional (first (filter #(= :reader-conditional (:kind %))
                                   (:form-tree artifact)))
        branch-pair-ids (:children (raw-by-id (first (:children conditional))))
        unselected-branch (last branch-pair-ids)
        selected-selector (:selector-id decision)
        authority (var-get (ns-resolve 'uniform.bootstrap 'sh03-reader-internal-product-authority))
        verifier (var-get (ns-resolve 'uniform.bootstrap 'sh03-c3-precomputed-c2-verify!))]
    (is (= :uniform/stage0-c2-reader-active-view (:kind active)))
    (is (= artifact (:full-c2-artifact active)))
    (is (= '(def selected :jvm) (last (:parsed-semantic-values active))))
    (is (some? selected-branch))
    (is (contains? selected-ids selected-branch))
    (is (not= (mapv :form-id (:form-tree selected-products))
              (mapv #(keyword (str "form-" %))
                    (range (count (:form-tree selected-products))))))
    (is (every? raw-ids selected-ids))
    (is (not (contains? selected-ids unselected-branch)))
    (is (not (contains? selected-ids selected-selector)))
    (is (= artifact (verifier authority path artifact invocation)))))

(deftest selected-c2-integrity-replay-checks-records-without-changing-receipt
  (let [path "src/reader-conditionals-integrity.uform"
        text (str "(ns reader.conditionals.integrity (:profile :core) "
                  "(:target :jvm) (:effects #{}) (:capabilities #{})) "
                  "#?(:jvm (def selected :jvm) :default (def selected :default))")
        descriptor {:schema-version 1 :registry "uniform.platforms/1"
                    :target :jvm :platforms {:jvm "21.0"} :locked? false}
        with-receipts (requiring-resolve
                       'uniform.reader.conditionals/with-receipts)
        receipt-for (requiring-resolve
                     'uniform.reader.conditionals/receipt-for)
        integrity-report bootstrap/c3-c2-reader-integrity-report]
    (with-receipts
      #(let [active (bootstrap/active-c2-reader-view
                     path text
                     (bootstrap/compiler-c2-reader-source-artifact
                      path text (bootstrap/reader-project-context-for-source path)
                      nil nil bootstrap/sh03-reader-source-relative-path)
                     descriptor)
             receipt-before (receipt-for path text)
             good-report (integrity-report active)
             receipt-after (receipt-for path text)
             tampered (update active :parsed-records conj
                              {:form-id :unselected-tamper
                               :form '(def selected :forged)})
             tampered-report (integrity-report tampered)]
         (is (true? (:authentic? good-report)))
         (is (true? (:reader-selection-authentic? good-report)))
         (is (= receipt-before receipt-after))
         (is (false? (:authentic? tampered-report)))
         (is (false? (:reader-selection-authentic? tampered-report)))
         (is (= receipt-before (receipt-for path text)))))))

(deftest unmetered-reader-accepts-long-logical-and-provenance-paths
  (let [logical (str (apply str (repeat 2048 "a")) ".uform")
        path (str "/" (apply str (repeat 4097 "p")) ".uform")
        result (execute 'sh03-read-source-unit (input "[1]" logical path))]
    (is (= :accepted (:status result)))
    (is (= path (get-in result [:actual-path-provenance :path])))
    (is (= logical (get-in result [:source-unit :logical-source-id])))))

(deftest numeric-normalization-is-not-deferred-by-spelling-cost
  (let [spelling (apply str (repeat 257 "9"))
        result (execute 'sh03-read-source-unit (input spelling))
        descriptors (map :descriptor (:semantic-value-table result))]
    (is (= :accepted (:status result)))
    (is (= [:integer] (mapv :kind descriptors)))
    (is (not-any? #(= :reader-semantic-work-boundary (:normalization-reason %))
                  descriptors))
    (is (empty? (get-in result [:semantic-error-deferment-record :deferred-literal-records])))))

(deftest grammar-encoding-and-byte-identity-checks-remain
  (doseq [[text rule] [["[1)" "C2-DELIMITER"] ["{:a}" "C2-MAP"]
                      ["#{1 1}" "C2-SET"] ["1e+" "C2-NUMERIC"]
                      ["^1 x" "C2-METADATA"] ["#unknown 1" "C2-EXTENSION"]]]
    (testing text
      (let [result (execute 'sh03-read-source-unit (input text))]
        (is (= :rejected (:status result)))
        (is (= rule (get-in result [:diagnostics 0 :id]))))))
  (let [[unit _ policy] (input "a")
        malformed (execute 'sh03-read-source-unit [unit [128] policy])
        wrong-count (execute 'sh03-read-source-unit [(assoc unit :source-byte-count 2) [97] policy])]
    (is (= :rejected (:status malformed)))
    (is (= "C2-ENCODING" (get-in malformed [:diagnostics 0 :id])))
    (is (= :rejected (:status wrong-count)))))

(deftest source-file-snapshot-has-no-four-megabyte-project-quota
  (let [path (java.nio.file.Files/createTempFile
              "reader-unmetered-source-" ".uform"
              (make-array java.nio.file.attribute.FileAttribute 0))
        bytes (byte-array 4194305)]
    (try
      (java.nio.file.Files/write path bytes (make-array java.nio.file.OpenOption 0))
      (is (java.util.Arrays/equals
           bytes (bootstrap/sh03-reader-read-target-source-bytes! (str path))))
      (finally (java.nio.file.Files/deleteIfExists path)))))
