(ns uniform.cli.destination
  "Parse the R2 destination option without loading the compiler. The production
   reader validates the descriptor only at command admission."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [uniform.source-unit :as source-unit])
  (:import [java.io PushbackReader]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files Paths]))

(defn- refuse! [id message facts]
  (throw (ex-info message (merge {:id id :message message :stage :target-selection}
                                 facts))))

(def ^:private request-commands
  #{"compile" "check" "run" "run-compiled" "inspect" "fmt" "read"})

;; These source artifact tools can consume the active C2 selection when a
;; caller supplies a locked destination. Keep their no-option invocation on
;; its existing dispatch path.
(def ^:private locked-tooling-commands
  #{"module" "macro" "core" "typed"
    "compiler-c2-reader" "compiler-c3-syntax"
    "compiler-c4-macro" "compiler-c5-resolution"})

(def ^:private destination-commands
  (into request-commands locked-tooling-commands))

(def ^:private ^:dynamic *locked-compile-arguments* nil)

(defn reported-compile-command
  "Preserve a command's explicit destination file in the execution record.
   Compilation uses the frozen descriptors, never this presentation string."
  [[launcher command source :as fallback]]
  (if (and *locked-compile-arguments*
           (= [command source] (subvec *locked-compile-arguments* 0 2)))
    (into [launcher] *locked-compile-arguments*)
    fallback))

(defn split-options!
  "Remove only a complete --destination path pair. Preserve existing option
   validation and argument ordering for the underlying command."
  [input]
  (let [[command source :as arguments] (vec input)
        indices (keep-indexed #(when (= %2 "--destination") %1) arguments)]
    (cond
      (some #(and (string? %) (str/starts-with? % "--destination=")) arguments)
      (refuse! "RC-DESCRIPTOR" "Use --destination followed by a file path." {})

      (empty? indices) {:arguments arguments}

      :else
      (let [i (first indices) path (get arguments (inc i))]
        (when-not (and (destination-commands command)
                       (= 1 (count indices)) (>= i 2)
                       (string? source) (not (str/blank? source))
                       (not (str/starts-with? source "-"))
                       (string? path) (not (str/blank? path))
                       (not (str/starts-with? path "-")))
          (refuse! "RC-DESCRIPTOR"
                   "Supply one --destination file after the source path."
                   {:command command :path path}))
        {:arguments (into (subvec arguments 0 i) (subvec arguments (+ i 2)))
         :path path}))))

(defn read-descriptors!
  "A file contains one EDN descriptor or a nonempty support matrix.
   No reader evaluation, interpolation or ambient platform defaults."
  [path]
  (try
    (with-open [input (PushbackReader.
                       (Files/newBufferedReader
                        (Paths/get ^String path (make-array String 0))
                        StandardCharsets/UTF_8))]
      (let [eof (Object.)
            value (edn/read {:eof eof} input)
            items (if (map? value) [value] value)]
        (when-not (and (vector? items) (seq items) (every? map? items)
                       (identical? eof (edn/read {:eof eof} input)))
          (refuse! "RC-DESCRIPTOR"
                   "Expected one destination map or a nonempty vector of maps."
                   {:path path}))
        items))
    (catch clojure.lang.ExceptionInfo failure (throw failure))
    (catch Exception failure
      (refuse! "RC-DESCRIPTOR" "Cannot read the destination as UTF-8 EDN."
               {:path path :reason (.getMessage failure)}))))

(defn- option [arguments flag]
  (let [index (.indexOf ^java.util.List arguments flag)]
    (when (>= index 0) (get arguments (inc index)))))

(defn- target-key [target]
  (case (some-> target str/lower-case)
    ("js" "js-ts") :js-ts
    ("c" "c11" "c-hosted") :c
    "jvm" :jvm
    (some-> target str/lower-case keyword)))

(defn with-options!
  "Invoke the original command with its normal arguments and a source-scoped
   destination. Preserve the verified-MIR C refusal before any input I/O."
  [input dispatch]
  (let [{:keys [arguments path]} (split-options! input)
        [command source] arguments
        flag (target-key (option arguments "--target"))
        requested (or flag (when (#{"run" "run-compiled"} command) :jvm))]
    (when (and (or (#{"inspect" "fmt"} command)
                   (and path
                        (or (#{"read" "check" "run-compiled"} command)
                            (locked-tooling-commands command))))
               (not (and (= 2 (count arguments)) (string? source)
                         (source-unit/uniform-source? source))))
      (refuse! "RC-DESCRIPTOR" "Supply one .uform source and an optional --destination file."
               {:command command}))
    (cond
      (and (= "compile" command)
           (= "verified-mir" (some-> (option arguments "--lowering") str/lower-case))
           (not= :js-ts flag))
      (dispatch arguments)

      path
      (let [descriptors (read-descriptors! path)]
        ((requiring-resolve 'uniform.reader.conditionals/with-build)
         source descriptors :reproducible
         (fn []
           (let [target (:target (first descriptors))]
             (when (and requested (not= target requested))
               (refuse! "RC-TARGET" "Command and locked destination must request the same target."
                        {:requested-target requested :destination target :path path}))
             (binding [*locked-compile-arguments* (when (= "compile" command) (vec input))]
               (dispatch (if (and (= "compile" command) (nil? flag))
                           (conj arguments "--target" (name target))
                           arguments)))))))

      (and (request-commands command) (string? source))
      ((requiring-resolve 'uniform.reader.conditionals/with-request)
       source (or requested (when (= "compile" command) :jvm))
       #(dispatch arguments))

      :else (dispatch arguments))))
