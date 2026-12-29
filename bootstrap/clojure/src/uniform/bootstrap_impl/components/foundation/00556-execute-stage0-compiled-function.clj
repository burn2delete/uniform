

(defn execute-stage0-compiled-function
  [plan callee args]
  (let [definition (get-in plan [:functions callee])
        params (:params definition)]
    (when-not definition
      (fail! "L2-UNKNOWN-CORE-FORM"
             "stage0 compiled plan references an unknown function"
             {:source-span {:source (get-in plan [:source :path])}
              :function callee
              :remediation "Regenerate the compiled plan from source."}))
    (when-not (= (count params) (count args))
      (fail-call-arity! "L2-FUNCTION-ARITY"
                        (:module plan)
                        callee
                        args
                        (count params)))
    (collection-order/with-validated-plan
      plan valid-stage2-comparison-plan?
      (fn []
        (collection-order/with-call
          #(execute-stage0-instructions plan (zipmap params args)
                                        (:instructions definition)))))))

(defn- valid-stage2-comparison-plan? [plan]
  (and (= :p15-s23-stage2-plan-emitter (get-in plan [:compiler :rule-source]))
       (= :uniform-source (get-in plan [:compiler :plan-assembly-owner]))
       (true? (get-in plan [:compiler :plan-assembly-invoked?]))
       (not (contains? plan :request))
       (= (:plan-id plan)
          (c4-artifact-id
           (c-backend-canonical-value
            (-> plan (dissoc :plan-id)
                (update :source dissoc :path)
                (update :module dissoc :source-path)))))))

(defn execute-stage0-compiled-plan
  [plan]
  (let [main-function (get-in plan [:functions (:entrypoint plan)])
        params (:params main-function)]
    (when-not main-function
      (fail! "L3-UNKNOWN-ALIAS"
             "stage0 compiled plan requires a main function"
             {:source-span {:source (get-in plan [:source :path])}
              :remediation "Regenerate the compiled plan from a module with main."}))
    (when-not (empty? params)
      (fail! "L2-MAIN-ARITY"
             "stage0 compiled main must take no arguments"
             {:source-span {:source (get-in plan [:source :path])}
              :params params
              :remediation "Use (defn main [] ...)."}))
    (stage0-output/capture
     (fn []
       (collection-order/with-validated-plan
         plan valid-stage2-comparison-plan?
         #(execute-stage0-instructions plan {} (:instructions main-function)))))))
