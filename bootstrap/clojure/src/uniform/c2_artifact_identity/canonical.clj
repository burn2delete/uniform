(ns uniform.c2-artifact-identity.canonical)

(defn- fast-append-string!
  [^StringBuilder sb ^String s]
  (.append sb \")
  (let [n (.length s)]
    (loop [i 0]
      (when (< i n)
        (let [ch (.charAt s i)]
          (case ch
            \newline (.append sb "\\n")
            \tab (.append sb "\\t")
            \return (.append sb "\\r")
            \" (.append sb "\\\"")
            \\ (.append sb "\\\\")
            \formfeed (.append sb "\\f")
            \backspace (.append sb "\\b")
            (.append sb ch)))
        (recur (inc i)))))
  (.append sb \"))

(defn- fast-pr-to-sb!
  [^StringBuilder sb value]
  (let [c (class value)]
    (cond
      (nil? value) (.append sb "nil")
      (identical? clojure.lang.Keyword c) (.append sb (.toString ^clojure.lang.Keyword value))
      (identical? String c) (fast-append-string! sb ^String value)
      (identical? Boolean c) (.append sb (if value "true" "false"))
      (or (identical? Long c) (identical? Integer c) (identical? Short c) (identical? Byte c))
      (.append sb (.toString value))
      (and (identical? clojure.lang.Symbol c)
           (nil? (.meta ^clojure.lang.IObj value)))
      (.append sb (.toString ^clojure.lang.Symbol value))
      (and (identical? clojure.lang.PersistentVector c)
           (nil? (.meta ^clojure.lang.IObj value)))
      (let [v ^clojure.lang.PersistentVector value
            n (.count v)]
        (.append sb \[)
        (loop [i 0]
          (when (< i n)
            (when (pos? i) (.append sb \space))
            (fast-pr-to-sb! sb (.nth v i))
            (recur (inc i))))
        (.append sb \]))
      :else (.append sb (pr-str value)))))

(def ^:private original-pr-str-root (.getRawRoot #'clojure.core/pr-str))
(def ^:private original-pr-root (.getRawRoot #'clojure.core/pr))

(defn- fast-printing-allowed? []
  (and (identical? (.getRawRoot #'clojure.core/pr-str) original-pr-str-root)
       (nil? (.getThreadBinding #'clojure.core/pr-str))
       (identical? (.getRawRoot #'clojure.core/pr) original-pr-root)
       (nil? (.getThreadBinding #'clojure.core/pr))))

(defn- fast-pr-str
  [value]
  (if (or (not (fast-printing-allowed?))
          (not *print-readably*) *print-dup* (some? *print-length*) (some? *print-level*))
    (pr-str value)
    (let [sb (StringBuilder. 64)]
      (fast-pr-to-sb! sb value)
      (.toString sb))))

(defn- compare-projected-entry-prefixes
  [[^String left left-entry] [^String right right-entry]]
  (if (or (.startsWith left right) (.startsWith right left))
    (compare (fast-pr-str left-entry) (fast-pr-str right-entry))
    (compare left right)))

(defn reader-canonical-value [canonical-value value]
  (cond
    (map? value)
    (if (fast-printing-allowed?)
      (let [decorated (mapv (fn [[key item]]
                              (let [ck (canonical-value key)
                                    cv (canonical-value item)
                                    kstr (if (identical? clojure.lang.Keyword (class ck))
                                           (.toString ^clojure.lang.Keyword ck)
                                           (fast-pr-str ck))]
                                [(str "[" kstr " ") [ck cv]]))
                            value)]
        [:map (mapv peek (sort compare-projected-entry-prefixes decorated))])
      (let [decorated (mapv (fn [[key item]]
                              (let [entry [(canonical-value key) (canonical-value item)]]
                                (clojure.lang.MapEntry/create (pr-str entry) entry)))
                            value)]
        [:map (->> decorated (sort-by key) (mapv val))]))

    (set? value)
    (let [decorated (mapv (fn [item]
                            (let [entry (canonical-value item)]
                              (clojure.lang.MapEntry/create (fast-pr-str entry) entry)))
                          value)]
      [:set (mapv val (sort-by key decorated))])

    (vector? value) [:vector (mapv canonical-value value)]
    (seq? value) [:list (mapv canonical-value value)]
    :else value))

(defn reader-canonical-hash [sha256-hex canonical-value value]
  (str "sha256:"
       (sha256-hex
        (binding [*print-length* nil *print-level* nil *print-meta* true]
          (fast-pr-str (canonical-value value))))))

(defn- canonical-value [value]
  (reader-canonical-value canonical-value value))

(defn- compare-entry-prefixes [[^String left left-value] [^String right right-value]]
  (if (or (.startsWith left right) (.startsWith right left))
    (compare (str left (fast-pr-str (canonical-value left-value)) "]")
             (str right (fast-pr-str (canonical-value right-value)) "]"))
    (compare left right)))

(defn- write-separated! [^java.io.Writer writer items write-item!]
  (loop [remaining (seq items)]
    (when remaining
      (write-item! (first remaining))
      (when-let [tail (next remaining)]
        (.write writer " ")
        (recur tail)))))

(defn- write-canonical! [^java.io.Writer writer value]
  (cond
    (map? value)
    (let [entries (mapv (fn [[key item]]
                          (let [ck (canonical-value key)
                                kstr (if (identical? clojure.lang.Keyword (class ck))
                                       (.toString ^clojure.lang.Keyword ck)
                                       (fast-pr-str ck))
                                prefix (str "[" kstr " ")]
                            [prefix item]))
                        value)]
      (.write writer "[:map [")
      (write-separated! writer (sort compare-entry-prefixes entries)
                        (fn [[^String prefix item]]
                          (.write writer prefix)
                          (write-canonical! writer item)
                          (.write writer "]")))
      (.write writer "]]"))

    (set? value)
    (do
      (.write writer "[:set [")
      (write-separated! writer (sort (map #(fast-pr-str (canonical-value %)) value))
                        (fn [^String item] (.write writer item)))
      (.write writer "]]"))

    (or (vector? value) (seq? value))
    (do
      (.write writer (if (vector? value) "[:vector [" "[:list ["))
      (write-separated! writer value #(write-canonical! writer %))
      (.write writer "]]"))

    :else (if (fast-printing-allowed?)
            (.write writer (fast-pr-str value))
            (pr value))))

(defn stream-reader-canonical-hash
  "Hash the standard projection of trusted native reader data without building
  the full projected tree. Callers retain the ordinary route for overrides."
  [sha256-output-hex value]
  (str "sha256:"
       (sha256-output-hex
        (fn [output]
          (with-open [writer (java.io.BufferedWriter.
                              (java.io.OutputStreamWriter.
                               output java.nio.charset.StandardCharsets/UTF_8))]
            (binding [*out* writer *print-length* nil *print-level* nil *print-meta* true]
              (if *print-dup*
                (pr (canonical-value value))
                (write-canonical! writer value))))))))
