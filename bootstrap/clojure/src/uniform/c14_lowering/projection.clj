(ns uniform.c14-lowering.projection
  (:require [uniform.lowering :as lowering]
            [uniform.c14-lowering.operations :as operations]
            [uniform.digest]))
(defn- sha256-hex [value] (operations/invoke :sha256-hex uniform.digest/sha256-hex value))
(defn- source-span [path index]
  (operations/invoke :source-span (fn [p i] {:source p :form-index i}) path index))
(defn artifact-base [configuration source-path source-text module source-overrides optimization-artifact diagnostics]
  (lowering/native-artifact-base configuration source-path source-text module source-overrides
                                 optimization-artifact diagnostics
                                 {:sha256-hex (fn [] sha256-hex) :source-span (fn [] source-span)}))
