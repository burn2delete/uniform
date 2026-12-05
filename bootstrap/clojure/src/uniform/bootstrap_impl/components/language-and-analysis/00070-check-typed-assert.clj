

(defn check-typed-assert!
  [node args]
  (uniform.types/check-native-assert!
   {:diagnostic! #'typed-diagnostic! :type-keywords #'type-keywords}
   node args))
