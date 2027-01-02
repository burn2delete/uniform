

(defn- stage1-reader-extract-table
  [source-path text]
  (let [forms (mapv :form (read-source-form-records-host-oracle source-path text))
        table-form (first (filter #(and (seq? %)
                                        (= 'def (first %))
                                        (= 'stage1-reader-table (second %)))
                                  forms))]
    (when-not (and table-form (= 3 (count table-form)) (map? (nth table-form 2)))
      (stage1-reader-fail! "STAGE1READER006" source-path table-form
                           {:missing-fields [:stage1-reader-table]}))
    (nth table-form 2)))

(defn stage1-reader-table-form
  [source-path]
  (stage1-reader-extract-table
   source-path (slurp (stage1-reader-owned-source-file source-path))))

(defn stage1-reader-validate-table!
  [source-path table]
  (let [diagnostics (:diagnostics table)
        missing (remove #(contains? diagnostics %)
                        [:unexpected-close :unclosed-form :unclosed-string
                         :unsupported-dispatch :odd-map :missing-table
                         :conditional-pairs :conditional-argument])]
    (when-not (= :uniform-reader-table-v1 (:engine table))
      (stage1-reader-fail! "STAGE1READER006" source-path table
                           {:missing-fields [:engine]}))
    (doseq [field [:line-comment :string-delimiter :whitespace :delimiters
                   :dispatch :literal-kinds :diagnostics
                   :accepted-fixture :rejected-fixtures]]
      (when-not (contains? table field)
        (stage1-reader-fail! "STAGE1READER006" source-path table
                             {:missing-fields [field]})))
    (when (seq missing)
      (stage1-reader-fail! "STAGE1READER006" source-path diagnostics
                           {:missing-fields (vec missing)})))
  :complete)

(defn stage1-reader-location
  [source-text line-starts idx]
  (let [index *ordered-ascii-locations*
        lines (when index @(:lines index))]
    (if (and lines (identical? source-text (:text index))
             (identical? line-starts (first lines))
             (int? idx) (<= 0 idx (count source-text))
             (identical? standard-indexed-location source-span/indexed-source-location)
             (identical? standard-byte-count utf8-byte-count)
             (identical? standard-span-byte-count source-span/utf8-byte-count))
      (let [found (java.util.Arrays/binarySearch ^ints (second lines) (int idx))
            line (if (neg? found) (- -2 found) found)]
        {:line (inc line) :column (inc (- idx (line-starts line)))
         :column-unit :unicode-scalar :char idx :byte idx})
      (uniform.source-span/indexed-source-location #'utf8-byte-count source-text line-starts idx))))

(defn stage1-reader-span
  [source-path source-text line-starts start end]
  (uniform.source-span/indexed-source-span #'stage1-reader-location source-path source-text line-starts start end))

(defn stage1-reader-table
  []
  (let [table (stage1-reader-table-form stage1-reader-source-path)]
    (stage1-reader-validate-table! stage1-reader-source-path table)
    table))

(defn stage1-reader-token-kind
  [token]
  (uniform.reader/classify-compatibility-token #'str/starts-with? token))

(defn stage1-reader-malformed-numeric!
  [source-path raw span token-id cause]
  (uniform.reader/reject-compatibility-numeric! #'stage1-reader-fail! source-path raw span token-id cause))

(defn stage1-reader-decode-atom
  [source-path kind raw span token-id]
  (uniform.reader/decode-compatibility-atom
   {:starts-with-var #'str/starts-with? :split-var #'str/split
    :malformed-numeric-var #'stage1-reader-malformed-numeric!}
   source-path kind raw span token-id))

(defn stage1-reader-decode-string
  [source-path raw span token-id]
  (uniform.reader/decode-compatibility-string
   #'clojure.core/read-string #'stage1-reader-fail! source-path raw span token-id))

(defn stage1-reader-decode-character
  [source-path raw span token-id]
  (uniform.reader/decode-compatibility-character
   #'clojure.core/read-string #'stage1-reader-fail! source-path raw span token-id))
