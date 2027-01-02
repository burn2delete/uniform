(ns uniform.reader.grammar
  "One validated Stage1 grammar for a synchronous hosted operation.
   This leaf never sees a program, destination, receipt or compiler product."
  (:import [java.io ByteArrayInputStream FileInputStream]
           [java.util Arrays]))

;; A bound fn or a future must not take the entry past the invocation.
(def ^:private ^ThreadLocal current (ThreadLocal.))

(defn with-scope [f]
  (if (.get current)
    (f)
    (try
      (.set current ::empty)
      (f)
      (finally (.remove current)))))

(defn- plain-dispatch? [^String text]
  (loop [start 0]
    (let [i (.indexOf text "#" (int start))]
      (cond
        (neg? i) true
        (or (.startsWith text "#{" i)
            (and (pos? i) (.startsWith text "\"#\"" (dec i)))) (recur (inc i))
        :else false))))

(defn- stable-source? [^String text table]
  ;; The host oracle reads the entire owner. Avoid namespace resolution,
  ;; gensyms and tagged reads even outside the table. Allow set dispatch
  ;; and the literal "#" key, and cache only plain grammar data.
  (and (not (.contains text "::"))
       (not (.contains text "`"))
       (plain-dispatch? text)
       (every? (fn [x]
                 (and (nil? (meta x))
                      (or (map? x) (vector? x) (keyword? x) (string? x))))
               (tree-seq coll? seq table))))

(defn- lookup! [owner path prior]
  (let [file ((:resolve owner) path)
        canonical (.getPath ^java.io.File file)
        bytes (with-open [in (FileInputStream. ^java.io.File file)]
                (.readAllBytes in))
        hit? (and (identical? owner (:owner prior))
                  (= path (:path prior))
                  (= canonical (:canonical prior))
                  (Arrays/equals ^bytes bytes ^bytes (:bytes prior)))
        text (when-not hit? (slurp (ByteArrayInputStream. bytes)))
        table (if hit? (:table prior) ((:extract owner) path text))]
    ((:validate! owner) path table)
    (when (or hit? (stable-source? text table))
      (.set current (if hit? prior {:owner owner :path path :canonical canonical
                                   :bytes bytes :table table})))
    table))

(defn table!
  "Only the default compatibility reader supplies an owner. Resolve and
   reread the whole file on every use, including hits. Validate every result."
  [owner path fallback]
  (let [prior (.get current)]
    (if (or (nil? prior) (identical? prior ::loading))
      (fallback)
      (try
        ;; Clear first. Even a reentrant callback cannot populate the slot
        ;; during a failed or interposed read.
        (.set current ::loading)
        (if owner (lookup! owner path prior) (fallback))
        (finally
          (when (identical? ::loading (.get current))
            (.set current ::empty)))))))
