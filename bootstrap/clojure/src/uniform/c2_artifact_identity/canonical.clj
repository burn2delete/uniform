(ns uniform.c2-artifact-identity.canonical)

(defn reader-canonical-value [canonical-value value]
  (cond
    (map? value)
    (let [decorated (mapv (fn [[key item]]
                            (let [entry [(canonical-value key) (canonical-value item)]]
                              (clojure.lang.MapEntry/create (pr-str entry) entry)))
                          value)]
      [:map (->> decorated (sort-by key) (mapv val))])

    (set? value)
    (let [decorated (mapv (fn [item]
                            (let [entry (canonical-value item)]
                              (clojure.lang.MapEntry/create (pr-str entry) entry)))
                          value)]
      [:set (mapv val (sort-by key decorated))])

    (vector? value) [:vector (mapv canonical-value value)]
    (seq? value) [:list (mapv canonical-value value)]
    :else value))

(defn reader-canonical-hash [sha256-hex canonical-value value]
  (str "sha256:"
       (sha256-hex
        (binding [*print-length* nil *print-level* nil *print-meta* true]
          (pr-str (canonical-value value))))))

(defn- canonical-value [value]
  (reader-canonical-value canonical-value value))

(defn- compare-entry-prefixes [[^String left left-value] [^String right right-value]]
  (if (or (.startsWith left right) (.startsWith right left))
    (compare (str left (pr-str (canonical-value left-value)) "]")
             (str right (pr-str (canonical-value right-value)) "]"))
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
                          (let [prefix (str "[" (pr-str (canonical-value key)) " ")]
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
      (write-separated! writer (sort (map #(pr-str (canonical-value %)) value))
                        (fn [^String item] (.write writer item)))
      (.write writer "]]"))

    (or (vector? value) (seq? value))
    (do
      (.write writer (if (vector? value) "[:vector [" "[:list ["))
      (write-separated! writer value #(write-canonical! writer %))
      (.write writer "]]"))

    :else (pr value)))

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
