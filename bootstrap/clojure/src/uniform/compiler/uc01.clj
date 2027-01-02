(ns uniform.compiler.uc01
  "Canonical UC01 values and domain-separated identities."
  (:refer-clojure :exclude [identity])
  (:require [clojure.string :as str])
  (:import [java.io ByteArrayOutputStream]
           [java.nio ByteBuffer]
           [java.nio.charset CharacterCodingException CodingErrorAction
            StandardCharsets]
           [java.security MessageDigest]))

(defn- fail! [code data]
  (throw (ex-info (str "UC01 " (name code))
                  (assoc data :id (str "U02-" (str/upper-case (name code)))))))

(defn utf8-bytes
  "Encode a well-formed Java string as strict UTF-8.

   Java's convenience encoder replaces isolated surrogates. Refuse those
   inputs because a replacement byte sequence would change the source."
  ^bytes [value]
  (when-not (string? value)
    (fail! :not-string {:value-type (some-> value class str)}))
  (loop [i 0]
    (when (< i (.length ^String value))
      (let [c (.charAt ^String value i)]
        (cond
          (Character/isHighSurrogate c)
          (if (and (< (inc i) (.length ^String value))
                   (Character/isLowSurrogate (.charAt ^String value (inc i))))
            (recur (+ i 2))
            (fail! :malformed-unicode {:offset i}))
          (Character/isLowSurrogate c)
          (fail! :malformed-unicode {:offset i})
          :else (recur (inc i))))))
  (.getBytes ^String value StandardCharsets/UTF_8))

(defn- unsigned-compare [^bytes a ^bytes b]
  (let [n (min (alength a) (alength b))]
    (loop [i 0]
      (if (= i n)
        (compare (alength a) (alength b))
        (let [x (bit-and 255 (aget a i))
              y (bit-and 255 (aget b i))]
          (if (= x y) (recur (inc i)) (compare x y)))))))

(defn- append-raw! [^StringBuilder out ^String value]
  (loop [i 0]
    (when (< i (.length value))
      (let [cp (.codePointAt value i)]
        (cond
          (= cp 34) (.append out "\\\"")
          (= cp 92) (.append out "\\\\")
          (< cp 32) (do
                      (.append out "\\u00")
                      (.append out (.charAt "0123456789abcdef" (bit-and 15 (bit-shift-right cp 4))))
                      (.append out (.charAt "0123456789abcdef" (bit-and 15 cp))))
          :else (.appendCodePoint out cp))
        (recur (+ i (Character/charCount cp)))))))

(declare append-value!)

(defn- append-map! [^StringBuilder out value]
  (when-not (every? string? (keys value))
    (fail! :non-string-key {:keys (mapv #(some-> % class str) (keys value))}))
  (let [entries (sort-by key
                         (fn [a b] (unsigned-compare (utf8-bytes a) (utf8-bytes b)))
                         value)]
    (.append out "{")
    (loop [remaining (seq entries) first? true]
      (when-let [[k v] (first remaining)]
        (when-not first? (.append out ","))
        (.append out "\"")
        (append-raw! out k)
        (.append out "\":")
        (append-value! out v)
        (recur (next remaining) false)))
    (.append out "}")))

(defn- append-vector! [^StringBuilder out value]
  (.append out "[")
  (loop [remaining (seq value) first? true]
    (when remaining
      (when-not first? (.append out ","))
      (append-value! out (first remaining))
      (recur (next remaining) false)))
  (.append out "]"))

(defn- append-value! [^StringBuilder out value]
  (cond
    (nil? value) (.append out "null")
    (true? value) (.append out "true")
    (false? value) (.append out "false")
    (string? value) (do
                      (utf8-bytes value)
                      (.append out "\"")
                      (append-raw! out value)
                      (.append out "\""))
    (map? value) (append-map! out value)
    (vector? value) (append-vector! out value)
    (number? value) (fail! :number-token {:value (str value)})
    :else (fail! :unsupported-value {:value-type (some-> value class str)})))

(defn canonical-bytes
  "Return canonical UC01 UTF-8 bytes for a closed value."
  ^bytes [value]
  (let [out (StringBuilder.)]
    (append-value! out value)
    (utf8-bytes (.toString out))))

(defn sha256 [^bytes bytes]
  (str "sha256:"
       (apply str (map #(format "%02x" (bit-and 255 %))
                       (.digest (MessageDigest/getInstance "SHA-256") bytes)))))

(defn digest-string? [value]
  (and (string? value) (boolean (re-matches #"sha256:[0-9a-f]{64}" value))))

(defn identity
  "Compute I(domain,value) = H(ASCII(UC01) || 00 || ASCII(domain) || 00 ||
   canonical(value))."
  [domain value]
  (when-not (and (string? domain) (re-matches #"[A-Za-z0-9.-]+" domain))
    (fail! :invalid-domain {:domain domain}))
  (let [out (ByteArrayOutputStream.)]
    (.write out (.getBytes "UC01" StandardCharsets/US_ASCII))
    (.write out 0)
    (.write out (.getBytes ^String domain StandardCharsets/US_ASCII))
    (.write out 0)
    (.write out ^bytes (canonical-bytes value))
    (sha256 (.toByteArray out))))

(defn decode-utf8-exact
  "Decode exactly the given byte range and reject malformed or partial UTF-8."
  [^bytes bytes start end]
  (when-not (and (integer? start) (integer? end) (<= 0 start end (alength bytes)))
    (fail! :invalid-byte-range {:start start :end end :length (alength bytes)}))
  (try
    (str (.decode (.onMalformedInput
                   (.onUnmappableCharacter (.newDecoder StandardCharsets/UTF_8)
                                           CodingErrorAction/REPORT)
                   CodingErrorAction/REPORT)
                  (ByteBuffer/wrap bytes (int start) (int (- end start)))))
    (catch CharacterCodingException _
      (fail! :malformed-utf8 {:start start :end end}))))

(defn decode-canonical
  "Read a canonical UC01 envelope. Reject number tokens, duplicate
   fields and trailing bytes. Never invoke a host reader or data reader.
   Use an explicit stack. Decode and check canonical form in one pass.
   The caller sets the transport byte limit before allocating the buffer."
  [^bytes bytes]
  (let [^String text (decode-utf8-exact bytes 0 (alength bytes))
        size (.length text)
        bad (fn [i] (fail! :noncanonical-uc01 {:offset i}))]
    (letfn [(at [i] (if (< i size) (.charAt text i) (bad i)))
            (quoted [i]
              (when-not (= \" (at i)) (bad i))
              (let [out (StringBuilder.)]
                (loop [j (inc i)]
                  (let [c (at j)]
                    (case c
                      \" [(str out) (inc j)]
                      \\ (let [e (at (inc j))]
                           (case e
                             (\" \\) (do (.append out ^char e) (recur (+ j 2)))
                             \u (let [end (+ j 6)]
                                  (when (> end size) (bad j))
                                  (let [digits (.substring text (+ j 2) end)]
                                    (when-not (re-matches #"00[01][0-9a-f]" digits) (bad j))
                                    (.append out (char (Integer/parseInt digits 16)))
                                    (recur end)))
                             (bad j)))
                      (do (when (< (int c) 32) (bad j))
                          (.append out ^char c) (recur (inc j))))))))
            (field [i previous]
              (let [[k colon] (quoted i)]
                ;; Strict UTF-8 byte order excludes duplicates, even if
                ;; the previous value was null. JVM string order differs.
                (when (or (not= \: (at colon))
                          (and previous
                               (not (neg? (unsigned-compare (utf8-bytes previous)
                                                            (utf8-bytes k))))))
                  (bad i))
                [k (inc colon)]))]
      ;; A frame holds its collection and the pending object key, or nil
      ;; for arrays. A completed null is distinct from needing input.
      (loop [i 0 stack [] ready? false value nil]
        (if ready?
          (if-let [[acc k] (peek stack)]
            (let [result (if k (assoc acc k value) (conj acc value))
                  parent (pop stack)
                  delim (at i)]
              (cond
                (= delim (if k \} \])) (recur (inc i) parent true result)
                (not= delim \,) (bad i)
                k (let [[key start] (field (inc i) k)]
                    (recur start (conj parent [result key]) false nil))
                :else (recur (inc i) (conj parent [result nil]) false nil)))
            (if (= i size) value (bad i)))
          (case (at i)
            \" (let [[s end] (quoted i)] (recur end stack true s))
            \{ (if (= \} (at (inc i)))
                 (recur (+ i 2) stack true {})
                 (let [[key start] (field (inc i) nil)]
                   (recur start (conj stack [{} key]) false nil)))
            \[ (if (= \] (at (inc i)))
                 (recur (+ i 2) stack true [])
                 (recur (inc i) (conj stack [[] nil]) false nil))
            \n (if (.startsWith text "null" i) (recur (+ i 4) stack true nil) (bad i))
            \t (if (.startsWith text "true" i) (recur (+ i 4) stack true true) (bad i))
            \f (if (.startsWith text "false" i) (recur (+ i 5) stack true false) (bad i))
            (bad i)))))))
