(ns uniform.cli.destination-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.cli.compile-request :as compile]
            [uniform.cli.dispatch :as dispatch]
            [uniform.cli.destination :as destination]
            [uniform.digest :as digest]
            [uniform.reader.conditionals :as reader]))

(defn- failure [thunk]
  (try (thunk) nil
       (catch clojure.lang.ExceptionInfo error (:id (ex-data error)))))

(def ^:private example "examples/reader-conditionals/portable.uform")
(def ^:private node "examples/reader-conditionals/node.edn")
(def ^:private jvm "examples/reader-conditionals/jvm.edn")

(deftest local-file-commands-reject-conditional-source-with-another-extension
  (let [file (java.io.File/createTempFile "reader-conditionals-" ".clj")
        path (.getCanonicalPath file)
        resolve-operation #(ns-resolve 'uniform.bootstrap %)]
    (try
      (spit file (slurp "examples/reader-conditionals/version.uform" :encoding "UTF-8")
            :encoding "UTF-8")
      (doseq [command ["run-compiled" "module" "macro" "core" "typed"
                       "hosted-core-compiled-conformance"]]
        (let [out (java.io.StringWriter.)
              id (binding [*out* out]
                   (failure #(dispatch/dispatch! resolve-operation [command path])))]
          (is (= "L1-SOURCE-EXTENSION" id) command)
          (is (empty? (str out)) command)))
      (finally (.delete file)))))

(deftest selection-checks-the-decoded-source-unit
  (let [text (slurp "examples/reader-conditionals/version.uform" :encoding "UTF-8")
        path "unsaved/editor.clj"
        snapshot (try (reader/read-views! path text)
                      (catch clojure.lang.ExceptionInfo error (ex-data error)))]
    (is (= "L1-SOURCE-EXTENSION" (:id snapshot)))
    (is (= :read-source (:stage snapshot)))
    (is (= (str "sha256:" (digest/sha256-hex text)) (:source-id snapshot)))
    (is (= ".clj" (get-in snapshot [:facts :actual-extension])))
    (doseq [name [path "folder/.uform" "legacy.qst" "editor.UFORM"]]
      (is (= "L1-SOURCE-EXTENSION" (failure #(bootstrap/macro-source-artifact name text))) name)
      (is (= "L1-SOURCE-EXTENSION" (failure #(bootstrap/run-compiled-source name text))) name))
    (is (seq (:parsed-values (reader/read-views! "unsaved/editor.uform" text))))))

(deftest option-is-orthogonal-to-existing-command-shapes
  (let [args ["compile" example "--destination" node "--target" "js" "-o" "target/reader-js"]
        {:keys [arguments path]} (destination/split-options! args)]
    (is (= node path))
    (is (= ["compile" example "--target" "js" "-o" "target/reader-js"] arguments))
    (is (true? (compile/validate! arguments))))
  (doseq [command ["module" "macro" "core" "typed"
                   "compiler-c2-reader" "compiler-c3-syntax"
                   "compiler-c4-macro" "compiler-c5-resolution"]]
    (let [{:keys [arguments path]}
          (destination/split-options! [command example "--destination" node])]
      (is (= node path) command)
      (is (= [command example] arguments) command)))
  (doseq [args [["compile" example "--destination"]
                ["compile" example "--destination" "--target" "js"]
                ["compile" "--destination" "missing-source"]
                ["compile" example "--destination=bad"]
                ["run" example "--destination" node "--destination" jvm]
                ["target-policy" example "--destination" jvm]
                ["build" example "--destination" jvm]
                ["compiler-c6-lowering" example "--destination" node]
                ["inspect" ".uform"] ["fmt" "folder/.uform"]
                ["run-compiled" ".uform" "--destination" jvm]
                ["fmt" example "extra"] ["inspect"]]]
    (is (= "RC-DESCRIPTOR"
           (failure #(destination/with-options! args identity))) (pr-str args)))
  (testing "the existing disabled C route refuses before descriptor and source I/O"
    (let [args ["compile" "absent.uform" "--target" "c" "--lowering" "verified-mir"]
          with-file (into args ["--destination" "absent.edn"])]
      (is (= args (destination/with-options! with-file identity))))))

(deftest read-exactly-one-non-executable-utf8-document
  (is (= [:jvm] (mapv :target (destination/read-descriptors! jvm))))
  (is (= [:js-ts :jvm] (mapv :target (destination/read-descriptors! node))))
  (let [file (java.io.File/createTempFile "r2-destination-" ".edn")
        read! #(destination/read-descriptors! (.getPath file))]
    (try
      (doseq [input ["" "[]" "[nil]" "{} {}" "{:target :jvm :target :js-ts}"
                     "#=(+ 1 2)" "#?(:jvm {})" "#unknown {}" "[{}"]]
        (spit file input :encoding "UTF-8")
        (is (= "RC-DESCRIPTOR" (failure read!)) input))
      (with-open [out (java.io.FileOutputStream. file)]
        (.write out (byte-array [123 125 -1])))
      (is (= "RC-DESCRIPTOR" (failure read!)))
      (finally (.delete file)))))

(deftest requested-destination-is-immutable-and-source-scoped
  (let [observe (fn [args]
                  {:args args :descriptor (reader/destination-for example)
                   :matrix (reader/destinations)
                   :compiler-owner (reader/destination-for
                                    "language/compiler/src/uniform/compiler/reader_projection.uform")})
        {:keys [args descriptor matrix compiler-owner]}
        (destination/with-options! ["compile" example "--destination" node] observe)]
    (is (= ["compile" example "--target" "js-ts"] args))
    (is (= [:js-ts :jvm] (mapv :target matrix)))
    (is (= (first matrix) descriptor))
    (is (= "20.10" (get-in descriptor [:platforms :node])))
    (is (nil? compiler-owner))
    (is (nil? (reader/destination)))
    (is (empty? (reader/destinations)))
    (is (= "RC-TARGET"
           (failure #(destination/with-options!
                       ["compile" example "--target" "jvm" "--destination" node] identity))))
    (is (= "RC-TARGET"
           (failure #(destination/with-options! ["run" example "--destination" node] identity))))
    (is (nil? (reader/destination)))))

(deftest locked-tooling-command-reads-the-selected-r2-view
  (let [output
        (with-out-str
          (dispatch/dispatch!
           #(ns-resolve 'uniform.bootstrap %)
           ["compiler-c2-reader" example "--destination" node]))
        view (edn/read-string output)
        descriptor (first (destination/read-descriptors! node))]
    (is (= :uniform/stage0-c2-reader-active-view (:kind view)))
    (is (= :r2 (get-in view [:reader-selection :reader-revision])))
    (is (= descriptor (get-in view [:reader-selection :descriptor])))
    (is (= :js-ts (get-in view [:reader-selection :descriptor :target])))
    (is (seq (get-in view [:reader-selection :decisions])))))

(deftest destination-does-not-change-r1-or-delegated-errors
  (let [source "examples/core-app.uform"
        result
        (destination/with-options!
          ["module" source "--destination" jvm]
          (fn [arguments]
            (let [view (reader/read-views! source (slurp source))]
              {:arguments arguments
               :reader-selection (:reader-selection view)
               :selected-destination (reader/selected-destination-for source)})))
        delegated (ex-info "frozen C5 diagnostic"
                           {:id "C5-UNRESOLVED" :stage :name-resolution})
        observed
        (try
          (destination/with-options!
            ["compiler-c5-resolution" example "--destination" node]
            (fn [_] (throw delegated)))
          nil
          (catch clojure.lang.ExceptionInfo failure failure))]
    (is (= ["module" source] (:arguments result)))
    (is (nil? (:reader-selection result)))
    (is (nil? (:selected-destination result)))
    (is (identical? delegated observed))
    (is (= (ex-data delegated) (ex-data observed)))))

(deftest only-a-dispatch-requests-the-development-reader-owner
  (let [file (java.io.File/createTempFile "reader-owner-" ".uform")
        path (.getCanonicalPath file)
        current bootstrap/sh03-reader-source-relative-path
        ;; Stop at the actual owner binding. No reader source, pinned or
        ;; current, needs to be admitted to observe the request.
        route (fn [args read!]
                (try
                  (with-redefs [bootstrap/sh03-reader-current-binding!
                                (fn [source & [owner]]
                                  (throw (ex-info "owner requested" {:owner [source owner]})))]
                    (destination/with-options! args (fn [_] (read! path))))
                  (catch clojure.lang.ExceptionInfo ex
                    (or (:owner (ex-data ex)) (:id (ex-data ex))))))]
    (try
      (doseq [[source owner] [["(def x 1)" nil]
                              ["; #?@(:jvm [x])\n\"#?(:jvm x)\"" nil]
                              ["; #?(:jvm x)\n#unsupported" nil]
                              ["\"unfinished #?(:jvm x)" nil]
                              ["\"#?@\" 4 #unsupported" nil]
                              ["#?(:jvm 7 :default #unsupported)" current]
                              ["#?@(:jvm [\"unfinished" current]
                              ["#? ; gap\n(:jvm 1 :default 2)" current]
                              ["[#?@(:jvm [1])]" current]
                              ["#?(:jvm)" current]]
              args [["read" path] ["compiler-c2-reader" path "--destination" jvm]]]
        (spit file source :encoding "UTF-8")
        (is (= [path owner] (route args bootstrap/compiler-c2-reader-file-artifact)) source)
        (is (= [path owner]
               (route args #(bootstrap/compiler-c2-reader-file-artifact-cached % (.getParent file))))
            source)
        (when (nil? owner)
          (is (= [path nil]
                 (route (assoc args 0 "compiler-c3-syntax")
                        bootstrap/compiler-c3-syntax-file-artifact))
              source)))
      (finally (.delete file)))))

(deftest destination-selects-development-syntax-only-for-r2
  (let [ordinary "examples/reader-conditionals/manual/version.uform"
        conditional "examples/reader-conditionals/version.uform"
        ;; Observe the input to SH04. For this test alone provide a real
        ;; unselected C2 product even on a checkout without the pinned
        ;; sources. The test above exercises the actual R1 owner request.
        route (fn [path]
                (destination/with-options!
                  ["compiler-c3-syntax" path "--destination" jvm]
                  (fn [_]
                    (with-redefs [bootstrap/compiler-c3-syntax-source-artifact
                                  (fn [_ text _ c2 _ & [_ invocation]]
                                    {:text text :selection (:reader-selection c2)
                                     :invocation invocation})]
                      (bootstrap/compiler-c3-syntax-file-artifact path)))))
        r1 (with-redefs [bootstrap/compiler-c2-reader-file-artifact
                         bootstrap/compiler-c2-reader-file-artifact-current]
             (route ordinary))
        r2 (route conditional)]
    (is (= (slurp ordinary :encoding "UTF-8") (:text r1)))
    (is (nil? (:selection r1)))
    (is (nil? (:invocation r1)))
    (is (= (slurp conditional :encoding "UTF-8") (:text r2)))
    (is (= :r2 (get-in r2 [:selection :reader-revision])))
    (is (= (first (destination/read-descriptors! jvm)) (get-in r2 [:selection :descriptor])))
    (is (= (bootstrap/stage2-runtime-current-reader-invocation) (:invocation r2)))))

(deftest tooling-command-without-destination-keeps-its-existing-dispatch
  (let [source "examples/core-app.uform"
        observed
        (destination/with-options!
          ["module" source]
          (fn [arguments]
            {:arguments arguments
             :current-request? (reader/current-request? source)
             :destination (reader/destination)}))]
    (is (= ["module" source] (:arguments observed)))
    (is (not (:current-request? observed)))
    (is (nil? (:destination observed)))))

(deftest explicit-command-can-reproduce-the-same-configuration
  (let [args ["compile" example "--destination" node "-o" "target/codec"]
        inferred ["uniform" "compile" example "--target" "js-ts" "-o" "target/codec"]
        other ["uniform" "compile" "different.uform" "-o" "target/other"]]
    (destination/with-options! args
      (fn [forwarded]
        (is (= (conj (vec (remove #{"--destination" node} args)) "--target" "js-ts") forwarded))
        (is (= (into ["uniform"] args) (destination/reported-compile-command inferred)))
        (is (= other (destination/reported-compile-command other)))))
    (is (= inferred (destination/reported-compile-command inferred)))))
