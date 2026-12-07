(ns uniform.c3-reader-expansions
  "Project already validated Reader expansion history; grants no proof authority."
  (:require [clojure.string :as str]))

(defn- form-descendants [by-id root]
  (loop [pending [root] found #{}]
    (if-let [id (peek pending)]
      (if (contains? found id)
        (recur (pop pending) found)
        (recur (into (pop pending) (:children (by-id id))) (conj found id)))
      found)))

(defn- position [seed ^bytes bytes offset]
  (let [span (:span seed) relative (- offset (:byte-start span))]
    (when-not (<= 0 relative (alength bytes))
      (throw (ex-info "Reader expansion is outside its retained root"
                      {:reason :reader-expansion-surface})))
    (let [prefix (String. (java.util.Arrays/copyOfRange bytes 0 (int relative))
                         java.nio.charset.StandardCharsets/UTF_8)
          lines (str/split prefix #"\r\n|\r|\n" -1)
          last-line (peek lines)
          line (or (:line-start span) (get-in span [:start :line]))
          column (or (:column-start span) (get-in span [:start :column]))]
      {:scalar (+ (:scalar-start span) (.codePointCount prefix 0 (.length prefix)))
       :line (+ line (dec (count lines)))
       :column (+ (if (= 1 (count lines)) column 1)
                  (.codePointCount ^String last-line 0 (.length ^String last-line)))})))

(def ^:private ^ThreadLocal origin-index-cache
  (ThreadLocal.))

(defn- build-origin-index [forms]
  (let [origin-forms (filterv #(seq (:generated-origin %)) forms)]
    (if (empty? origin-forms)
      {:forms-ref (java.lang.ref.WeakReference. forms)
       :origin-forms origin-forms
       :parent-of {}
       :buckets {}
       :bucketable? true}
      (let [parent-map (java.util.HashMap.)
            bucketable? (volatile! true)]
        (doseq [form forms]
          (let [pid (:form-id form)]
            (doseq [cid (:children form)]
              (when (.containsKey parent-map cid)
                (vreset! bucketable? false))
              (.put parent-map cid pid))))
        (let [buckets (java.util.HashMap.)
              seen (java.util.HashSet.)]
          (when @bucketable?
            (doseq [of origin-forms]
              (.clear seen)
              (let [fid (:form-id of)
                    root-id (loop [cur fid]
                              (if-let [p (.get parent-map cur)]
                                (if (.add seen cur)
                                  (recur p)
                                  (do (vreset! bucketable? false) nil))
                                cur))]
                (when @bucketable?
                  (let [^java.util.ArrayList lst (or (.get buckets root-id)
                                                     (let [l (java.util.ArrayList.)]
                                                       (.put buckets root-id l)
                                                       l))]
                    (.add lst of))))))
          {:forms-ref (java.lang.ref.WeakReference. forms)
           :origin-forms origin-forms
           :parent-of (if @bucketable?
                        (let [m (transient {})
                              it (.iterator (.entrySet parent-map))]
                          (while (.hasNext it)
                            (let [^java.util.Map$Entry e (.next it)]
                              (assoc! m (.getKey e) (.getValue e))))
                          (persistent! m))
                        {})
           :buckets (if @bucketable?
                      (let [m (transient {})
                            it (.iterator (.entrySet buckets))]
                        (while (.hasNext it)
                          (let [^java.util.Map$Entry e (.next it)]
                            (assoc! m (.getKey e) (vec (.toArray ^java.util.ArrayList (.getValue e))))))
                        (persistent! m))
                      {})
           :bucketable? @bucketable?})))))

(defn- cached-origin-index [forms]
  (let [cached (.get origin-index-cache)
        ^java.lang.ref.WeakReference ref (:forms-ref cached)]
    (if (and ref (identical? (.get ref) forms))
      cached
      (let [built (build-origin-index forms)]
        (.set origin-index-cache built)
        built))))

(defn- batch-positions [seed ^String raw-excerpt ^bytes bytes offsets]
  (let [span (:span seed)
        base-byte (long (:byte-start span))
        total-bytes (alength bytes)]
    (doseq [offset offsets]
      (let [relative (- (long offset) base-byte)]
        (when-not (<= 0 relative total-bytes)
          (throw (ex-info "Reader expansion is outside its retained root"
                          {:reason :reader-expansion-surface})))))
    (let [sorted-rel (long-array (sort (distinct (map #(- (long %) base-byte) offsets))))
          tcount (alength sorted-rel)
          scalar-start (long (:scalar-start span))
          line-start (long (or (:line-start span) (get-in span [:start :line])))
          column-start (long (or (:column-start span) (get-in span [:start :column])))
          n (.length raw-excerpt)
          res (java.util.HashMap. (* 2 tcount))]
      (loop [ti 0
             utf16 0
             b (long 0)
             sc (long 0)
             ln-delta (long 0)
             col-scalars (long 0)
             prev-cr? false]
        (if (< ti tcount)
          (let [target (aget sorted-rel ti)]
            (cond
              (= target b)
              (do
                (.put res (+ base-byte target)
                      {:scalar (+ scalar-start sc)
                       :line (+ line-start ln-delta)
                       :column (+ (if (zero? ln-delta) column-start 1) col-scalars)})
                (recur (unchecked-inc ti) utf16 b sc ln-delta col-scalars prev-cr?))

              (< target b)
              (do
                (let [abs-offset (+ base-byte target)]
                  (.put res abs-offset (position seed bytes abs-offset)))
                (recur (unchecked-inc ti) utf16 b sc ln-delta col-scalars prev-cr?))

              (< utf16 n)
              (let [cp (.codePointAt raw-excerpt utf16)
                    u16w (Character/charCount cp)
                    u8w (cond
                          (<= cp 0x7f) 1
                          (<= cp 0x7ff) 2
                          (<= cp 0xffff) 3
                          :else 4)
                    next-cr? (== cp 13)
                    next-ln (cond
                              next-cr? (unchecked-inc ln-delta)
                              (== cp 10) (if prev-cr? ln-delta (unchecked-inc ln-delta))
                              :else ln-delta)
                    next-col (if (or next-cr? (== cp 10))
                               0
                               (unchecked-inc col-scalars))]
                (recur ti
                       (unchecked-add utf16 u16w)
                       (unchecked-add b u8w)
                       (unchecked-inc sc)
                       next-ln
                       next-col
                       next-cr?))

              :else
              (do
                (let [abs-offset (+ base-byte target)]
                  (.put res abs-offset (position seed bytes abs-offset)))
                (recur (unchecked-inc ti) utf16 b sc ln-delta col-scalars prev-cr?))))
          res)))))

(defn project [forms descendant-ids seed semantic-source-id]
  (let [idx (cached-origin-index forms)
        seed-id (:form-id seed)
        candidates (if (and (:bucketable? idx)
                            (contains? descendant-ids seed-id)
                            (not (contains? (:parent-of idx) seed-id)))
                     (get (:buckets idx) seed-id [])
                     (:origin-forms idx))
        entries (for [form candidates :when (contains? descendant-ids (:form-id form))
                      origin (:generated-origin form)] [form origin])]
    (if (empty? entries) []
    (let [^String raw-excerpt (get-in seed [:reader-origin :raw-excerpt])
          bytes (.getBytes raw-excerpt java.nio.charset.StandardCharsets/UTF_8)
          offsets (mapcat (fn [[_ origin]]
                            (let [span (:from origin)]
                              [(:byte-start span) (:byte-end span)]))
                          entries)
          ^java.util.HashMap pos-map (batch-positions seed raw-excerpt bytes offsets)]
    (vec
      (for [[form origin] entries
            :let [span (:from origin)
                  start (.get pos-map (long (:byte-start span)))
                  end (.get pos-map (long (:byte-end span)))]]
        {:form-id (:form-id form) :input-form-id (:child-form-id origin)
         :reader-abbreviation (:reason origin)
         :surface-span {:file semantic-source-id
                        :byte-start (:byte-start span) :byte-end (:byte-end span)
                        :scalar-start (:scalar start) :scalar-end (:scalar end)
                        :line-start (:line start) :column-start (:column start)
                        :line-end (:line end) :column-end (:column end)}
         :expanded-form (:expanded-form origin)}))))))

(defn roots [c2 semantic-source-id]
  (let [forms (:form-tree c2)
        idx (cached-origin-index forms)
        bucketable? (:bucketable? idx)
        parent-of (:parent-of idx)
        buckets (:buckets idx)
        origin-forms (:origin-forms idx)
        by-id (into {} (map (juxt :form-id identity)) forms)]
    (mapv (fn [seed]
            (let [seed-id (:form-id seed)]
              {:form-id seed-id
               :origins (if (and bucketable? (not (contains? parent-of seed-id)))
                          (if (empty? (get buckets seed-id))
                            []
                            (project forms (form-descendants by-id seed-id) seed semantic-source-id))
                          (if (empty? origin-forms)
                            []
                            (project origin-forms (form-descendants by-id seed-id) seed semantic-source-id)))}))
          (:syntax-seed-stream c2))))

(defn current? [expected source-nodes]
  (and (= (mapv :form-id expected) (mapv #(get-in % [:source :form-id]) source-nodes))
       (every?
         (fn [[{:keys [origins]} node]]
           (let [facts (filterv #(= :authenticated-reader-products (:fact-kind %)) (:facts node))
                 value (:value (first facts))]
             (and (= 1 (count facts))
                  (= (boolean (seq origins)) (contains? value :reader-expansion-origins))
                  (or (empty? origins) (= origins (:reader-expansion-origins value))))))
         (map vector expected source-nodes))))
