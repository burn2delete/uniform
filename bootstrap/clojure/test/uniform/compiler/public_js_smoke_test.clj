(ns uniform.compiler.public-js-smoke-test
  (:require [clojure.test :refer [deftest]]
            [uniform.compiler.public-js-acceptance :as public-js]))

(deftest public-js-compiler-smoke
  (public-js/run-smoke!))

(deftest public-js-stale-jar
  (public-js/run-stale-jar!))
