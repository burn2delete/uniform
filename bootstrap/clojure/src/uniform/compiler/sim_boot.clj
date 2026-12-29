(ns uniform.compiler.sim-boot
  "Boot-only, single-entry kernel profile. The C2 seed owns reading. Both
   children of every branch are checked before the Silicon projection."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [uniform.backend.js-scalar :as json]
            [uniform.bootstrap :as b]
            [uniform.reader :as reader]))

(def ^:private ports
  '[[pc I64] [octet I64] [ready Bool] [pending Bool]
    [epoch I64] [generation I64] [eventEpoch I64] [eventGeneration I64]])
(def ^:private port-types (into {} ports))
(def ^:private policy
  {:profile :kernel :target :silicon-i64 :safety :safe :exports '[step]
   :effects #{:memory/mmio :interrupt/register}
   :capabilities #{:hardware/mmio :hardware/interrupt}})
(def ^:private services #{:uart0 :timer0 :irq0})
;; The snapshot, ID cursor and saved return vector each use 128-bit words.
(def ^:private scratch-bytes (* 16 (+ 2 (count ports))))

(defn- refuse [at id reason]
  (throw (ex-info reason {:id id :source-span (:span at) :form-id (:form-id at)
                          :profile :kernel :target :silicon-i64
                          :module 'uniform.os.boot :remediation reason})))

(defn- header! [at]
  (let [[_ _ & clauses :as header] (:value at)]
    (when-not (and (list? header) (= '(ns uniform.os.boot) (take 2 header))
                   (every? #(and (list? %) (= 2 (count %))) clauses)
                   (= (count policy) (count clauses))
                   (= policy (into {} (map vec clauses)))
                   (vector? (second (first (filter #(= :exports (first %)) clauses)))))
      (refuse at "P7-AUTHORITY" "Use the boot entry and its exact kernel, target, safety and device declarations."))))

(defn- board! [at board]
  (when-not (and (map? board)
                 (= #{:platform :target :reset :irq :rom :scratch :uart :timer
                      :providers :effects :capabilities}
                    (set (keys board)))
                 (vector? (:rom board))
                 (= "uniform.sim-boot/1" (:platform board))
                 (= :silicon-i64 (:target board)) (= 0 (:reset board)) (= 2 (:irq board))
                 (= [0 4194304] (:rom board)))
    (refuse at "P7-ABI" "Supply the single-stream boot platform and both vectors."))
  (when-not (= services (:providers board))
    (refuse at "P7-MMIO" "Supply uart0, timer0 and irq0."))
  (doseq [key [:effects :capabilities]]
    (when-not (and (set? (board key)) (= (policy key) (board key)))
      (refuse at "P7-AUTHORITY" "Provide only the two effects and capabilities in the boot grant.")))
  (let [regions (mapv board [:scratch :uart :timer])]
    (when-not (every? #(and (vector? %) (= 2 (count %))
                            (every? integer? %)) regions)
      (refuse at "P7-ABI" "Use [byte-base byte-length] regions."))
    (let [[[base length] [uart size] [timer len]] regions]
      (when (< length scratch-bytes)
        (refuse at "P7-HIDDEN-ALLOC" "Reserve the complete input and interrupt frame."))
      (when-not (and (= base 68719476736) (zero? (mod length 16))
                     (<= (+' base length) uart) (= uart 68719476992) (= timer 68719477008)
                     (= size len 16))
        (refuse at "P7-MMIO" "Keep aligned scratch outside UMA64 and below the fixed device windows.")))))

(defn- condition! [at test]
  (let [i64? #(or (= 'I64 (port-types %))
                  (and (integer? %) (<= 0 % Long/MAX_VALUE)))]
    (cond
      (= 'Bool (port-types test)) [:flag test]
      (and (list? test) (= 3 (count test)) (= '= (first test))
           (every? i64? (rest test))) [:eq (second test) (last test)]
      :else (refuse at "P7-ABI" "Test a Boolean port or compare two I64 operands."))))

(def ^:private commands
  '{cpu/retry 256 cpu/wait 257 timer/ack 258 cpu/iret 259 cpu/halt 260})

(defn- leaf! [at form]
  (let [[op arg] form]
    (cond
      (and (commands op) (= 1 (count form))) [op]
      (and (= op 'uart/write) (= '(octet) (rest form))) [op arg]
      (and (= op 'timer/arm) (= 2 (count form))
           (integer? arg) (<= 1 arg 4294967295)) [op arg]
      (contains? #{'timer/ack 'timer/arm 'cpu/iret} op)
      (refuse at "P7-INTERRUPT" "Use a positive U32 arm interval or a zero-argument ack or return.")
      :else (refuse at "P7-ABI" "Use only typed boot operations. No host calls, recursion, allocation or implicit effects."))))

(defn- check-tree [nodes id]
  (let [{:keys [value kind children span] :as at} (nodes id)
        site {:origin id :bytes [(:byte-start span) (:byte-end span)]}]
    (when-not (= :list kind)
      (refuse at "P7-ABI" "Return a boot operation on every path."))
    (if (= 'if (first value))
      (do
        (when-not (= 4 (count value))
          (refuse at "P7-ABI" "Supply the condition and both arms."))
        (assoc site :branch (condition! (nodes (nth children 1)) (second value))
               :yes (check-tree nodes (nth children 2))
               :no (check-tree nodes (nth children 3))))
      (assoc site :return (leaf! at value)))))

(defn- max-tests [tree]
  (if (:branch tree)
    (inc (max (max-tests (:yes tree)) (max-tests (:no tree))))
    0))

(defn- instructions [tree]
  (if (:branch tree)
    (into (instructions (:yes tree)) (instructions (:no tree)))
    #{(first (:return tree))}))

;; This finite, call-free MIR has one typed branch or one tail command per
;; block. A leaf emits an intent. Only the device controller can commit it.
(defn- lower [{:keys [branch yes no return]}]
  (if branch
    (let [[test x y] branch]
      (str "(if " (case test :eq (str "(= " x " " y ")") :flag (str x))
           " " (lower yes) " " (lower no) ")"))
    (let [[op arg] return]
      (case op
        uart/write (str arg)
        timer/arm (str (+ 512 arg))
        (str (commands op))))))

(defn- module! [source]
  (let [path "boot/start.uform"
        {:keys [form-tree root-form-ids]}
        (reader/with-stage0-host-numeric-literals
          #(b/c2-reader-products-clojure-oracle path source b/standard-reader-options))
        nodes (into {} (map (juxt :form-id identity)) form-tree)
        [header entry] (mapv nodes root-form-ids)]
    (when-not (and (= 2 (count root-form-ids)) (= :list (:kind header)) (= :list (:kind entry)))
      (refuse header "P7-ABI" "Provide one namespace and one step definition."))
    (header! header)
    (let [[op name args :as definition] (:value entry)
          parameters (:children (nodes (nth (:children entry) 2 nil)))]
      (when-not (and (= 'defn op) (= 'step name) (= 4 (count definition))
                     (vector? args) (= args (mapv first ports))
                     (= (mapv (fn [[_ t]] {:type t}) ports)
                        (mapv #(:metadata (nodes %)) parameters)))
        (refuse entry "P7-ABI" "Use the typed, fixed-order boot input vector."))
      (doseq [{:keys [kind form-id] :as node} form-tree]
        (when (and (not (some #{form-id} parameters))
                   (or (= :metadata-wrapper kind) (seq (:generated-origin node))))
          (refuse node "P7-ABI" "Use literal declarations and the fixed boot forms.")))
      [entry (check-tree nodes (last (:children entry)))])))

(defn build
  "Check one actual source snapshot and board grant. No consumer-supplied IR."
  [source-path board]
  (let [source (b/read-uniform-source-text source-path)
        [entry mir] (module! source)]
    (board! entry board)
    (when-not (set/subset? '#{uart/write timer/arm timer/ack cpu/wait cpu/iret}
                           (instructions mir))
      (refuse entry "P7-INTERRUPT" "Provide serial, timer, wait, acknowledgement and interrupt return paths."))
    (let [silicon (str (lower mir) "\n")]
      {:format "uniform.sim-boot/1" :module "uniform.os.boot" :entry "step"
       :sourceSha256 (b/sha256-hex source)
       :compilerSha256 (b/sha256-hex (slurp (io/resource "uniform/compiler/sim_boot.clj") :encoding "UTF-8"))
       :projectionSha256 (b/sha256-hex silicon)
       :stages ["C2/seed" "resolve-boot-ports" "check-kernel-branches" "authorize-board" "lower-i64"]
       :policy policy :board board :inputs ports
       :frame {:maxTests (max-tests mir) :bytes scratch-bytes :savedWords 2 :inputWords (count ports)
               :reentrant false :allocation "static" :unsafe []}
       :mir mir :silicon silicon :deployable false})))

(defn read-board [path]
  (with-open [r (java.io.PushbackReader. (io/reader path :encoding "UTF-8"))]
    (let [end (Object.)
          read-form (fn []
                      (try (edn/read {:eof end} r)
                           (catch RuntimeException _
                             (refuse nil "P7-ABI" "Supply one well-formed EDN board map."))))
          board (read-form)]
      (when-not (and (map? board) (identical? end (read-form)))
        (refuse nil "P7-ABI" "Supply one board map."))
      board)))

(defn -main [& args]
  (try
    (when-not (= 2 (count args))
      (refuse nil "P7-ABI" "Use sim-boot start.uform boot.edn."))
    (println (json/json-source (build (first args) (read-board (second args)))))
    (catch clojure.lang.ExceptionInfo ex
      (binding [*out* *err*] (prn (ex-data ex)))
      (System/exit 2))))
