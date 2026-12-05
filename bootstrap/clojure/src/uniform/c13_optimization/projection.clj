(ns uniform.c13-optimization.projection
  (:require [uniform.optimization :as optimization]
            [uniform.c13-optimization.operations :as operations]
            [uniform.digest]))

(defn- sha256-hex [value]
  (operations/invoke :sha256-hex uniform.digest/sha256-hex value))

(defn artifact-base
  [configuration source-text module source-overrides domain-ir-artifact
   input-id contracts decisions diagnostics]
  (optimization/native-artifact-base configuration source-text module source-overrides domain-ir-artifact
                                     input-id contracts decisions diagnostics
                                     {:sha256-hex (fn [] sha256-hex)}))
