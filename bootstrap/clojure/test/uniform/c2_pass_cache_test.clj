(ns uniform.c2-pass-cache-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.string :as str]
            [uniform.c2-pass-cache :as cache]
            [uniform.pass-execution :as pass-execution])
  (:import [java.io IOException]
           [java.nio.channels ClosedByInterruptException]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files LinkOption OpenOption Path StandardOpenOption]
           [java.nio.file.attribute FileTime PosixFilePermissions]
           [java.util.concurrent CountDownLatch TimeUnit]))

(defn- delete-tree!
  [^Path root]
  (when (Files/exists root (make-array LinkOption 0))
    (with-open [paths (Files/walk root (make-array java.nio.file.FileVisitOption 0))]
      (doseq [path (reverse (vec (.toArray paths)))]
        (Files/deleteIfExists ^Path path)))))

(defmacro ^{:clj-kondo/lint-as 'clojure.core/fn} with-temporary-directory
  [[binding] & body]
  `(let [~binding (Files/createTempDirectory
                   "uniform-c2-pass-cache-test-"
                   (make-array java.nio.file.attribute.FileAttribute 0))]
     (try
       ~@body
       (finally
         (delete-tree! ~binding)))))

(defn- hash-id
  [value]
  (cache/canonical-content-id value))

(defn- with-different-owner
  [^java.nio.file.attribute.PosixFileAttributes attributes]
  (let [basic ^java.nio.file.attribute.BasicFileAttributes attributes
        owner (reify java.nio.file.attribute.UserPrincipal
                (getName [_] "different-cache-test-owner"))]
    (reify java.nio.file.attribute.PosixFileAttributes
      (owner [_] owner)
      (group [_] (.group attributes))
      (permissions [_] (.permissions attributes))
      (lastModifiedTime [_] (.lastModifiedTime basic))
      (lastAccessTime [_] (.lastAccessTime basic))
      (creationTime [_] (.creationTime basic))
      (isRegularFile [_] (.isRegularFile basic))
      (isDirectory [_] (.isDirectory basic))
      (isSymbolicLink [_] (.isSymbolicLink basic))
      (isOther [_] (.isOther basic))
      (size [_] (.size basic))
      (fileKey [_] (.fileKey basic)))))

(defn- key-request
  [snapshot]
  (let [bytes-hash (:bytes-hash snapshot)
        options {:retain-comments true
                 :enabled-features #{:standard-reader}
                 :extension-policy (hash-id :standard-reader-policy)}
        project-root-id (hash-id :project-root)
        relative-path "src/cache-fixture.uform"
        identity-inputs {:project-root-id project-root-id
                         :project-relative-path relative-path
                         :encoding :utf-8
                         :bytes-hash bytes-hash
                         :reader-options options
                         :enabled-features (:enabled-features options)
                         :extension-policy (:extension-policy options)}]
    {:source-unit
     {:source-id (hash-id identity-inputs)
      :bytes-hash bytes-hash
      :reader-options options
      :identity-inputs identity-inputs}
     :source-snapshot (select-keys snapshot [:bytes-hash :byte-count])
     :reader-policy {:reader-options options
                     :extension-policy (:extension-policy options)}
     :project-binding {:project-root-id project-root-id
                       :project-relative-path relative-path}
     :compiler-binding {:compiler-id (hash-id :compiler-v1)
                        :sh03-binding-id (hash-id :sh03-v1)
                        :adapter-contract
                        :uniform/sh03-to-c2-reader-products-v3}
     :pass-binding {:pass-contract-id (hash-id :c2-pass-v1)
                    :pass :c2-reader}
     :dependency-binding {:identity (hash-id :c2-no-dependencies)
                          :dependencies :not-consumed-at-c2}
     :build-effect-binding {:identity (hash-id :no-build-effects)
                            :effects #{}}
     :capability-binding {:identity (hash-id :no-capabilities)
                          :capabilities #{}}
     :facet-binding {:identity (hash-id (:enabled-features options))
                     :facets (:enabled-features options)}
     :profile-binding {:applicability :not-applicable-at-c2}
     :target-binding {:applicability :not-applicable-at-c2}
     :reader-selection-binding
     {:applicability :not-applicable-at-r2
      :identity
      (cache/canonical-content-id
       {:domain :uniform/c2-reader-selection-cache-binding-v1
        :applicability :not-applicable-at-r2})}
     :boundary-binding
     (let [base {:slice :SH-03
                 :owner :uniform-source
                 :adapter-contract :uniform/sh03-to-c2-reader-products-v3
                 :plan-binding-id (hash-id :sh03-plan-v1)
                 :semantic-value-table-contract-id
                 (hash-id :semantic-value-table-contract-v1)
                 :authenticated-envelope-contract-id
                 (hash-id :authenticated-envelope-contract-v1)
                 :target-source-reread? false
                 :uncredited-source-models
                 {:status :not-executed
                  :self-hosting-credit? false
                  :seed-retirement-credit? false
                  :release-credit? false}
                 :clojure-adapter-residual? true
                 :self-hosted? false}]
       (assoc base :identity
              (hash-id {:domain :uniform/c2-pass-cache-boundary-binding-v2
                        :binding base})))
     :path-provenance {:canonical-path (:canonical-path snapshot)}}))

(defn- accepted-artifact
  [payload]
  (let [base {:kind :uniform/stage0-c2-reader-document-artifact
              :status :accepted
              :diagnostics []
              :uniform-reader-boundary
              {:slice :SH-03
               :owner :uniform-source
               :adapter-contract :uniform/sh03-to-c2-reader-products-v3
               :target-source-reread? false
               :clojure-adapter-residual? true
               :self-hosted? false
               :payload payload}
              :value (with-meta (list 'cached payload) {:line 7})}]
    (assoc base :artifact-id
           (hash-id (assoc (dissoc base :value) :payload payload)))))

(defn- validation-ops
  [compute]
  {:current-binding {:compiler-id (hash-id :compiler-v1)
                     :pass-contract-id (hash-id :c2-pass-v1)
                     :sh03-binding-id (hash-id :sh03-v1)}
   :artifact-id-of :artifact-id
   :boundary-projection-id-of
   (fn [artifact]
     (hash-id {:domain :test-boundary-projection-v1
               :boundary (:uniform-reader-boundary artifact)}))
   :validate-artifact!
   (fn [artifact _entry _key]
     (when-not (and (= :uniform/stage0-c2-reader-document-artifact
                       (:kind artifact))
                    (= :accepted (:status artifact))
                    (empty? (:diagnostics artifact))
                    (= (:artifact-id artifact)
                       (hash-id (assoc (dissoc artifact :artifact-id :value)
                                       :payload
                                       (second (:value artifact))))))
       (throw (ex-info "artifact rejected" {:id "C16-STALE"})))
     artifact)
   :compute! compute})

(defn- private-var
  [symbol]
  (or (ns-resolve 'uniform.c2-pass-cache symbol)
      (throw (ex-info "missing C2 cache test seam" {:symbol symbol}))))

(defn- canonical-census
  [value]
  (let [encode-bytes (var-get (private-var 'encode-canonical-bytes))
        bytes (encode-bytes value {:reject-metadata? false} nil)]
    {:bytes (alength ^bytes bytes)}))

(defn- closed-capacity-ops
  [artifact calls compute]
  (let [boundary-id (hash-id :closed-capacity-boundary)]
    (assoc (validation-ops compute)
           :artifact-id-of :artifact-id
           :boundary-projection-id-of (constantly boundary-id)
           :validate-artifact!
           (fn [candidate _ _]
             (swap! calls inc)
             (when-not (and (identical? artifact candidate)
                            (= :uniform/stage0-c2-reader-document-artifact
                               (:kind candidate))
                            (= :accepted (:status candidate))
                            (empty? (:diagnostics candidate))
                            (= (:artifact-id artifact) (:artifact-id candidate)))
               (throw (ex-info "artifact rejected" {:id "C2-TEST"})))
             candidate))))

(defn- regular-file-count
  [^Path directory]
  (with-open [children (Files/list directory)]
    (count (filter #(Files/isRegularFile
                     ^Path % (make-array LinkOption 0))
                   (vec (.toArray children))))))

(defn- candidate-inventory
  [store]
  (into {}
        (map (fn [field] [field (regular-file-count (get store field))]))
        [:blobs :receipts :entries :staging]))

(defn- captured-throwable
  [thunk]
  (try
    (thunk)
    nil
    (catch Throwable error error)))

(defn- with-semantic-validation-trace
  [trace thunk]
  (let [invoke-var (private-var 'invoke-c2-semantic-validator!)
        invoke (var-get invoke-var)]
    (with-redefs-fn
      {invoke-var
       (fn [operations artifact entry legacy-key context]
         (swap! trace conj
                (assoc context
                       :artifact-id (:artifact-id artifact)
                       :object artifact
                       :object-tag (System/identityHashCode artifact)))
         (invoke operations artifact entry legacy-key context))}
      thunk)))

(defn- adapter-cache-key-id
  [legacy-key operations]
  (let [builder (var-get (private-var 'adapter-operations!))]
    (get-in (builder legacy-key operations nil :lookup)
            [:key :cache-key-id])))

(defn- captured-interruption
  [thunk]
  (try
    (thunk)
    nil
    (catch Throwable error
      {:error error
       :interrupted? (.isInterrupted (Thread/currentThread))})))

(deftest canonical-semantic-key-is-type-sensitive-and-path-scoped
  (testing "numeric types and collection order cannot alias"
    (is (not= (hash-id 1) (hash-id 1N)))
    (is (= (hash-id {:a 1 :b 2}) (hash-id {:b 2 :a 1})))
    (is (= (hash-id #{:a :b}) (hash-id #{:b :a}))))
  (testing "metadata, unsupported values, and nonfinite values fail closed"
    (doseq [value [(with-meta 'x {:line 1})
                   (Object.)
                   Double/NaN
                   Double/POSITIVE_INFINITY]]
      (is (= "C16-KEY"
             (:id (ex-data (try
                             (hash-id value)
                             nil
                             (catch clojure.lang.ExceptionInfo error error))))))))
  (with-temporary-directory [directory]
    (let [source-a (.resolve directory "a.uform")
          source-b (.resolve directory "b.uform")
          bytes (.getBytes "(ns cache.fixture)\n" StandardCharsets/UTF_8)
          _ (Files/write source-a bytes
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          _ (Files/write source-b bytes
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot-a (cache/source-snapshot! source-a)
          snapshot-b (cache/source-snapshot! source-b)
          request-a (key-request snapshot-a)
          request-b (assoc (key-request snapshot-b)
                           :source-unit (:source-unit request-a)
                           :source-snapshot (:source-snapshot request-a)
                           :reader-policy (:reader-policy request-a)
                           :project-binding (:project-binding request-a))
          key-a (cache/cache-key request-a)
          key-b (cache/cache-key request-b)]
      (is (= (:semantic-key-id key-a) (:semantic-key-id key-b)))
      (is (not= (:storage-key-id key-a) (:storage-key-id key-b))))))

(deftest source-snapshot-and-key-accept-more-than-the-former-source-quota
  (with-temporary-directory [directory]
    (let [source (.resolve directory "large-source.uform")
          bytes (byte-array 1048577)]
      (Files/write source bytes (into-array OpenOption
                                           [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE]))
      (let [snapshot (cache/source-snapshot! source)
            key (cache/cache-key (key-request snapshot))]
        (is (= :uniform/source-snapshot (:artifact snapshot)))
        (is (= (alength bytes) (:byte-count snapshot)))
        (is (java.util.Arrays/equals bytes (:bytes snapshot)))
        (is (not (contains? snapshot :maximum-source-bytes)))
        (is (= {:bytes-hash (:bytes-hash snapshot)
                :byte-count (alength bytes)}
               (get-in key [:semantic-preimage :source-snapshot])))
        (is (= (:semantic-key-id key)
               (cache/canonical-content-id (:semantic-preimage key))))))))

(deftest source-snapshot-preserves-links-and-owner-security
  (with-temporary-directory [directory]
    (let [source (.resolve directory "source.uform")
          link (.resolve directory "source-link.uform")
          hard-link (.resolve directory "source-hard.uform")]
      (Files/write source (.getBytes "12345" StandardCharsets/UTF_8)
                   (into-array OpenOption
                               [StandardOpenOption/CREATE_NEW
                                StandardOpenOption/WRITE]))
      (is (= 5 (:byte-count (cache/source-snapshot! source))))
      ;; Existing callers may pass an obsolete size argument during migration;
      ;; it is not an intake policy and cannot reject valid bytes.
      (is (= 5 (:byte-count (cache/bounded-source-snapshot! source 4))))
      (Files/createSymbolicLink link source
                                (make-array java.nio.file.attribute.FileAttribute 0))
      (is (= "C16-KEY"
             (:id (ex-data
                   (try
                     (cache/source-snapshot! link)
                     nil
                     (catch clojure.lang.ExceptionInfo error error))))))
      (Files/createLink hard-link source)
      (is (= "C16-KEY"
             (:id (ex-data
                   (try
                     (cache/source-snapshot! source)
                     nil
                     (catch clojure.lang.ExceptionInfo error error))))))
      (Files/delete hard-link)
      (let [secure-child-var
            (ns-resolve 'uniform.c2-pass-cache 'secure-child-attributes)
            original-secure-child (var-get secure-child-var)
            calls (atom 0)
            owner-change
            (try
              (with-redefs-fn
                {secure-child-var
                 (fn [directory relative]
                   (let [attributes
                         (original-secure-child directory relative)]
                     (if (= 2 (swap! calls inc))
                       (update attributes :posix with-different-owner)
                       attributes)))}
                #(cache/source-snapshot! source))
              nil
              (catch clojure.lang.ExceptionInfo error error))]
        (is (= "C16-KEY" (:id (ex-data owner-change)))))
      (is (= "C16-POLICY"
             (:id (ex-data
                   (try
                     (cache/open-local-store (.resolve directory "../escape"))
                     nil
                     (catch clojure.lang.ExceptionInfo error error)))))))))

(comment
  "Frozen legacy-v1 filesystem fixtures.  The compatibility API no longer
  executes these helpers; v1 bytes remain forensic-only and are never read or
  reinterpreted by the generic-v2 adapter."

(deftest persistent-store-misses-stores-and-hits-without-reexecution
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          calls (atom 0)
          artifact (accepted-artifact :first-run)
          first-store (cache/open-local-store directory)
          first-result
          (cache/lookup-or-compute!
           first-store key
           (validation-ops #(do (swap! calls inc) artifact)))
          fresh-store-instance (cache/open-local-store directory)
          second-result
          (cache/lookup-or-compute!
           fresh-store-instance key
           (validation-ops
            #(throw (ex-info "reader must not execute on hit"
                             {:id "CACHE-TRIPWIRE"}))))]
      (is (= 1 @calls))
      (is (= :stored (get-in first-result [:cache-evidence :status])))
      (is (true? (get-in first-result
                         [:cache-evidence :reader-executed?])))
      (is (= :hit (get-in second-result [:cache-evidence :status])))
      (is (false? (get-in second-result
                          [:cache-evidence :reader-executed?])))
      (is (true? (get-in second-result
                         [:cache-evidence :artifact-reused?])))
      (is (= artifact (:artifact second-result)))
      (is (= {:line 7} (meta (:value (:artifact second-result)))))
      (is (= 1 (get-in first-result
                       [:cache-evidence :post-publication-inventory
                        :entries :count])))
      (is (= 0 (get-in first-result
                       [:cache-evidence :post-publication-inventory
                        :staging :count])))
      (let [global-lock-var
            (ns-resolve 'uniform.c2-pass-cache 'with-global-store-lock)
            inventory-var
            (ns-resolve 'uniform.c2-pass-cache 'secure-store-inventory!)
            warmed-hit
            (with-redefs-fn
              {global-lock-var
               (fn [& _]
                 (throw (ex-info "warmed hit entered global admission"
                                 {:id "CACHE-GLOBAL-TRIPWIRE"})))
               inventory-var
               (fn [& _]
                 (throw (ex-info "warmed hit scanned full inventory"
                                 {:id "CACHE-INVENTORY-TRIPWIRE"})))}
              (fn []
                (cache/lookup!
                 fresh-store-instance key
                 (validation-ops (constantly nil)))))]
        (is (= :hit (get-in warmed-hit [:cache-evidence :status]))))
      (let [stale-boundary
            (cache/lookup!
             fresh-store-instance key
             (assoc (validation-ops (constantly nil))
                    :boundary-projection-id-of
                    (constantly (hash-id :different-boundary))))]
        (is (= :rejected
               (get-in stale-boundary [:cache-evidence :status])))
        (is (= "C16-STALE"
               (get-in stale-boundary
                       [:cache-evidence :contained-diagnostic]))))
      (doseq [path [(:root first-store) (:blobs first-store)
                    (:entries first-store) (:locks first-store)
                    (:staging first-store)]]
        (is (= "rwx------"
               (PosixFilePermissions/toString
                (Files/getPosixFilePermissions
                 path (make-array LinkOption 0))))))
      (with-open [paths (Files/walk (:root first-store)
                                    (make-array java.nio.file.FileVisitOption 0))]
        (doseq [path (filter #(Files/isRegularFile
                              ^Path % (make-array LinkOption 0))
                             (vec (.toArray paths)))]
          (is (= "rw-------"
                 (PosixFilePermissions/toString
                  (Files/getPosixFilePermissions
                   ^Path path (make-array LinkOption 0))))))))))

(deftest rejected-computations-and-corrupt-entries-are-never-published-or-reused
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          store (cache/open-local-store directory)
          rejection (try
                      (cache/lookup-or-compute!
                       store key
                       (validation-ops
                        #(throw (ex-info "reader rejection" {:id "C2-MAP"}))))
                      nil
                      (catch clojure.lang.ExceptionInfo error error))]
      (is (= "C2-MAP" (:id (ex-data rejection))))
      (is (empty? (filter #(str/ends-with? (str %) ".edn")
                          (file-seq (.toFile ^Path (:entries store))))))
      (cache/lookup-or-compute! store key
                                (validation-ops
                                 #(accepted-artifact :valid)))
      (let [entry (first (filter #(str/ends-with? (str %) ".edn")
                                 (file-seq (.toFile ^Path (:entries store)))))
            entry-path (.toPath entry)
            valid-text
            (String. (Files/readAllBytes entry-path)
                     StandardCharsets/UTF_8)
            unknown-schema-text
            (str/replace-first
             valid-text
             "[[:keyword nil \"schema-version\"] [:integer \"long\" \"1\"]]"
             "[[:keyword nil \"schema-version\"] [:integer \"long\" \"99\"]]")]
        (is (not= valid-text unknown-schema-text))
        (Files/write entry-path (.getBytes unknown-schema-text
                                           StandardCharsets/UTF_8)
                     (into-array OpenOption
                                 [StandardOpenOption/TRUNCATE_EXISTING
                                  StandardOpenOption/WRITE]))
        (let [unknown (cache/lookup! store key
                                     (validation-ops
                                      #(accepted-artifact :unused)))]
          (is (= :rejected (get-in unknown [:cache-evidence :status])))
          (is (= "C16-ENTRY"
                 (get-in unknown
                         [:cache-evidence :contained-diagnostic]))))
        (Files/write (.toPath entry) (.getBytes "not-canonical"
                                                StandardCharsets/UTF_8)
                     (into-array OpenOption
                                 [StandardOpenOption/TRUNCATE_EXISTING
                                  StandardOpenOption/WRITE]))
        (let [lookup (cache/lookup! store key
                                    (validation-ops
                                     #(accepted-artifact :unused)))
              repaired (cache/lookup-or-compute!
                        store key
                        (validation-ops
                         #(accepted-artifact :fresh-not-published)))]
          (is (= :rejected (get-in lookup [:cache-evidence :status])))
          (is (nil? (:artifact lookup)))
          (is (= :miss (get-in repaired [:cache-evidence :status])))
          (is (= :withheld
                 (get-in repaired [:cache-evidence :cache-publication])))
          (is (= :fresh-not-published
                 (second (:value (:artifact repaired))))))))))

(deftest concurrent-identical-writers-converge-and-conflicts-fail-closed
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          store-a (cache/open-local-store directory)
          store-b (cache/open-local-store directory)
          calls (atom 0)
          artifact (accepted-artifact :concurrent)
          run #(cache/lookup-or-compute!
                % key
                (validation-ops
                 (fn []
                   (swap! calls inc)
                   artifact)))
          first (future (run store-a))
          second (future (run store-b))
          results [@first @second]]
      (is (= 1 @calls))
      (is (= #{:stored :hit}
             (set (map #(get-in % [:cache-evidence :status]) results))))
      (let [conflict (try
                       (cache/store! store-a key
                                     (accepted-artifact :different)
                                     (validation-ops (constantly nil)))
                       nil
                       (catch clojure.lang.ExceptionInfo error error))]
        (is (= "C16-ENTRY" (:id (ex-data conflict)))))
      (is (empty?
           @(var-get
             (ns-resolve 'uniform.c2-pass-cache
                         'in-process-key-locks)))))))

(deftest different-key-misses-compute-concurrently
  (with-temporary-directory [directory]
    (let [source-a (.resolve directory "a.uform")
          source-b (.resolve directory "b.uform")
          _ (Files/write source-a (.getBytes "(ns cache.a)\n"
                                             StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          _ (Files/write source-b (.getBytes "(ns cache.b)\n"
                                             StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key-a (cache/cache-key
                 (key-request (cache/source-snapshot! source-a)))
          key-b (cache/cache-key
                 (key-request (cache/source-snapshot! source-b)))
          store-a (cache/open-local-store directory)
          store-b (cache/open-local-store directory)
          started-a (promise)
          started-b (promise)
          compute
          (fn [mine peer payload]
            (fn []
              (deliver mine true)
              (when (= ::timeout (deref peer 2000 ::timeout))
                (throw (ex-info "different-key compute was serialized"
                                {:id "CACHE-CONCURRENCY"})))
              (accepted-artifact payload)))
          result-a
          (future
            (cache/lookup-or-compute!
             store-a key-a
             (validation-ops (compute started-a started-b :a))))
          result-b
          (future
            (cache/lookup-or-compute!
             store-b key-b
             (validation-ops (compute started-b started-a :b))))]
      (is (= :stored (get-in @result-a [:cache-evidence :status])))
      (is (= :stored (get-in @result-b [:cache-evidence :status])))
      (is (realized? started-a))
      (is (realized? started-b)))))

(deftest filesystem-and-decoder-adversaries-fail-closed
  (testing "an unsafe base permission policy is rejected before store creation"
    (with-temporary-directory [directory]
      (Files/setPosixFilePermissions
       directory (PosixFilePermissions/fromString "rwxrwxrwx"))
      (is (= "C16-POLICY"
             (:id
              (ex-data
               (try
                 (cache/open-local-store directory)
                 nil
                 (catch clojure.lang.ExceptionInfo error error))))))))
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          store (cache/open-local-store directory)
          artifact (accepted-artifact :adversarial)
          ops (validation-ops (constantly artifact))]
      (cache/lookup-or-compute! store key ops)
      (testing "a replaced entries parent is caught by its pinned identity"
        (let [entries (:entries store)
              saved (.resolve ^Path (:root store) "entries-saved")
              attacker (.resolve directory "attacker-entries")]
          (Files/createDirectory
           attacker
           (into-array
            java.nio.file.attribute.FileAttribute
            [(PosixFilePermissions/asFileAttribute
              (PosixFilePermissions/fromString "rwx------"))]))
          (Files/move entries saved (make-array java.nio.file.CopyOption 0))
          (Files/createSymbolicLink
           entries attacker
           (make-array java.nio.file.attribute.FileAttribute 0))
          (try
            (is (= "C16-POLICY"
                   (:id
                    (ex-data
                     (try
                       (cache/lookup! store key ops)
                       nil
                       (catch clojure.lang.ExceptionInfo error error))))))
            (finally
              (Files/delete entries)
              (Files/move saved entries
                          (make-array java.nio.file.CopyOption 0))))))
      (testing "deep canonical-looking EDN is rejected before re-rendering"
        (let [entry (first (filter #(str/ends-with? (str %) ".edn")
                                   (file-seq
                                    (.toFile ^Path (:entries store)))))
              nested (reduce (fn [inner _]
                               (str "[:vector [" inner "]]"))
                             "[:nil]" (range 900))]
          (Files/write (.toPath entry)
                       (.getBytes nested StandardCharsets/UTF_8)
                       (into-array OpenOption
                                   [StandardOpenOption/TRUNCATE_EXISTING
                                    StandardOpenOption/WRITE]))
          (let [result (cache/lookup! store key ops)]
            (is (= :rejected (get-in result [:cache-evidence :status])))
            (is (= "C16-ENTRY"
                   (get-in result
                           [:cache-evidence :contained-diagnostic])))))))))

(deftest bootstrap-parent-swap-cannot-redirect-cache-directory-publication
  (with-temporary-directory [directory]
    (let [parent (.getParent directory)
          saved (.resolve parent
                          (str "saved-" (java.util.UUID/randomUUID)))
          attacker (Files/createTempDirectory
                    "uniform-c2-cache-attacker-"
                    (make-array java.nio.file.attribute.FileAttribute 0))
          move-var
          (ns-resolve 'uniform.c2-pass-cache 'secure-directory-move!)
          original-move (var-get move-var)
          swapped? (atom false)]
      (try
        (let [error
              (try
                (with-redefs-fn
                  {move-var
                   (fn [& arguments]
                     (when (compare-and-set! swapped? false true)
                       (Files/move directory saved
                                   (make-array java.nio.file.CopyOption 0))
                       (Files/createSymbolicLink
                        directory attacker
                        (make-array java.nio.file.attribute.FileAttribute 0)))
                     (apply original-move arguments))}
                  #(cache/open-local-store directory))
                nil
                (catch clojure.lang.ExceptionInfo error error))]
          (is (= "C16-POLICY" (:id (ex-data error))))
          (is (false? (Files/exists
                       (.resolve attacker ".cpcache")
                       (make-array LinkOption 0))))
          (is (true? (Files/exists
                      (.resolve saved ".cpcache")
                      (make-array LinkOption 0)))))
        (finally
          (when (Files/isSymbolicLink directory)
            (Files/delete directory))
          (when (Files/exists saved (make-array LinkOption 0))
            (Files/move saved directory
                        (make-array java.nio.file.CopyOption 0)))
          (delete-tree! attacker))))))

(deftest bounded-store-policy-rejects-unrecognized-files
  (with-temporary-directory [directory]
    (let [store (cache/open-local-store directory)
          unexpected (.resolve ^Path (:entries store) "unexpected")]
      (Files/write unexpected (byte-array 0)
                   (into-array OpenOption
                               [StandardOpenOption/CREATE_NEW
                                StandardOpenOption/WRITE]))
      (Files/setPosixFilePermissions
       unexpected (PosixFilePermissions/fromString "rw-------"))
      (let [source (.resolve directory "cache.uform")
            _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                             StandardCharsets/UTF_8)
                           (into-array OpenOption
                                       [StandardOpenOption/CREATE_NEW
                                        StandardOpenOption/WRITE]))
            snapshot (cache/source-snapshot! source)
            key (cache/cache-key (key-request snapshot))
            error (try
                    (cache/lookup! store key
                                   (validation-ops (constantly nil)))
                    nil
                    (catch clojure.lang.ExceptionInfo error error))]
        (is (= "C16-POLICY" (:id (ex-data error))))
        (is (= {:maximum-entry-count 4096
                :maximum-blob-count 4096
                :maximum-lock-count 4097
                :maximum-staging-count 1
                :maximum-aggregate-bytes (* 256 1024 1024)}
               (:store-policy store)))))))

(deftest durable-directory-bootstrap-and-blob-first-publication-order
  (with-temporary-directory [directory]
    (let [directory-forces (atom [])
          secure-force-var
          (ns-resolve 'uniform.c2-pass-cache 'secure-fsync-directory!)
          original-secure-force (var-get secure-force-var)
          secure-self
          (var-get (ns-resolve 'uniform.c2-pass-cache
                               'secure-self-attributes))
          store
          (with-redefs-fn
            {secure-force-var
             (fn [secure-directory]
               (swap! directory-forces conj
                      (.fileKey (:basic
                                 (secure-self secure-directory))))
               (original-secure-force secure-directory))}
            #(cache/open-local-store directory))]
      (let [path-file-key
            (fn [path]
              (.fileKey
               (Files/readAttributes
                ^Path path java.nio.file.attribute.BasicFileAttributes
                (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))))
            label-by-file-key
            {(path-file-key (:base store)) :base
             (path-file-key (:cpcache store)) :cpcache
             (path-file-key (:compiler-pass store)) :compiler-pass
             (path-file-key (:root store)) :root}]
        (is (= [:base :base :cpcache :compiler-pass
                :root :root :root :root]
               (keep label-by-file-key @directory-forces))))
      (let [source (.resolve directory "cache.uform")
            _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                             StandardCharsets/UTF_8)
                           (into-array OpenOption
                                       [StandardOpenOption/CREATE_NEW
                                        StandardOpenOption/WRITE]))
            snapshot (cache/source-snapshot! source)
            key (cache/cache-key (key-request snapshot))
            path-file-key
            (fn [path]
              (.fileKey
               (Files/readAttributes
                ^Path path java.nio.file.attribute.BasicFileAttributes
                (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))))
            label-by-file-key
            {(path-file-key (:locks store)) :locks
             (path-file-key (:blobs store)) :blobs
             (path-file-key (:entries store)) :entries
             (path-file-key (:staging store)) :staging}
            secure-forces (atom [])
            result
            (with-redefs-fn
              {secure-force-var
               (fn [secure-directory]
                 (swap! secure-forces conj
                        (get label-by-file-key
                             (.fileKey (:basic
                                        (secure-self secure-directory))))))}
              (fn []
                (cache/lookup-or-compute!
                 store key
                 (validation-ops
                  #(accepted-artifact :durable-publication)))))]
        (is (= :stored (get-in result [:cache-evidence :status])))
        (is (= 4097 (get-in store [:store-policy :maximum-lock-count])))
        (is (= [:locks :locks
                :staging :staging :blobs
                :staging :staging :entries]
               @secure-forces))))))

(deftest staged-publication-failure-cleans-and-crash-residue-recovers
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          store (cache/open-local-store directory)
          move-var (ns-resolve 'uniform.c2-pass-cache
                               'secure-publish-move!)
          injected
          (try
            (with-redefs-fn
              {move-var
               (fn [& _]
                 (throw (ex-info "precommit failpoint"
                                 {:id "CACHE-PRECOMMIT"})))}
              #(cache/lookup-or-compute!
                store key
                (validation-ops
                 (fn [] (accepted-artifact :precommit)))))
            nil
            (catch clojure.lang.ExceptionInfo error error))]
      (is (= "CACHE-PRECOMMIT" (:id (ex-data injected))))
      (is (empty? (seq (.list (.toFile ^Path (:staging store))))))
      (let [stored
            (cache/lookup-or-compute!
             store key
             (validation-ops
              (fn [] (accepted-artifact :precommit))))
            residue
            (.resolve ^Path (:staging store)
                      ".stage-00000000-0000-0000-0000-000000000000.tmp")]
        (is (= :stored (get-in stored [:cache-evidence :status])))
        (Files/write residue (.getBytes "crash" StandardCharsets/UTF_8)
                     (into-array OpenOption
                                 [StandardOpenOption/CREATE_NEW
                                  StandardOpenOption/WRITE]))
        (Files/setPosixFilePermissions
         residue (PosixFilePermissions/fromString "rw-------"))
        (let [second-source (.resolve directory "second.uform")
              _ (Files/write second-source
                             (.getBytes "(ns cache.second)\n"
                                        StandardCharsets/UTF_8)
                             (into-array OpenOption
                                         [StandardOpenOption/CREATE_NEW
                                          StandardOpenOption/WRITE]))
              second-key
              (cache/cache-key
               (key-request
                (cache/source-snapshot! second-source)))]
          (is (= :miss
                 (get-in (cache/lookup!
                          store second-key
                          (validation-ops (constantly nil)))
                         [:cache-evidence :status]))))
        (is (= :hit
               (get-in (cache/lookup!
                        store key (validation-ops (constantly nil)))
                       [:cache-evidence :status])))
        (is (false? (Files/exists residue (make-array LinkOption 0))))))))

(deftest fatal-validation-errors-propagate-and-release-local-locks
  (with-temporary-directory [directory]
    (let [source (.resolve directory "cache.uform")
          _ (Files/write source (.getBytes "(ns cache.fixture)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          store (cache/open-local-store directory)
          artifact (accepted-artifact :fatal-tripwire)
          ops (validation-ops (constantly artifact))]
      (cache/lookup-or-compute! store key ops)
      (is (thrown? ThreadDeath
                   (cache/lookup!
                    store key
                    (assoc ops :validate-artifact!
                           (fn [& _] (throw (ThreadDeath.)))))))
      (is (= :hit (get-in (cache/lookup! store key ops)
                          [:cache-evidence :status])))
      (is (empty?
           @(var-get
             (ns-resolve 'uniform.c2-pass-cache
                         'in-process-key-locks)))))))

)

(deftest generic-v2-adapter-preserves-c2-results-and-ignores-v1
  (with-temporary-directory [directory]
    (let [source (.resolve directory "adapter.uform")
          _ (Files/write source (.getBytes "(ns adapter)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot (cache/source-snapshot! source)
          key (cache/cache-key (key-request snapshot))
          artifact (accepted-artifact :adapter)
          calls (atom 0)
          ops (validation-ops #(do (swap! calls inc) artifact))
          v1 (.resolve directory ".cpcache/compiler-pass/v1")
          _ (Files/createDirectories
             v1 (make-array java.nio.file.attribute.FileAttribute 0))
          sentinel (.resolve v1 "forensic-only.bin")
          sentinel-bytes (.getBytes "legacy-v1-must-not-be-read"
                                    StandardCharsets/UTF_8)
          _ (Files/write sentinel sentinel-bytes
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          store (cache/open-local-store directory)
          miss (cache/lookup! store key ops)
          stored (cache/lookup-or-compute! store key ops)
          hit (cache/lookup-or-compute!
               store key (assoc ops :compute!
                                #(throw (ex-info "producer reran" {}))))]
      (is (= ".cpcache/compiler-pass/v2"
             (:storage-root (cache/cache-contract))))
      (is (= :miss (get-in miss [:cache-evidence :status])))
      (is (= :stored (get-in stored [:cache-evidence :status])))
      (is (= :hit (get-in hit [:cache-evidence :status])))
      (is (= 1 @calls))
      (is (= artifact (:artifact stored) (:artifact hit)))
      (is (= {:line 7} (meta (:value (:artifact hit)))))
      (is (= :uniform/c2-local-pass-cache-evidence
             (get-in hit [:cache-evidence :artifact])))
      (is (false? (get-in hit [:cache-evidence :reader-executed?])))
      (is (true? (get-in hit [:cache-evidence :artifact-reused?])))
      (is (java.util.Arrays/equals
           sentinel-bytes (Files/readAllBytes sentinel)))
      (is (Files/isDirectory (.resolve directory
                                       ".cpcache/compiler-pass/v2")
                             (make-array LinkOption 0))))))

(deftest generic-v2-adapter-binds-current-c2-producer-policy
  (with-temporary-directory [directory]
    (let [source (.resolve directory "binding.uform")
          _ (Files/write source (.getBytes "(ns binding)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact-a (accepted-artifact :binding-a)
          artifact-b (accepted-artifact :binding-b)
          calls (atom [])
          base-ops (validation-ops #(do (swap! calls conj :a) artifact-a))
          changed-ops
          (assoc (validation-ops #(do (swap! calls conj :b) artifact-b))
                 :current-binding
                 (assoc (:current-binding base-ops)
                        :compiler-id (hash-id :compiler-v2)))
          store (cache/open-local-store directory)
          first-result (cache/lookup-or-compute! store key base-ops)
          changed-result (cache/lookup-or-compute! store key changed-ops)
          warm-result (cache/lookup-or-compute!
                       store key
                       (assoc changed-ops :compute!
                              #(throw (ex-info "changed producer reran" {}))))]
      (is (= [:a :b] @calls))
      (is (= :stored (get-in first-result [:cache-evidence :status])))
      (is (= :stored (get-in changed-result [:cache-evidence :status])))
      (is (= :hit (get-in warm-result [:cache-evidence :status])))
      (is (= artifact-b (:artifact warm-result)))
      (is (not= (get-in first-result [:cache-evidence :artifact-id])
                (get-in changed-result [:cache-evidence :artifact-id])))
      (is (not= (get-in first-result [:cache-evidence :entry-id])
                (get-in changed-result [:cache-evidence :entry-id]))))))

(deftest generic-v2-adapter-corruption-is-rejected-and-not-replaced
  (with-temporary-directory [directory]
    (let [source (.resolve directory "corrupt.uform")
          _ (Files/write source (.getBytes "(ns corrupt)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :corrupt)
          calls (atom 0)
          ops (validation-ops #(do (swap! calls inc) artifact))
          store (cache/open-local-store directory)
          _ (cache/lookup-or-compute! store key ops)
          entry-path
          (with-open [entries (Files/list (:entries store))]
            (first (vec (.toArray entries))))
          corrupt-bytes (.getBytes "[:corrupt]" StandardCharsets/UTF_8)
          _ (Files/write ^Path entry-path corrupt-bytes
                         (into-array OpenOption
                                     [StandardOpenOption/TRUNCATE_EXISTING
                                      StandardOpenOption/WRITE]))
          rejected (cache/lookup! store key ops)
          withheld (cache/lookup-or-compute! store key ops)]
      (is (= :rejected (get-in rejected [:cache-evidence :status])))
      (is (= :miss (get-in withheld [:cache-evidence :status])))
      (is (= :withheld
             (get-in withheld [:cache-evidence :cache-publication])))
      (is (= artifact (:artifact withheld)))
      (is (= 2 @calls))
      (is (java.util.Arrays/equals
           corrupt-bytes (Files/readAllBytes ^Path entry-path))))))

(deftest generic-v2-adapter-direct-store-mints-a-current-receipt
  (with-temporary-directory [directory]
    (let [source (.resolve directory "store.uform")
          _ (Files/write source (.getBytes "(ns store)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :direct-store)
          ops (validation-ops (constantly artifact))
          store (cache/open-local-store directory)
          stored (cache/store! store key artifact ops)
          hit (cache/lookup! store key ops)]
      (is (= :stored (get-in stored [:cache-evidence :status])))
      (is (= :published
             (get-in stored [:cache-evidence :blob-publication])))
      (is (= :published
             (get-in stored [:cache-evidence :entry-publication])))
      (is (= :hit (get-in hit [:cache-evidence :status])))
      (is (= artifact (:artifact hit)))
      (is (string? (get-in stored [:cache-evidence :entry-id])))
      (is (false? (get-in stored [:cache-evidence :release-authority?])))
      (is (false? (get-in stored [:cache-evidence :proof-authority?]))))))

(deftest generic-v2-adapter-same-key-concurrency-executes-one-c2-producer
  (with-temporary-directory [directory]
    (let [source (.resolve directory "concurrent.uform")
          _ (Files/write source (.getBytes "(ns concurrent)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :concurrent)
          calls (atom 0)
          validations (atom [])
          ready (CountDownLatch. 2)
          start (CountDownLatch. 1)
          store (cache/open-local-store directory)
          ops (validation-ops
               #(do (swap! calls inc)
                    (Thread/sleep 100)
                    artifact))
          expected-cache-key-id (adapter-cache-key-id key ops)
          task (fn []
                 (.countDown ready)
                 (.await start 10 TimeUnit/SECONDS)
                 (cache/lookup-or-compute! store key ops))
          {:keys [ready? results]}
          (with-semantic-validation-trace
           validations
           (fn []
             (let [left (future (task))
                   right (future (task))
                   ready? (.await ready 10 TimeUnit/SECONDS)]
               (.countDown start)
               {:ready? ready?
                :results [(deref left 30000 ::timeout)
                          (deref right 30000 ::timeout)]})))
          by-status (into {} (map (juxt #(get-in % [:cache-evidence :status])
                                        identity)
                                  results))
          by-role (into {} (map (juxt :validation-role identity)
                                @validations))]
      (is ready?)
      (is (not-any? #{::timeout} results))
      (is (= #{:hit :stored} (set (keys by-status))))
      (is (= 1 @calls))
      (is (= #{:fresh-requested-artifact :requested-retained-artifact}
             (set (keys by-role))))
      (is (= [expected-cache-key-id]
             (distinct (map :requested-cache-key-id @validations))))
      (is (= [(:artifact-id artifact)]
             (distinct (map :artifact-id @validations))))
      (is (identical? artifact
                      (get-in by-role
                              [:fresh-requested-artifact :object])))
      (is (identical?
           (get-in by-status [:hit :artifact])
           (get-in by-role [:requested-retained-artifact :object])))
      (is (not (identical?
                (get-in by-role [:fresh-requested-artifact :object])
                (get-in by-role [:requested-retained-artifact :object]))))
      (is (= 2 (count (distinct (map :object-tag @validations))))))))

(deftest c2-semantic-validation-trace-separates-requested-and-recovery-roles
  (with-temporary-directory [directory]
    (let [source-a (.resolve directory "trace-a.uform")
          _ (Files/write source-a (.getBytes "(ns trace.a)\n"
                                              StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          snapshot-a (cache/source-snapshot! source-a)
          request-a (key-request snapshot-a)
          key-a (cache/cache-key request-a)
          key-b (cache/cache-key
                 (assoc-in request-a [:compiler-binding :compiler-id]
                           (hash-id :compiler-v2)))
          artifact-a (accepted-artifact :trace-a)
          artifact-b (accepted-artifact :trace-b)
          store (cache/open-local-store directory)
          ops-a (validation-ops (constantly artifact-a))
          ops-b (validation-ops (constantly artifact-b))
          requested-cache-key-id (adapter-cache-key-id key-b ops-b)
          fresh-trace (atom [])
          fresh-result
          (with-semantic-validation-trace
            fresh-trace
            #(cache/lookup-or-compute! store key-a ops-a))
          requested-trace (atom [])
          requested-result
          (with-semantic-validation-trace
            requested-trace #(cache/lookup! store key-a ops-a))
          _ (cache/lookup-or-compute! store key-b ops-b)
          direct-root (.resolve directory "direct")
          _ (Files/createDirectory
             direct-root
             (make-array java.nio.file.attribute.FileAttribute 0))
          direct-store (cache/open-local-store direct-root)
          direct-trace (atom [])
          direct-result
          (with-semantic-validation-trace
            direct-trace #(cache/store! direct-store key-b artifact-b ops-b))
          invalid-trace (atom [])
          invalid-error
          (with-semantic-validation-trace
            invalid-trace
            #(captured-throwable
              (fn []
                (cache/lookup-or-compute!
                 store (assoc key-b :semantic-key-id (hash-id :wrong))
                 ops-b))))]
      (is (= :stored (get-in fresh-result [:cache-evidence :status])))
      (is (= :hit (get-in requested-result [:cache-evidence :status])))
      (is (= :stored (get-in direct-result [:cache-evidence :status])))
      (is (= [:fresh-requested-artifact]
             (mapv :validation-role @fresh-trace)))
      (is (= [:requested-retained-artifact]
             (mapv :validation-role @requested-trace)))
      (is (= [:direct-store-artifact]
             (mapv :validation-role @direct-trace)))
      (is (identical? (:artifact requested-result)
                      (:object (first @requested-trace))))
      (is (= "C16-STALE" (:id (ex-data invalid-error))))
      (is (empty? @invalid-trace))

      (let [rejected-root (.resolve directory "rejected-entry")
            _ (Files/createDirectory
               rejected-root
               (make-array java.nio.file.attribute.FileAttribute 0))
            rejected-store (cache/open-local-store rejected-root)
            retained (accepted-artifact :trace-retained)
            replacement (accepted-artifact :trace-replacement)
            seed-ops (validation-ops (constantly retained))
            _ (cache/lookup-or-compute!
               rejected-store key-a seed-ops)
            entry-path
            (with-open [entries (Files/list (:entries rejected-store))]
              (first (vec (.toArray entries))))
            corrupt (.getBytes "[:corrupt]" StandardCharsets/UTF_8)
            _ (Files/write ^Path entry-path corrupt
                           (into-array OpenOption
                                       [StandardOpenOption/TRUNCATE_EXISTING
                                        StandardOpenOption/WRITE]))
            replacement-ops (validation-ops (constantly replacement))
            replacement-key-id
            (adapter-cache-key-id key-a replacement-ops)
            rejected-trace (atom [])
            rejected-result
            (with-semantic-validation-trace
              rejected-trace
              #(cache/lookup-or-compute!
                rejected-store key-a replacement-ops))]
        (is (= :miss (get-in rejected-result [:cache-evidence :status])))
        (is (= :withheld
               (get-in rejected-result
                       [:cache-evidence :cache-publication])))
        (is (= "C16-ENTRY"
               (get-in rejected-result
                       [:cache-evidence :rejected-entry-evidence
                        :contained-diagnostic])))
        (is (identical? replacement (:artifact rejected-result)))
        (is (= [:fresh-requested-artifact]
               (mapv :validation-role @rejected-trace)))
        (is (= [replacement-key-id]
               (mapv :requested-cache-key-id @rejected-trace)))
        (is (= [(:artifact-id replacement)]
               (mapv :artifact-id @rejected-trace))))

      ;; Exercise the adapter's existing recovery role with A's fully retained
      ;; envelope, then request B. The distinct A object and id cannot satisfy
      ;; B's requested-hit obligation.
      (let [builder (var-get (private-var 'adapter-operations!))
            adapted-a (builder key-a ops-a nil :lookup)
            adapted-b (builder key-b ops-b nil :lookup)
            generic-lookup! (requiring-resolve 'uniform.pass-cache/lookup!)
            envelope-a
            (:artifact
             (generic-lookup! store (:key adapted-a)
                              (:operations adapted-a)))
            recovery-validator
            (get-in adapted-b [:operations :validate-artifact!])
            recovery-trace (atom [])
            result (with-semantic-validation-trace
                     recovery-trace
                     #(do
                        (recovery-validator envelope-a nil (:key adapted-a))
                        (cache/lookup! store key-b ops-b)))
            requested (filter #(= :requested-retained-artifact
                                  (:validation-role %))
                              @recovery-trace)
            recovered (filter #(= :recovery-artifact
                                  (:validation-role %))
                              @recovery-trace)]
        (is (= :hit (get-in result [:cache-evidence :status])))
        (is (= 1 (count requested)))
        (is (= 1 (count recovered)))
        (is (every? #(= requested-cache-key-id
                        (:requested-cache-key-id %))
                    @recovery-trace))
        (is (= (:artifact-id artifact-b) (:artifact-id (first requested))))
        (is (some #(= (:artifact-id artifact-a) (:artifact-id %)) recovered))
        (is (identical? (:artifact result) (:object (first requested))))
        (is (every? #(not (identical? (:artifact result) (:object %)))
                    recovered))))))

(deftest requested-hit-binding-rejects-replacement-and-post-validation-mutation
  (with-temporary-directory [directory]
    (let [source (.resolve directory "identity.uform")
          _ (Files/write source (.getBytes "(ns identity)\n"
                                            StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          retained (accepted-artifact :retained-identity)
          fresh (accepted-artifact :fresh-after-rejected-hit)
          store (cache/open-local-store directory)
          base (validation-ops (constantly retained))
          _ (cache/lookup-or-compute! store key base)
          validate (:validate-artifact! base)
          replacement-ops
          (assoc base
                 :compute! (constantly fresh)
                 :validate-artifact!
                 (fn [artifact entry cache-key]
                   (validate artifact entry cache-key)
                   (if entry (into {} artifact) artifact)))
          replacement-lookup (cache/lookup! store key replacement-ops)
          replacement-trace (atom [])
          repaired
          (with-semantic-validation-trace
            replacement-trace
            #(cache/lookup-or-compute! store key replacement-ops))]
      (is (= :rejected
             (get-in replacement-lookup [:cache-evidence :status])))
      (is (= "C16-STALE"
             (get-in replacement-lookup
                     [:cache-evidence :contained-diagnostic])))
      (is (nil? (:artifact replacement-lookup)))
      (is (= :miss (get-in repaired [:cache-evidence :status])))
      (is (= :withheld
             (get-in repaired [:cache-evidence :cache-publication])))
      (is (identical? fresh (:artifact repaired)))
      (is (= [:requested-retained-artifact :fresh-requested-artifact]
             (mapv :validation-role @replacement-trace)))
      (is (not (identical? (:object (first @replacement-trace))
                           (:artifact repaired))))

      ;; Let the requested binding close successfully, then make the next
      ;; generic identity read fail. The fresh fallback must clear that stale
      ;; binding before producing and must return only its own carrier object.
      (let [artifact-id-calls (atom 0)
            post-binding-ops
            (assoc base
                   :compute! (constantly fresh)
                   :artifact-id-of
                   (fn [artifact]
                     (if (= 3 (swap! artifact-id-calls inc))
                       (hash-id :post-binding-rejection)
                       (:artifact-id artifact))))
            post-binding-trace (atom [])
            post-binding-result
            (with-semantic-validation-trace
              post-binding-trace
              #(cache/lookup-or-compute! store key post-binding-ops))]
        (is (= :miss
               (get-in post-binding-result [:cache-evidence :status])))
        (is (= :withheld
               (get-in post-binding-result
                       [:cache-evidence :cache-publication])))
        (is (identical? fresh (:artifact post-binding-result)))
        (is (= [:requested-retained-artifact :fresh-requested-artifact]
               (mapv :validation-role @post-binding-trace)))
        (is (not (identical?
                  (:object (first @post-binding-trace))
                  (:artifact post-binding-result)))))

      (let [mutation-root (.resolve directory "mutation")
            _ (Files/createDirectory
               mutation-root
               (make-array java.nio.file.attribute.FileAttribute 0))
            mutation-store (cache/open-local-store mutation-root)
            mutable-artifact (accepted-artifact (byte-array [(byte 1)
                                                              (byte 2)]))
            seed-ops (validation-ops (constantly mutable-artifact))
            _ (cache/lookup-or-compute! mutation-store key seed-ops)
            captured (atom nil)
            boundary-calls (atom 0)
            validate-seed (:validate-artifact! seed-ops)
            boundary-seed (:boundary-projection-id-of seed-ops)
            mutation-ops
            (assoc seed-ops
                   :validate-artifact!
                   (fn [artifact entry cache-key]
                     (validate-seed artifact entry cache-key)
                     (when entry (reset! captured artifact))
                     artifact)
                   :boundary-projection-id-of
                   (fn [artifact]
                     (let [call (swap! boundary-calls inc)]
                       ;; Call 1 precedes semantic validation, call 2 closes
                       ;; the binding, and call 3 is generic post-validation
                       ;; receipt processing. Mutate only after the binding.
                       (when (and (= 3 call) @captured)
                         (aset-byte ^bytes (second (:value @captured))
                                    0 (byte 9)))
                       (boundary-seed artifact))))
            mutation-error
            (captured-throwable
             (fn []
               (cache/lookup! mutation-store key mutation-ops)))]
        (is (instance? clojure.lang.ExceptionInfo mutation-error))
        (is (= "C16-STALE" (:id (ex-data mutation-error))))
        (is (= "requested C2 hit binding changed after validation"
               (.getMessage mutation-error)))
        (is (some? @captured))))))

(deftest generic-v2-adapter-preserves-opaque-c2-size-and-depth-profile
  (with-temporary-directory [directory]
    (let [large-source (.resolve directory "large.uform")
          deep-source (.resolve directory "deep.uform")
          _ (Files/write large-source (.getBytes "(ns large)\n"
                                                      StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          _ (Files/write deep-source (.getBytes "(ns deep)\n"
                                                     StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          large-key
          (cache/cache-key
           (key-request (cache/source-snapshot! large-source)))
          deep-key
          (cache/cache-key
           (key-request (cache/source-snapshot! deep-source)))
          large-payload (byte-array (* 10 1024 1024) (byte 37))
          deep-payload (nth (iterate #(list %) :leaf) 700)
          large-artifact (accepted-artifact large-payload)
          deep-artifact (accepted-artifact deep-payload)
          store (cache/open-local-store directory)
          _ (cache/lookup-or-compute!
             store large-key (validation-ops (constantly large-artifact)))
          _ (cache/lookup-or-compute!
             store deep-key (validation-ops (constantly deep-artifact)))
          large-hit
          (cache/lookup!
           store large-key (validation-ops (constantly large-artifact)))
          deep-hit
          (cache/lookup!
           store deep-key (validation-ops (constantly deep-artifact)))
          observed-large (second (:value (:artifact large-hit)))
          observed-deep (second (:value (:artifact deep-hit)))]
      (is (= :hit (get-in large-hit [:cache-evidence :status])))
      (is (= :hit (get-in deep-hit [:cache-evidence :status])))
      (is (= (:artifact-id large-artifact)
             (get-in large-hit [:artifact :artifact-id])))
      (is (= (:artifact-id deep-artifact)
             (get-in deep-hit [:artifact :artifact-id])))
      (is (java.util.Arrays/equals large-payload observed-large))
      (is (= deep-payload observed-deep))
      (is (= {:line 7} (meta (:value (:artifact large-hit)))))
      (is (= {:line 7} (meta (:value (:artifact deep-hit))))))))

(deftest c2-envelope-capacity-retains-explicit-byte-storage-boundary
  (let [artifact (accepted-artifact (apply str (repeat 65536 "x")))
        bound-var (private-var 'maximum-blob-bytes)
        limit (:bytes (canonical-census artifact))]
    (with-temporary-directory [directory]
      (let [source (.resolve directory "bytes.uform")
              _ (Files/write source (.getBytes "(ns capacity)\n"
                                               StandardCharsets/UTF_8)
                             (into-array OpenOption
                                         [StandardOpenOption/CREATE_NEW
                                          StandardOpenOption/WRITE]))
              key (cache/cache-key
                   (key-request (cache/source-snapshot! source)))
              exact-root (.resolve directory "exact")
              over-root (.resolve directory "over")
              _ (Files/createDirectory
                 exact-root
                 (make-array java.nio.file.attribute.FileAttribute 0))
              _ (Files/createDirectory
                 over-root
                 (make-array java.nio.file.attribute.FileAttribute 0))
              exact-store (cache/open-local-store exact-root)
              over-store (cache/open-local-store over-root)
              exact-validations (atom 0)
              over-validations (atom 0)
              exact-result
              (with-redefs-fn
                {bound-var limit}
                #(cache/lookup-or-compute!
                  exact-store key
                  (closed-capacity-ops artifact exact-validations
                                       (constantly artifact))))
              over-ops (closed-capacity-ops artifact over-validations
                                            (constantly artifact))
              first-over
              (with-redefs-fn
                {bound-var (dec limit)}
                #(cache/lookup-or-compute! over-store key over-ops))
              second-over
              (with-redefs-fn
                {bound-var (dec limit)}
                #(cache/lookup-or-compute! over-store key over-ops))
              evidence (:cache-evidence first-over)
              capacity (:contained-capacity evidence)]
          (is (= :stored (get-in exact-result [:cache-evidence :status])))
          (is (identical? artifact (:artifact exact-result)))
          (is (= 1 @exact-validations))
          (is (= {:blobs 1 :receipts 1 :entries 1 :staging 0}
                 (candidate-inventory exact-store)))
          (is (= :miss (:status evidence)))
          (is (= :fresh-artifact-envelope-capacity (:reason evidence)))
          (is (= :withheld (:cache-publication evidence)))
          (is (= :none (:disk-candidate-publication evidence)))
          (is (identical? artifact (:artifact first-over)))
          (is (identical? artifact (:artifact second-over)))
          (is (= {:line 7} (meta (:value (:artifact first-over)))))
          (is (= :canonical-bytes (:resource capacity)))
          (is (= (dec limit) (:maximum capacity)))
          (is (= limit (:observed capacity)))
          (is (= "C16-POLICY" (:id capacity)))
          (is (not (contains? capacity :invocation-token)))
          (is (= #{:id :artifact :schema-version :stage :operation :phase
                   :carrier-id :resource :maximum :observed :semantic-key-id
                   :storage-key-id :c2-artifact-id}
                 (set (keys capacity))))
          (is (= 2 @over-validations))
          (is (= {:blobs 0 :receipts 0 :entries 0 :staging 0}
                 (candidate-inventory over-store)))))))

(deftest c2-capacity-retains-rejected-entry-and-direct-store-still-rejects
  (with-temporary-directory [directory]
    (let [source (.resolve directory "rejected-capacity.uform")
          _ (Files/write source (.getBytes "(ns rejected-capacity)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          retained (accepted-artifact :retained)
          fresh (accepted-artifact (apply str (repeat 65536 "x")))
          limit (:bytes (canonical-census fresh))
          bound-var (private-var 'maximum-blob-bytes)
          rejected-root (.resolve directory "rejected")
          direct-root (.resolve directory "direct")
          _ (Files/createDirectory
             rejected-root
             (make-array java.nio.file.attribute.FileAttribute 0))
          _ (Files/createDirectory
             direct-root
             (make-array java.nio.file.attribute.FileAttribute 0))
          store (cache/open-local-store rejected-root)
          _ (cache/lookup-or-compute!
             store key
             (closed-capacity-ops retained (atom 0) (constantly retained)))
          entry-path (with-open [entries (Files/list (:entries store))]
                       (first (vec (.toArray entries))))
          corrupt (.getBytes "[:corrupt]" StandardCharsets/UTF_8)
          _ (Files/write ^Path entry-path corrupt
                         (into-array OpenOption
                                     [StandardOpenOption/TRUNCATE_EXISTING
                                      StandardOpenOption/WRITE]))
          before (candidate-inventory store)
          validations (atom 0)
          result
          (with-redefs-fn
            {bound-var (dec limit)}
            #(cache/lookup-or-compute!
              store key
              (closed-capacity-ops fresh validations (constantly fresh))))
          evidence (:cache-evidence result)
          rejected (:rejected-entry-evidence evidence)
          direct-store (cache/open-local-store direct-root)
          direct-validations (atom 0)
          direct-error
          (with-redefs-fn
            {bound-var (dec limit)}
            #(captured-throwable
              (fn []
                (cache/store!
                 direct-store key fresh
                 (closed-capacity-ops fresh direct-validations
                                      (constantly fresh))))))]
      (is (identical? fresh (:artifact result)))
      (is (= :rejected-entry-fresh-artifact-envelope-capacity
             (:reason evidence)))
      (is (= :rejected (:status rejected)))
      (is (= "C16-ENTRY" (:contained-diagnostic rejected)))
      (is (= before (candidate-inventory store)))
      (is (java.util.Arrays/equals corrupt
                                  (Files/readAllBytes ^Path entry-path)))
      (is (= 1 @validations))
      (is (instance? clojure.lang.ExceptionInfo direct-error))
      (is (= :uniform/c2-pass-cache-envelope-capacity-exception
             (:artifact (ex-data direct-error))))
      (is (= :store (:operation (ex-data direct-error))))
      (is (= :direct-store-envelope-serialization
             (:phase (ex-data direct-error))))
      (is (= 1 @direct-validations))
      (is (= {:blobs 0 :receipts 0 :entries 0 :staging 0}
             (candidate-inventory direct-store))))))

(deftest c2-capacity-catches-propagate-unrelated-failures-identically
  (with-temporary-directory [directory]
    (let [source (.resolve directory "propagation.uform")
          _ (Files/write source (.getBytes "(ns propagation)\n"
                                           StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          store (cache/open-local-store directory)
          artifact (accepted-artifact :propagation)
          validator-error (ex-info "validator" {:id "C2-VALIDATOR"})
          validator-ops
          (assoc (closed-capacity-ops artifact (atom 0)
                                      (constantly artifact))
                 :validate-artifact! (fn [& _] (throw validator-error)))
          observed-validator
          (captured-throwable
           #(cache/lookup-or-compute! store key validator-ops))
          unsupported (assoc artifact :value (Object.))
          unsupported-ops
          (closed-capacity-ops unsupported (atom 0) (constantly unsupported))
          unsupported-error
          (captured-throwable
           #(cache/lookup-or-compute! store key unsupported-ops))
          io-error (IOException. "producer IO")
          observed-io
          (captured-throwable
             #(cache/lookup-or-compute!
               store key
             (closed-capacity-ops artifact (atom 0)
                                  (fn [] (throw io-error)))))
          _ (Thread/interrupted)
          interrupt-error (InterruptedException. "producer interrupted")
          interrupt-result
          (captured-interruption
           #(cache/lookup-or-compute!
             store key
             (closed-capacity-ops artifact (atom 0)
                                  (fn [] (throw interrupt-error)))))]
      (is (identical? validator-error observed-validator))
      (is (= "C16-KEY" (:id (ex-data unsupported-error))))
      (is (nil? (:artifact (ex-data unsupported-error))))
      (is (identical? io-error observed-io))
      (is (identical? interrupt-error (:error interrupt-result)))
      (is (true? (:interrupted? interrupt-result)))
      (Thread/interrupted)
      (let [encode-var (private-var 'encode-canonical-bytes)
            original (var-get encode-var)
            closed-error (ClosedByInterruptException.)
            closed-result
            (with-redefs-fn
              {encode-var
               (fn [value options maximum]
                 (if (:capacity-failure! options)
                   (throw closed-error)
                   (original value options maximum)))}
              #(captured-interruption
                (fn []
                  (cache/lookup-or-compute!
                   store key
                   (closed-capacity-ops artifact (atom 0)
                                        (constantly artifact))))))]
        (is (identical? closed-error (:error closed-result)))
        (is (true? (:interrupted? closed-result)))
        (Thread/interrupted))
      (let [invalid-key (assoc key :semantic-key-id (hash-id :wrong))
            calls (atom 0)
            invalid-error
            (captured-throwable
             #(cache/lookup-or-compute!
               store invalid-key
               (closed-capacity-ops artifact calls (constantly artifact))))]
        (is (= "C16-STALE" (:id (ex-data invalid-error))))
        (is (zero? @calls)))
      (is (= {:blobs 0 :receipts 0 :entries 0 :staging 0}
             (candidate-inventory store))))))

(deftest leaf-contract-is-explicitly-local-and-nonauthoritative
  (let [contract (cache/cache-contract)]
    (is (= :hosted-c2-local-pass-cache-v3-adapter
           (:contract-boundary contract)))
    (is (= ".cpcache/compiler-pass/v2" (:storage-root contract)))
    (is (= ".cpcache/compiler-pass/v1" (:legacy-storage-root contract)))
    (is (= :forensic-only-never-read-or-reinterpreted
           (:legacy-storage-policy contract)))
    (is (= {:encoding :opaque-c2-canonical-envelope
            :metadata-preserving? true
            :maximum-c2-canonical-bytes (* 32 1024 1024)
            :maximum-v2-envelope-bytes (* 48 1024 1024)}
           (:adapter-artifact-policy contract)))
    (is (true? (get-in contract [:authority :local-development-only?])))
    (is (false? (get-in contract [:authority :release-authority?])))
    (doseq [nonclaim [:c2-reader-authority :c16-language-conformance
                      :reader-execution :artifact-validation
                      :release-publication :proof :equivalence
                      :self-hosting
                      :same-user-out-of-band-mutation-safety]]
      (is (some #{nonclaim} (:does-not-own contract))))
    (is (false?
         (get-in contract
                 [:threat-boundary
                  :same-user-out-of-band-mutation-safety
                  :protected?])))
    (is (false?
         (get-in contract
                 [:threat-boundary
                  :same-user-out-of-band-mutation-safety
                  :no-replace-guarantee?]))))
  (testing "the Clojure CLI .cpcache parent remains shared and unchanged"
    (with-temporary-directory [directory]
      (let [shared (.resolve directory ".cpcache")]
        (Files/createDirectory
         shared
         (into-array
          java.nio.file.attribute.FileAttribute
          [(PosixFilePermissions/asFileAttribute
            (PosixFilePermissions/fromString "rwxr-xr-x"))]))
        (let [store (cache/open-local-store directory)]
          (is (= "rwxr-xr-x"
                 (PosixFilePermissions/toString
                  (Files/getPosixFilePermissions
                   shared (make-array LinkOption 0)))))
          (is (= "rwx------"
                 (PosixFilePermissions/toString
                  (Files/getPosixFilePermissions
                   (:root store) (make-array LinkOption 0))))))))))

(defn- current-reader-operations []
  ;; Select the real development source through the existing SH-03 boundary.
  ;; Neither public entry point falls back to it on a pin failure.
  (let [reader-path ((requiring-resolve 'uniform.bootstrap/sh03-reader-resolve-source-path))
        fresh (ns-resolve 'uniform.bootstrap 'read-file-with-reader-owner!)
        cached (ns-resolve 'uniform.bootstrap 'local-reader-cache-result!)]
    {:read! #(fresh % reader-path)
     :lookup! #(cached %1 %2 reader-path)
     :fresh-var fresh
     :lookup-var cached}))

(defn- r2-jvm-destination
  [version]
  {:schema-version 1 :registry "uniform.platforms/1" :target :jvm
   :platforms {:jvm version :linux nil :arm64 nil} :locked? true})

(deftest pinned-cache-paths-cannot-accept-a-changed-owner
  (with-temporary-directory [directory]
    (let [source (.resolve directory "pinned.uform")
          _ (spit (.toFile source) "(ns pinned.cache (:profile :hosted))\n")
          ordinary (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact)
          cached (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-cached)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          scoped! (fn [thunk]
                    (with-build (str source) [(r2-jvm-destination "22")] :reproducible thunk))
          resolve-reader (ns-resolve 'uniform.bootstrap 'sh03-reader-resolve-source-path)
          selected (ns-resolve 'uniform.bootstrap 'local-reader-cache-result!)]
      ;; Supply a different regular file so the negative control remains
      ;; meaningful even if a later migration admits the checkout's reader.
      (doseq [attempt [#(ordinary (str source))
                       #(cached (str source) (str directory))
                       #(scoped! (fn [] (ordinary (str source))))
                       #(scoped! (fn [] (cached (str source) (str directory))))]]
        (let [failure (try (with-redefs-fn {resolve-reader (constantly (str source))} attempt)
                           nil (catch clojure.lang.ExceptionInfo ex (ex-data ex)))]
          (is (= "C2-HASH" (:id failure)))
          (is (= [:exact-regular-pinned-sh03-reader-source] (:missing-fields failure)))))
      (let [failure (try (selected (str source) (str directory) (str source)) nil
                         (catch clojure.lang.ExceptionInfo ex (ex-data ex)))]
        (is (= [:selected-current-sh03-reader-source] (:missing-fields failure)))))))

(deftest ordinary-bootstrap-c2-path-reuses-without-reader-execution
  ;; Keep this existing selector while distinguishing the fresh front door
  ;; from reuse explicitly requested through the local cache API.
  (let [ordinary-var (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact)
        cached-var (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-cached)
        uncached-var (ns-resolve 'uniform.bootstrap 'compiler-c2-reader-file-artifact-uncached)
        fresh (with-meta {:routing-probe :not-a-C2-acceptance-fixture} {:retained :exact})
        calls (atom [])
        cache-tripwire (fn [& _] (throw (ex-info "ordinary reader entered the local cache" {:id "CACHE-DEFAULT-TRIPWIRE"})))]
    (testing "ordinary dispatch invokes the existing producer once per call and returns it unchanged"
      (with-redefs-fn
        {uncached-var (fn [path] (swap! calls conj path) fresh) cached-var cache-tripwire}
        #(do (is (identical? fresh (ordinary-var "routing.uform")))
             (is (identical? fresh (ordinary-var "routing.uform")))))
      (is (= ["routing.uform" "routing.uform"] @calls))
      (is (= {:retained :exact} (meta fresh))))
    (testing "ordinary dispatch propagates reader and interruption failures without a cache fallback"
      (doseq [error [(ex-info "reader rejection" {:id "C2-DELIMITER"})
                     (ex-info "unrelated policy rejection" {:id "C16-POLICY"})
                     (InterruptedException. "reader interrupted")]]
        (try
          (let [received (with-redefs-fn
                           {uncached-var (fn [_]
                                           (when (instance? InterruptedException error)
                                             (.interrupt (Thread/currentThread)))
                                           (throw error))
                            cached-var cache-tripwire}
                           #(try (ordinary-var "routing.uform") nil
                                 (catch Throwable failure [failure (.isInterrupted (Thread/currentThread))])))]
            (is (identical? error (first received)))
            (when (instance? InterruptedException error)
              (is (second received))))
          (finally (Thread/interrupted))))))
  (with-temporary-directory [directory]
    (let [source (.resolve directory "ordinary.uform")
          _ (Files/write source
                         (.getBytes "(ns ordinary.cache (:profile :hosted))\n" StandardCharsets/UTF_8)
                         (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE]))
          source-path (str source)
          {:keys [read! lookup! lookup-var] uncached-var :fresh-var} (current-reader-operations)
          uncached (var-get uncached-var)
          validate-var (ns-resolve 'uniform.bootstrap 'c2-pass-cache-revalidate-artifact!)
          validate (var-get validate-var)
          first-artifact (read! source-path)
          first-evidence (lookup! source-path (str directory))
          _ (Files/setLastModifiedTime source (FileTime/fromMillis 1234567890000))
          executions (atom 0) validations (atom 0)
          second-artifact (with-redefs-fn
                            {uncached-var (fn [path owner] (swap! executions inc) (uncached path owner))
                             lookup-var (fn [& _] (throw (ex-info "implicit cache access" {:id "CACHE-DEFAULT-TRIPWIRE"})))}
                            #(read! source-path))
          second-evidence (with-redefs-fn
                            {uncached-var (fn [& _] (throw (ex-info "reader executed on explicit cache hit" {:id "CACHE-READER-TRIPWIRE"})))
                             validate-var (fn [& arguments] (swap! validations inc) (apply validate arguments))}
                            #(lookup! source-path (str directory)))]
      (is (= :uniform/sh03-current-source-reader-plan-binding
             (get-in first-artifact [:uniform-reader-boundary :plan-binding :artifact])))
      (is (not (contains? (set (get-in first-artifact [:pass :preserves]))
                          :complete-source-branches)))
      (is (= 1 @executions))
      (is (= 1 @validations))
      (is (= :stored (get-in first-evidence [:cache-evidence :status])))
      (is (true? (get-in first-evidence [:cache-evidence :reader-executed?])))
      (is (= :hit (get-in second-evidence [:cache-evidence :status])))
      (is (false? (get-in second-evidence [:cache-evidence :reader-executed?])))
      (is (= (get-in first-evidence [:cache-evidence :semantic-key-id])
             (get-in second-evidence [:cache-evidence :semantic-key-id])))
      (is (= first-artifact second-artifact (:c2-reader-artifact first-evidence) (:c2-reader-artifact second-evidence)))
      (is (= (:artifact-id first-artifact) (:artifact-id second-artifact)
             (get-in second-evidence [:c2-reader-artifact :artifact-id])))
      (is (= (:reader-diagnostics first-artifact) (:reader-diagnostics second-artifact)))
      (is (= (:uniform-reader-boundary first-artifact) (:uniform-reader-boundary second-artifact)))
      (is (= source-path (get-in second-artifact [:source-unit-record :path])
             (get-in second-artifact [:uniform-reader-boundary :resolved-reader-result :actual-path-provenance :path])))
      (is (= :SH-03 (get-in second-artifact [:uniform-reader-boundary :slice])))
      (is (= :uniform/sh03-to-c2-reader-products-v3 (get-in second-artifact [:uniform-reader-boundary :adapter-contract])))
      (is (false? (get-in second-artifact [:uniform-reader-boundary :target-source-reread?])))
      (is (true? (:clojure-adapter-residual? second-evidence)))
      (is (false? (:self-hosted? second-evidence)))
      (is (false? (:release-authority? second-evidence)))
      (is (false? (:proof-authority? second-evidence)))
      (is (false? (:equivalence-authority? second-evidence))))))

(deftest ordinary-bootstrap-c2-path-invalidates-changed-source
  (with-temporary-directory [directory]
    (let [source (.resolve directory "changed.uform")
          write-source! (fn [text options]
                          (Files/write source (.getBytes text StandardCharsets/UTF_8) (into-array OpenOption options)))
          _ (write-source! "(ns changed.one (:profile :hosted))\n" [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE])
          source-path (str source)
          {:keys [read! lookup!] uncached-var :fresh-var} (current-reader-operations)
          uncached (var-get uncached-var)
          first-artifact (read! source-path)
          first-evidence (lookup! source-path (str directory))
          _ (write-source! "(ns changed.two (:profile :hosted))\n" [StandardOpenOption/TRUNCATE_EXISTING StandardOpenOption/WRITE])
          executions (atom 0)
          second-artifact (with-redefs-fn
                            {uncached-var (fn [path owner] (swap! executions inc) (uncached path owner))}
                            #(read! source-path))
          second-evidence (lookup! source-path (str directory))
          hit (with-redefs-fn
                {uncached-var (fn [& _] (throw (ex-info "changed source cache hit executed reader" {:id "CACHE-READER-TRIPWIRE"})))}
                #(lookup! source-path (str directory)))]
      (is (= 1 @executions))
      (is (not= (:artifact-id first-artifact) (:artifact-id second-artifact)))
      (is (not= (get-in first-evidence [:cache-evidence :semantic-key-id])
                (get-in second-evidence [:cache-evidence :semantic-key-id])))
      (is (= :stored (get-in first-evidence [:cache-evidence :status]) (get-in second-evidence [:cache-evidence :status])))
      (is (true? (get-in second-evidence [:cache-evidence :reader-executed?])))
      (is (= :hit (get-in hit [:cache-evidence :status])))
      (is (false? (get-in hit [:cache-evidence :reader-executed?])))
      (is (= second-artifact (:c2-reader-artifact second-evidence) (:c2-reader-artifact hit)))
      (is (= (:reader-diagnostics second-artifact) (get-in second-evidence [:c2-reader-artifact :reader-diagnostics])))
      (is (= (:uniform-reader-boundary second-artifact) (get-in second-evidence [:c2-reader-artifact :uniform-reader-boundary])))
      (is (= source-path (get-in second-evidence [:c2-reader-artifact :source-unit-record :path])))
      (is (false? (:release-authority? second-evidence)))
      (is (false? (:proof-authority? second-evidence)))
      (write-source! "(" [StandardOpenOption/TRUNCATE_EXISTING StandardOpenOption/WRITE])
      (let [rejection (try (read! source-path) nil (catch clojure.lang.ExceptionInfo error (ex-data error)))]
        (is (= "C2-DELIMITER" (:id rejection)))))))

(deftest current-r2-preserves-metadata-through-a-conditional-operator
  (with-temporary-directory [directory]
    (let [source (.resolve directory "metadata.uform")
          path (str source)
          read-current (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-current)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          read-at (fn [text]
                    (spit (.toFile source) text :encoding "UTF-8")
                    (with-build path [(r2-jvm-destination "22")] :reproducible
                      #(read-current path)))
          failure (fn [text]
                    (try (read-at text) nil
                         (catch clojure.lang.ExceptionInfo error (:id (ex-data error)))))
          artifact (read-at "(^:m #?(:jvm quote :default f) (if #?@(:jvm [test]) yes no))")
          form (first (:parsed-semantic-values artifact))]
      (is (= '(quote (if test yes no)) form))
      (is (true? (:m (meta (first form)))))
      (is (= [0 0] (mapv :index (get-in artifact [:reader-selection :decisions]))))
      (is (= "RC-POSITION" (failure "^:m #?@(:jvm [x])")))
      (is (= "C2-METADATA" (failure "^:m #?(:jvm 1 :default x)"))))))

(deftest current-r2-projects-and-revalidates-selected-metadata
  (with-temporary-directory [directory]
    (let [source (.resolve directory "metadata-selection.uform")
          path (str source)
          read-current (requiring-resolve
                        'uniform.bootstrap/compiler-c2-reader-file-artifact-current)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          jvm (r2-jvm-destination "22")
          js {:schema-version 1 :registry "uniform.platforms/1" :target :js-ts
              :platforms {:js-ts nil :node "20.10" :linux nil :x86-64 nil}
              :locked? true}
          read-at (fn [descriptor text]
                    (spit (.toFile source) text :encoding "UTF-8")
                    (with-build path [descriptor] :reproducible
                      #(read-current path)))
          failure (fn [descriptor text]
                    (try (read-at descriptor text) nil
                         (catch clojure.lang.ExceptionInfo error (:id (ex-data error)))))
          map-artifact (read-at jvm "^{:k #?(:jvm :right :default :wrong)} f")
          map-form (first (:parsed-semantic-values map-artifact))
          raw-products (:unselected-products map-artifact)
          raw-nodes (into {} (map (juxt :form-id identity)) (:form-tree raw-products))
          raw-wrapper (first (filter #(= :metadata-wrapper (:kind %))
                                     (:form-tree raw-products)))
          raw-metadata (raw-nodes (first (:children raw-wrapper)))
          active-nodes (into {} (map (juxt :form-id identity)) (:form-tree map-artifact))
          active-wrapper (active-nodes (:form-id raw-wrapper))
          active-metadata (active-nodes (first (:children active-wrapper)))
          direct-artifact (read-at jvm "^#?(:jvm :a :default :b) f")
          direct-form (first (:parsed-semantic-values direct-artifact))
          splice-artifact
          (read-at jvm "^{#?@(:jvm [:left 1 :right 2] :default [:other 3])} f")
          splice-form (first (:parsed-semantic-values splice-artifact))
          inactive-invalid (read-at js "^#?(:jvm 17 :default :safe) f")
          inactive-invalid-form (first (:parsed-semantic-values inactive-invalid))
          inactive-reserved
          (read-at js "^{#?(:jvm :uniform.reader/form-id :default :safe) 1} f")
          inactive-reserved-form (first (:parsed-semantic-values inactive-reserved))]
      (is (= {:k :right} (meta map-form)))
      (is (= {:k :right} (:metadata active-wrapper)))
      (is (some #(= :reader-conditional (:kind (raw-nodes %)))
                (:children raw-metadata)))
      (is (not-any? #(= :reader-conditional (:kind (active-nodes %)))
                    (:children active-metadata)))
      (is (= {:a true} (meta direct-form)))
      (is (= {:a true}
             (:metadata
              (first (filter #(= :metadata-wrapper (:kind %))
                             (:form-tree direct-artifact))))))
      (is (= {:left 1 :right 2} (meta splice-form)))
      (is (= "RC-POSITION"
             (failure jvm "^#?@(:jvm [:a] :default [:b]) f")))
      (is (= "RC-MAP"
             (failure jvm
                      "^{#?@(:jvm [:left] :default [:right 1])} f")))
      (is (= "C2-METADATA"
             (failure jvm "^#?(:jvm 17 :default :safe) f")))
      (is (= {:safe true} (meta inactive-invalid-form)))
      (is (= "C2-METADATA"
             (failure jvm
                      "^{#?(:jvm :uniform.reader/form-id :default :safe) 1} f")))
      (is (= {:safe 1} (meta inactive-reserved-form))))))

(deftest current-r2-checks-map-parity-after-a-direct-splice
  (with-temporary-directory [directory]
    (let [source (.resolve directory "entries.uform")
          path (str source)
          text "{:key 1 #?@(:jvm/v22 [:other 2] :default [:orphan])}"
          _ (spit (.toFile source) text :encoding "UTF-8")
          current (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-current)
          validate (requiring-resolve 'uniform.bootstrap/c2-lexical-product-validation)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          read-at (fn [version]
                    (with-build path [(r2-jvm-destination version)] :reproducible
                      #(current path)))
          active (read-at "22")
          raw (:full-c2-artifact active)
          report (fn [forms tokens]
                   (validate text tokens forms (:top-level-form-ids raw)))
          forms (:form-tree raw)
          tokens (:token-stream raw)
          validation (report forms tokens)]
      (is (= [{:key 1 :other 2}] (:parsed-semantic-values active)))
      (is (true? (:graph-valid? validation)))
      (is (false? (:maps-even-logical-children? validation)))
      (is (false? (:graph-valid?
                   (report (mapv #(if (= :reader-splice (:kind %))
                                    (assoc % :kind :reader-conditional) %) forms) tokens))))
      (is (false? (:graph-valid?
                   (report forms (mapv #(if (= "#?@" (:raw %))
                                          (assoc % :kind :keyword) %) tokens)))))
      (is (= "RC-MAP" (try (read-at "21") nil
                           (catch clojure.lang.ExceptionInfo error (:id (ex-data error)))))))))

(deftest current-r2-reprojects-prior-views-under-the-enclosing-request
  (let [path (.getCanonicalPath (java.io.File. "examples/reader-conditionals/codec.uform"))
        source (slurp path :encoding "UTF-8")
        current (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-current)
        project (requiring-resolve 'uniform.bootstrap/active-c2-reader-view)
        with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
        with-request (requiring-resolve 'uniform.reader.conditionals/with-request)
        with-receipts (requiring-resolve 'uniform.reader.conditionals/with-receipts)
        receipt-for (requiring-resolve 'uniform.reader.conditionals/receipt-for)
        jvm (r2-jvm-destination "22")
        prior (with-build path [jvm] :reproducible #(current path))
        raw (:full-c2-artifact prior)
        refusal (fn [destination]
                  (try (project path source raw destination) nil
                       (catch clojure.lang.ExceptionInfo e (:id (ex-data e)))))]
    (is (= jvm (get-in prior [:reader-selection :descriptor])))
    (with-receipts
      (fn []
        (doseq [target [:jvm :js-ts :jvm]]
          (with-request path target
            (fn []
              (let [view (project path source prior)
                    selected (:reader-selection view)]
                (is (= target (get-in selected [:descriptor :target])))
                (is (= selected (receipt-for path source)))
                (is (= (:artifact-id raw) (:source-artifact-id selected)))
                (is (= (if (= target :jvm) 0 1) (get-in selected [:decisions 1 :index])))
                (when (= target :js-ts)
                  (is (= "RC-TARGET" (refusal jvm)))
                  (is (= selected (receipt-for path source))))))))))
    (with-build path [jvm] :reproducible
      (fn []
        (is (= "RC-DESCRIPTOR" (refusal (r2-jvm-destination "21"))))
        (is (nil? (receipt-for path source)))
        (is (= (:artifact-id prior) (:artifact-id (project path source raw))))))))

(deftest scoped-reader-uses-the-same-snapshot-for-routing-selection-and-cache
  (with-temporary-directory [directory]
    (let [file (.toFile (.resolve directory "subject.uform"))
          path (.getCanonicalPath file)
          original "#?(:jvm/v22 22 :jvm 21)"
          write! (fn [source] (spit file source :encoding "UTF-8"))
          fresh (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact)
          cached (requiring-resolve 'uniform.bootstrap/compiler-c2-reader-file-artifact-cached)
          read-bytes (requiring-resolve 'uniform.bootstrap/sh03-reader-read-target-source-bytes!)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          read-at (fn [version thunk]
                    (with-build path [(r2-jvm-destination version)] :reproducible thunk))
          lookup! #(cached path (str directory))
          swap-after-read!
          (fn [reader thunk]
            (write! original)
            (let [read! (var-get reader)]
              (with-redefs-fn
                {reader (fn [source]
                          (let [snapshot (read! source)]
                            (when (= path source) (write! "0"))
                            snapshot))}
                #(read-at "22" thunk))))
          ordinary (swap-after-read! read-bytes #(fresh path))
          cold (swap-after-read! #'cache/source-snapshot! lookup!)]
      (is (= [22] (:parsed-semantic-values ordinary)))
      (is (= :stored (get-in cold [:cache-evidence :status])))
      (is (= (:artifact-id ordinary) (get-in cold [:c2-reader-artifact :artifact-id])))
      (is (= "0" (slurp file :encoding "UTF-8")))
      (write! original)
      (let [warm (read-at "21" lookup!)]
        (is (= :hit (get-in warm [:cache-evidence :status])))
        (is (false? (get-in warm [:cache-evidence :reader-executed?])))
        (is (= (:raw-c2-reader-artifact cold) (:raw-c2-reader-artifact warm)))
        (is (= [21] (get-in warm [:c2-reader-artifact :parsed-semantic-values]))))
      (write! "#?(:jvm)")
      (doseq [attempt [#(fresh path) lookup! lookup!]]
        (is (= "RC-PAIRS" (try (read-at "22" attempt) nil
                                (catch clojure.lang.ExceptionInfo ex (:id (ex-data ex))))))))))

(deftest current-r2-cache-keeps-raw-c2-independent-from-selection
  (with-temporary-directory [directory]
    (let [source-path (.getCanonicalPath
                       (java.io.File. "examples/reader-conditionals/version.uform"))
          cache-base (.toString directory)
          cached (requiring-resolve
                  'uniform.bootstrap/compiler-c2-reader-file-artifact-current-cached)
          with-build (requiring-resolve 'uniform.reader.conditionals/with-build)
          key-context-var (ns-resolve 'uniform.bootstrap 'c2-pass-cache-key-context!)
          original-key-context (var-get key-context-var)
          semantic-preimages (atom [])
          read-at (fn [descriptor]
                    (with-build source-path [descriptor] :reproducible
                      #(with-redefs-fn
                        {key-context-var
                         (fn [& arguments]
                           (let [context (apply original-key-context arguments)]
                             (swap! semantic-preimages conj
                                    (get-in context [:key :semantic-preimage]))
                             context))}
                        (fn [] (cached source-path cache-base)))))
          v21 (r2-jvm-destination "21")
          v22 (r2-jvm-destination "22")
          first-view (read-at v21)
          second-view (read-at v22)
          repeated-view (read-at v22)
          first-preimage (first @semantic-preimages)
          second-preimage (second @semantic-preimages)
          changed-key-fields
          (into #{}
                (filter #(not= (get first-preimage %) (get second-preimage %)))
                (keys first-preimage))
          first-raw (:raw-c2-reader-artifact first-view)
          second-raw (:raw-c2-reader-artifact second-view)
          first-active (:c2-reader-artifact first-view)
          second-active (:c2-reader-artifact second-view)
          repeated-active (:c2-reader-artifact repeated-view)
          first-selected-text (pr-str (:parsed-semantic-values first-active))
          second-selected-text (pr-str (:parsed-semantic-values second-active))]
      (is (= :stored (get-in first-view [:cache-evidence :status])))
      (is (= :hit (get-in second-view [:cache-evidence :status])))
      (is (= :hit (get-in repeated-view [:cache-evidence :status])))
      (is (= (get-in first-view [:cache-evidence :semantic-key-id])
             (get-in second-view [:cache-evidence :semantic-key-id])
             (get-in repeated-view [:cache-evidence :semantic-key-id])))
      (is (= #{} changed-key-fields)
          (str "Changed semantic C2 cache key fields: " changed-key-fields))
      (is (= (:artifact-id first-raw) (:artifact-id second-raw)))
      (is (= (:artifact-id first-raw)
             (get-in first-active [:full-c2-artifact :artifact-id])
             (get-in second-active [:full-c2-artifact :artifact-id])))
      (is (nil? (:reader-selection first-raw)))
      (is (contains? (set (get-in first-raw [:pass :preserves]))
                     :complete-source-branches))
      (is (= v21 (get-in first-active [:reader-selection :descriptor])))
      (is (= v22 (get-in second-active [:reader-selection :descriptor])))
      (is (not= (get-in first-active [:reader-selection :identity])
                (get-in second-active [:reader-selection :identity])))
      (is (not= (:artifact-id first-active) (:artifact-id second-active)))
      (is (str/includes? first-selected-text "modern"))
      (is (not (str/includes? first-selected-text "exact")))
      (is (str/includes? second-selected-text "exact"))
      (is (not (str/includes? second-selected-text "modern")))
      (is (= (:artifact-id second-active) (:artifact-id repeated-active)))
      (is (= (:identity (:reader-selection second-active))
             (:identity (:reader-selection repeated-active)))))))

(deftest generic-v2-adapter-reuses-validated-output-envelope-identity
  (with-temporary-directory [directory]
    (let [source (.resolve directory "validated-output.uform")
          _ (Files/write source (.getBytes "(ns validated-output)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :validated-output)
          operations (validation-ops (constantly artifact))
          builder (var-get (private-var 'adapter-operations!))
          adapted (builder key operations (constantly artifact) :store)
          adapted-operations (:operations adapted)
          envelope ((:produce! adapted-operations) (:request adapted))
          decode-var (private-var 'decode-adapter-envelope!)
          decode (var-get decode-var)
          decode-calls (atom 0)
          result
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (swap! decode-calls inc)
               (apply decode args))}
            #(do
               ((:validate-output! adapted-operations)
                envelope (:request adapted) (:contract (:request adapted)))
               ((:artifact-id-of adapted-operations) envelope)))]
      (is (= (:c2-artifact-id envelope) result))
      (is (= 1 @decode-calls)))))

(deftest generic-v2-adapter-public-store-reuses-output-and-preserves-callback-order
  (with-temporary-directory [directory]
    (let [source (.resolve directory "public-store.uform")
          _ (Files/write source (.getBytes "(ns public-store)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :public-store)
          events (atom [])
          boundary-id (hash-id
                       {:domain :public-store-boundary
                        :boundary (:uniform-reader-boundary artifact)})
          operations
          (assoc (validation-ops (constantly artifact))
                 :artifact-id-of
                 (fn [candidate]
                   (swap! events conj [:artifact-id
                                       (identical? candidate artifact)])
                   (:artifact-id candidate))
                 :boundary-projection-id-of
                 (fn [candidate]
                   (swap! events conj [:boundary
                                       (identical? candidate artifact)])
                   boundary-id))
          decode-var (private-var 'decode-adapter-envelope!)
          decode (var-get decode-var)
          decode-calls (atom 0)
          store (cache/open-local-store directory)
          result
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (swap! decode-calls inc)
               (apply decode args))}
            #(cache/store! store key artifact operations))]
      (is (= :stored (get-in result [:cache-evidence :status])))
      (is (identical? artifact (:artifact result)))
      (is (= {:line 7} (meta (:value (:artifact result)))))
      ;; Direct store performs one output validation decode and one publication
      ;; validation decode. Both identity reads retain artifact-id then boundary
      ;; callback order; the fast path removes only the duplicate decode between
      ;; those callbacks.
      (is (= 2 @decode-calls))
      (is (= (vec (mapcat (fn [_] [:artifact-id :boundary]) (range 6)))
             (mapv first @events)))
      (is (= 6 (count (filter #(= :artifact-id (first %)) @events))))
      (is (= 6 (count (filter #(= :boundary (first %)) @events)))))))

(deftest generic-v2-adapter-public-store-rejects-callback-divergence
  (with-temporary-directory [directory]
    (let [source (.resolve directory "callback-divergence.uform")
          _ (Files/write source (.getBytes "(ns callback-divergence)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :callback-divergence)
          decoded? (atom false)
          diverge? (atom false)
          divergent-id (hash-id :callback-divergence)
          boundary-id (hash-id
                       {:domain :callback-divergence-boundary
                        :boundary (:uniform-reader-boundary artifact)})
          operations
          (assoc (validation-ops (constantly artifact))
                 :artifact-id-of
                 (fn [candidate]
                   (if (and @diverge? (not (identical? candidate artifact)))
                     divergent-id
                     (do
                       (when-not (identical? candidate artifact)
                         (reset! decoded? true))
                       (:artifact-id candidate))))
                 :boundary-projection-id-of
                 (fn [candidate]
                   ;; The first decoded boundary callback arms the next
                   ;; identity read; that read must reject the divergence.
                   (when (and @decoded? (not (identical? candidate artifact)))
                     (reset! diverge? true))
                   boundary-id))
          decode-var (private-var 'decode-adapter-envelope!)
          decode (var-get decode-var)
          decode-calls (atom 0)
          store (cache/open-local-store directory)
          error
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (swap! decode-calls inc)
               (apply decode args))}
            #(captured-throwable
              (fn [] (cache/store! store key artifact operations))))]
      (is (instance? clojure.lang.ExceptionInfo error))
      (is (= "C16-STALE" (:id (ex-data error))))
      (is (= "C2 v2 envelope differs from its validated identity"
             (.getMessage error)))
      (is (true? @diverge?))
      ;; Divergence is detected by the invocation-local identity check before
      ;; any fallback decode or publication can occur.
      (is (= 1 @decode-calls)))))

(deftest generic-v2-adapter-public-store-rejects-mutated-validated-payload
  (with-temporary-directory [directory]
    (let [source (.resolve directory "mutated-output.uform")
          _ (Files/write source (.getBytes "(ns mutated-output)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :mutated-output)
          decode-var (private-var 'decode-adapter-envelope!)
          decode (var-get decode-var)
          decode-calls (atom 0)
          store (cache/open-local-store directory)
          error
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (let [call (swap! decode-calls inc)
                     result (apply decode args)]
                 (when (= 1 call)
                   (let [payload ^bytes (:payload-bytes (first args))]
                     (aset-byte payload 0
                                (byte (bit-xor 1 (aget payload 0))))))
                 result))}
            #(captured-throwable
              (fn [] (cache/store! store key artifact
                                    (validation-ops (constantly artifact))))))]
      (is (instance? clojure.lang.ExceptionInfo error))
      (is (= "C16-STALE" (:id (ex-data error))))
      (is (= "C2 v2 envelope payload identity is stale"
             (.getMessage error)))
      ;; The mutated payload misses the fast path's SHA-256 guard and is then
      ;; rejected by the existing full decoder; it is never accepted as proof.
      (is (= 2 @decode-calls)))))

(deftest generic-v2-adapter-pass-execution-falls-back-for-distinct-envelope
  (with-temporary-directory [directory]
    (let [source (.resolve directory "distinct-envelope.uform")
          _ (Files/write source (.getBytes "(ns distinct-envelope)\n"
                                                StandardCharsets/UTF_8)
                         (into-array OpenOption
                                     [StandardOpenOption/CREATE_NEW
                                      StandardOpenOption/WRITE]))
          key (cache/cache-key
               (key-request (cache/source-snapshot! source)))
          artifact (accepted-artifact :distinct-envelope)
          operations (validation-ops (constantly artifact))
          builder (var-get (private-var 'adapter-operations!))
          adapted (builder key operations (constantly artifact) :store)
          adapted-operations (:operations adapted)
          decode-var (private-var 'decode-adapter-envelope!)
          decode (var-get decode-var)
          decode-calls (atom 0)
          execution
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (swap! decode-calls inc)
               (apply decode args))}
            #(pass-execution/execute-pass!
              (:request adapted)
              (select-keys adapted-operations
                           [:produce! :validate-output! :artifact-id-of
                            :verifier-reports :evidence-records])))
          envelope (:artifact execution)
          distinct-envelope (into {} envelope)
          result
          (with-redefs-fn
            {decode-var
             (fn [& args]
               (swap! decode-calls inc)
               (apply decode args))}
            #((:artifact-id-of adapted-operations) distinct-envelope))]
      (is (= envelope distinct-envelope))
      (is (not (identical? envelope distinct-envelope)))
      (is (= (:c2-artifact-id envelope) result))
      ;; The public pass-execution path validates the original envelope once;
      ;; a distinct equal map deliberately takes the existing full-decoder
      ;; fallback rather than trusting the invocation-local handoff.
      (is (= 2 @decode-calls)))))
