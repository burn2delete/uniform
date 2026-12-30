(ns uniform.reader.runtime-artifacts-test
  "Exercise public CLI compilation and run the generated applications.
   Requires a JDK 21+ and a local C compiler. Output is private to each test."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.test :refer [deftest is]]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli.dispatch :as dispatch])
  (:import [java.nio.file Files Path FileVisitOption]
           [java.nio.file.attribute FileAttribute]
           [java.util Arrays]))

(def ^:private examples "examples/reader-conditionals/")

(defn- compile-and-run! [target source dest output expected]
  (let [result (atom nil)
        ;; Preserve the actual command and backend. Capture its return value
        ;; alongside the CLI's presentation of that value for identity checks.
        resolve-op (fn [sym]
                     (let [operation (ns-resolve 'uniform.bootstrap sym)]
                       (if (#{'p18-t04-compile-jvm-target-file!
                              'p18-t04-compile-c-target-file!} sym)
                         (fn [& args] (reset! result (apply operation args)))
                         operation)))
        arguments ["compile" source "--target" target "--lowering" "runtime-derived"
                   "--destination" dest "-o" output]
        printed (with-out-str
                  (when-not (dispatch/dispatch! resolve-op arguments)
                    (throw (ex-info "CLI did not handle the compile request" {:target target}))))
        jar? (= "jvm" target)
        payload (if jar? (io/file output "program.jar") (io/file (str output ".c")))
        java-bin (io/file (System/getProperty "java.home") "bin" "java")
        {:keys [exit out err]} (if jar?
                                 (shell/sh (.getPath java-bin) "-jar" (.getPath payload))
                                 (shell/sh output))]
    (is (pos? (count printed)))
    (is (string? (:artifact-id @result)))
    (is (zero? exit) err)
    (is (= expected out))
    {:record @result :bytes (Files/readAllBytes (.toPath payload))}))

(defn- compare-runtime! [target example expected]
  ;; The public executable-output contract requires a project-relative path.
  (let [attrs (make-array FileAttribute 0)
        target-dir (Files/createDirectories (.toPath (io/file "target")) attrs)
        root (Files/createTempDirectory target-dir "uniform-r2-artifacts-" attrs)
        destination (str examples target ".edn")
        build #(compile-and-run! target (str examples %1 example ".uform")
                                 destination (str (.resolve root ^String %2)) expected)]
    (try
      (let [{actual :record ^bytes left :bytes} (build "" "selected")
            {manual :record ^bytes right :bytes} (build "manual/" "manual")
            selection (get-in actual [:manifest :reader-selection])]
        (is (= :r2 (:reader-revision selection)))
        (is (= (edn/read-string (slurp destination :encoding "UTF-8"))
               (:descriptor selection)))
        (is (= selection (get-in actual [:provenance :reader-selection])))
        (is (nil? (get-in manual [:manifest :reader-selection])))
        (is (not= (:artifact-id actual) (:artifact-id manual)))
        (is (pos? (alength left)))
        (is (Arrays/equals left right)
            {:selected (bootstrap/sha256-bytes-hex left)
             :manual (bootstrap/sha256-bytes-hex right)})
        (prn {:target target :bytes (alength left)
              :selected (bootstrap/sha256-bytes-hex left)
              :manual (bootstrap/sha256-bytes-hex right)}))
      (finally
        (with-open [paths (Files/walk root (make-array FileVisitOption 0))]
          (doseq [path (reverse (vec (.toArray paths)))]
            (Files/deleteIfExists ^Path path)))))))

(deftest runtime-jvm-emits-the-manually-selected-jar
  (compare-runtime! "jvm" "version" "exact\n"))

(deftest runtime-c-emits-the-manually-selected-source
  (compare-runtime! "c" "hosted-c" "hosted-c\n"))
