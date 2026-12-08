(ns uniform.digest
  "Stage 0 SHA-256 primitives for strings, byte arrays, and byte output.

  This leaf owns only SHA-256 computation and the historical lowercase
  hexadecimal rendering. It intentionally does not claim canonical encoding,
  artifact identity, source reads, signing, authority, or cache policy. Those
  concerns stay with their owning stages and callers.")

(def ^:private namespace-contract
  {:namespace 'uniform.digest
   :contract-boundary :stage0-sha256-primitives
   :public-api
   {'sha256-hex
    {:arglists '([text])
     :returns :lowercase-64-character-hex-string}
    'sha256-bytes-hex
    {:arglists '([bytes])
     :returns :lowercase-64-character-hex-string}
    'sha256-output-hex
    {:arglists '([write-bytes!])
     :callback-invocations 1
     :callback-return :ignored
     :callback-input :scoped-byte-output-stream
     :callback-trust :host-caller
     :callback-exceptions :propagated
     :stream-lifetime :closed-before-return
     :returns :lowercase-64-character-hex-string}}
   :artifact-inputs [:utf8-string :byte-array :byte-output-producer]
   :artifact-outputs [:sha256-lowercase-hex]
   :ownership
   {:owns [:sha256-computation :lowercase-hex-rendering]
    :does-not-own [:canonical-encoding
                   :artifact-identity
                   :source-reads
                   :signing
                   :authority-logic
                   :artifact-cache-key
                   :artifact-cache-policy
                   :artifact-provenance]}
   :dependency-direction
   {:requires ['clojure.core 'java.security.MessageDigest
               'java.security.DigestOutputStream 'java.io.OutputStream]
    :forbids ['uniform.bootstrap 'uniform.diagnostics]}
   :test-owner 'uniform.digest-test/sha256-namespace-contract-is-narrow-and-acyclic
   :bootstrap-hosted? true
   :clojure-seed-boundary? true
   :self-hosted? false})

(def ^:private hex-digits
  (.toCharArray "0123456789abcdef"))

(defn- lowercase-hex
  [^bytes bytes]
  (let [n (alength bytes)
        ^chars out (char-array (bit-shift-left n 1))
        ^chars digits hex-digits]
    (loop [i 0 j 0]
      (if (< i n)
        (let [b (bit-and (aget bytes i) 0xff)]
          (aset out j (aget digits (unsigned-bit-shift-right b 4)))
          (aset out (unchecked-inc-int j) (aget digits (bit-and b 0x0f)))
          (recur (unchecked-inc-int i) (unchecked-add-int j 2)))
        (String. out)))))

(defn sha256-hex
  "Return the SHA-256 digest of a String's UTF-8 bytes as lowercase hex.

  String conversion intentionally follows the existing bootstrap call site:
  this function accepts a String and does not coerce arbitrary values or byte
  arrays. The returned value has no `sha256:` prefix."
  [text]
  (let [digest (.digest (java.security.MessageDigest/getInstance "SHA-256")
                        (.getBytes text "UTF-8"))]
    (lowercase-hex digest)))

(defn sha256-bytes-hex
  "Return the SHA-256 digest of a byte array as lowercase hex.

  Bytes are consumed literally; no text decoding or canonicalization occurs.
  The returned value has no `sha256:` prefix."
  [bytes]
  (let [digest (.digest (java.security.MessageDigest/getInstance "SHA-256")
                        bytes)]
    (lowercase-hex digest)))

(defn sha256-output-hex
  "Hash bytes written by one invocation of write-bytes! to a scoped sink.

  The sink is closed before the lowercase digest is returned. Producer
  exceptions propagate; this primitive does not encode text, retain output,
  or define canonical identity. The producer is trusted host code, not sandboxed."
  [write-bytes!]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (with-open [output (java.security.DigestOutputStream.
                        (java.io.OutputStream/nullOutputStream) digest)]
      (write-bytes! output))
    (lowercase-hex (.digest digest))))
