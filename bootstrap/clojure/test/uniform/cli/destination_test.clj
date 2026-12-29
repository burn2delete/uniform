(ns uniform.cli.destination-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.cli.compile-request :as compile]
            [uniform.cli.destination :as destination]
            [uniform.reader.conditionals :as reader]))

(defn- failure [thunk]
  (try (thunk) nil
       (catch clojure.lang.ExceptionInfo error (:id (ex-data error)))))

(def ^:private example "examples/reader-conditionals/portable.uform")
(def ^:private node "examples/reader-conditionals/node.edn")
(def ^:private jvm "examples/reader-conditionals/jvm.edn")

(deftest option-is-orthogonal-to-existing-command-shapes
  (let [args ["compile" example "--destination" node "--target" "js" "-o" "target/reader-js"]
        {:keys [arguments path]} (destination/split-options! args)]
    (is (= node path))
    (is (= ["compile" example "--target" "js" "-o" "target/reader-js"] arguments))
    (is (true? (compile/validate! arguments))))
  (doseq [args [["compile" example "--destination"]
                ["compile" example "--destination" "--target" "js"]
                ["compile" "--destination" "missing-source"]
                ["compile" example "--destination=bad"]
                ["run" example "--destination" node "--destination" jvm]
                ["target-policy" example "--destination" jvm]
                ["build" example "--destination" jvm]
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
