(ns uniform.c2-pass-cache
  "Bounded, persistent local-development cache for accepted C2 reader artifacts."
  (:require [clojure.edn :as edn]
            [uniform.digest :as digest]
            [uniform.pass-cache :as pass-cache]
            [uniform.pass-execution :as pass-execution])
  (:import [java.math BigDecimal BigInteger]
           [java.nio ByteBuffer]
           [java.nio.channels FileChannel SeekableByteChannel]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files LinkOption Path Paths
            SecureDirectoryStream StandardOpenOption]
           [java.nio.file.attribute BasicFileAttributes BasicFileAttributeView
            FileAttribute PosixFileAttributeView PosixFileAttributes
            PosixFilePermissions]
           [java.util Base64 Date HashSet UUID]))

(load "/uniform/c2_pass_cache/foundation")
(load "/uniform/c2_pass_cache/canonical_encode")
(load "/uniform/c2_pass_cache/canonical_decode")
(load "/uniform/c2_pass_cache/source_security")
(load "/uniform/c2_pass_cache/source_snapshot")
(load "/uniform/c2_pass_cache/key")
(load "/uniform/c2_pass_cache/adapter_request")
(load "/uniform/c2_pass_cache/requested_hit_binding")
(load "/uniform/c2_pass_cache/adapter_projection")
