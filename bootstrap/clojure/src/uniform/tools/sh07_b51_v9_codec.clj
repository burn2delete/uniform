(ns uniform.tools.sh07-b51-v9-codec
  "Closed canonical identity and bounded EDN transport seam for SH-07 B5.1 V9.

  This Clojure leaf is bootstrap TCB substrate.  It supplies no Uniform
  semantic authority and makes no release, self-hosting, seed-retirement,
  hostile-host, or aggregate SH-07 claim."
  (:require [uniform.c2-artifact-identity.canonical :as canonical]
            [uniform.digest :as digest])
  (:import [java.io ByteArrayOutputStream InputStream PushbackReader StringReader]
           [java.nio ByteBuffer]
           [java.nio.charset CodingErrorAction StandardCharsets]))

;; Ordered implementation files retain this namespace and its API.
(load
 "/uniform/tools/sh07_b51_v9_codec/01-transport-limits"
 "/uniform/tools/sh07_b51_v9_codec/02-read-bounded-bytes"
 "/uniform/tools/sh07_b51_v9_codec/03-unsigned-wire-sort")
