(ns uniform.reader.conditionals.grammar-pairs
  "Two isolated compiler classpaths on one measurement thread. Run a fresh
   JVM per pair. Use the candidate checkout as the common working directory."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File]
           [java.net URL URLClassLoader]))

(defn- within [loader f]
  (let [thread (Thread/currentThread)
        prior (.getContextClassLoader thread)]
    (try
      (.setContextClassLoader thread loader)
      (f)
      (finally (.setContextClassLoader thread prior)))))

(defn- classpath [root]
  (let [src "bootstrap/clojure/src"
        cp (str/split (System/getProperty "java.class.path")
                      (re-pattern (java.util.regex.Pattern/quote File/pathSeparator)))]
    (when-not (= (.getCanonicalFile (io/file src)) (.getCanonicalFile (io/file (first cp))))
      (throw (ex-info "Expected bootstrap sources first on the -M classpath" {})))
    (into-array URL (map #(.toURL (.toURI (io/file %)))
                         (cons (io/file root src) (rest cp))))))

(defn- compiler [loader]
  ;; Each child loads its own Clojure runtime, compiler and tool driver.
  ;; The platform parent supplies only JDK classes. Resolve the fixed entry
  ;; point through Clojure's Java API, never through the parent namespace.
  (within loader
    (fn []
      (let [api (Class/forName "clojure.java.api.Clojure" true loader)
            lookup #(clojure.lang.Reflector/invokeStaticMethod api "var" (to-array [%]))
            driver "uniform.reader.conditionals.grammar-benchmark"
            symbol (clojure.lang.Reflector/invokeStaticMethod api "read" (to-array [driver]))]
        (.invoke (lookup "clojure.core/require") symbol)
        (let [run (lookup (str driver "/run-block"))]
          (fn [request] (within loader #(.invoke run (pr-str request)))))))))

(defn- pair! [arms task trial block order]
  (let [results (into {} (for [k order]
                           [k (edn/read-string (str "[" ((arms k) [k task trial]) "]"))]))
        {:keys [base candidate]} results]
    (when-not (and (or (= task :prime) (seq base))
                   (= (mapv #(dissoc % :samples) base) (mapv #(dissoc % :samples) candidate))
                   (= (mapv (comp count :samples) base) (mapv (comp count :samples) candidate)))
      (throw (ex-info "Compiler observations disagree" {:task task :trial trial :rows results})))
    (doseq [[a b] (map vector base candidate)]
      (prn (assoc (dissoc a :samples) :trial trial :block block :first (first order)
                  :base (:samples a) :candidate (:samples b))))
    (flush)))

(defn -main [base group trial]
  (let [n (parse-long trial)
        parent (ClassLoader/getPlatformClassLoader)
        order (if (odd? n) [:base :candidate] [:candidate :base])
        tasks (case group
                "plans" [:different :equal :fixed :cold]
                "provider" [:provider]
                "tools" [:tools]
                "loader" [:loader])
        tasks (if (odd? n) tasks (reverse tasks))]
    (with-open [old (URLClassLoader. (classpath base) parent)
                new (URLClassLoader. (classpath ".") parent)]
      (let [loaders {:base old :candidate new}
            arms (into {} (for [k order] [k (compiler (loaders k))]))]
        (when (= group "plans") (pair! arms :prime n 0 order))
        ;; ABBA / BAAB counterbalances both run order and gradual drift.
        (doseq [block (if (#{"tools" "loader"} group) [0] (range 4))
                [index task] (map-indexed vector tasks)]
          (pair! arms task n block
                 (if (= (odd? index) (contains? #{1 2} block)) order (reverse order))))))))
