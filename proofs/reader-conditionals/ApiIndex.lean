import Uniform.ReaderConditionals.Portability
import Uniform.ReaderConditionals.PortabilityLaws

open Uniform.ReaderConditionals.Portability

/-! Refinement boundary: rows are already decoded `PublicSignature` values
    supplied by the checked compiler export path. This module checks the
    name/arity indexing and comparison step only; it does not parse source or
    implement type checking. -/
namespace Uniform.ReaderConditionals.ApiIndex

abbrev ApiKey := String × Nat
abbrev IndexedSignature := ApiKey × PublicSignature
abbrev ApiIndex := List IndexedSignature

/-- The key used by `rc-api-table`: exported name paired with arity. -/
def keyOf (signature : PublicSignature) : ApiKey := signatureKey signature

def hasKey (index : ApiIndex) (key : ApiKey) : Bool :=
  index.any (fun entry => decide (entry.1 = key))

/-- One checked insertion into the finite-map representation. -/
def insertSignature (index : ApiIndex) (signature : PublicSignature) : Option ApiIndex :=
  if signatureWellFormedBool signature then
    if hasKey index (keyOf signature) then none
    else some ((keyOf signature, signature) :: index)
  else none

/-- A list-backed model of `rc-api-table` construction. It retains the
    complete signature as the value and rejects invalid rows or a repeated
    `(name, arity)` key. -/
def buildIndex : List PublicSignature → Option ApiIndex
  | [] => some []
  | signature :: rest =>
      match buildIndex rest with
      | none => none
      | some tailIndex => insertSignature tailIndex signature

/-- Compare indexed maps extensionally. The key is explicit, and the value
    relation uses the shared contract predicate, whose effect, throw, and
    capability fields have set semantics. -/
def indexedEntryEquivalentBool (left right : IndexedSignature) : Bool :=
  decide (left.1 = right.1) && signatureContractEquivalentBool left.2 right.2

def indexedTablesEquivalentBool (left right : ApiIndex) : Bool :=
  left.length == right.length &&
  left.all (fun entry => right.any (indexedEntryEquivalentBool entry)) &&
  right.all (fun entry => left.any (fun candidate =>
    indexedEntryEquivalentBool candidate entry))

theorem indexedEntryEquivalent_preserves_signature_key
    (left right : IndexedSignature)
    (equivalent : indexedEntryEquivalentBool left right = true) :
    keyOf left.2 = keyOf right.2 ∧ left.1 = right.1 := by
  have parts : decide (left.1 = right.1) = true ∧
      signatureContractEquivalentBool left.2 right.2 = true := by
    simpa only [indexedEntryEquivalentBool, Bool.and_eq_true] using equivalent
  have sameNameArity := signatureContractEquivalentBool_name_arity
    left.2 right.2 parts.2
  constructor
  · exact Prod.ext sameNameArity.1 sameNameArity.2
  · exact beq_iff_eq.mp parts.1

theorem insertSignature_success_spec (index : ApiIndex) (signature : PublicSignature)
    (result : ApiIndex) (inserted : insertSignature index signature = some result) :
    signatureWellFormedBool signature = true ∧
    hasKey index (keyOf signature) = false ∧
    result = (keyOf signature, signature) :: index := by
  unfold insertSignature at inserted
  by_cases valid : signatureWellFormedBool signature = true
  · simp [valid] at inserted
    by_cases duplicate : hasKey index (keyOf signature) = true
    · simp [duplicate] at inserted
    · have noDuplicate : hasKey index (keyOf signature) = false := by
        cases h : hasKey index (keyOf signature) <;> simp_all
      simp [noDuplicate] at inserted
      cases inserted
      exact ⟨valid, noDuplicate, rfl⟩
  · simp [valid] at inserted

theorem buildIndex_represents (exports : List PublicSignature) (index : ApiIndex)
    (built : buildIndex exports = some index) :
    ∀ signature, signature ∈ exports ↔ (keyOf signature, signature) ∈ index := by
  induction exports generalizing index with
  | nil =>
      simp [buildIndex] at built
      subst index
      intro signature
      simp
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          rw [insertSpec.2.2]
          have tailRepresents := ih tailIndex tailBuilt
          intro signature
          constructor
          · intro signatureMember
            rcases List.mem_cons.mp signatureMember with same | inTail
            · subst signature
              simp
            · exact List.mem_cons.mpr (Or.inr ((tailRepresents signature).mp inTail))
          · intro indexMember
            rcases List.mem_cons.mp indexMember with same | inTail
            · have signatureEq : signature = head := congrArg Prod.snd same
              subst signature
              exact List.mem_cons.mpr (Or.inl rfl)
            · exact List.mem_cons.mpr (Or.inr ((tailRepresents signature).mpr inTail))

theorem buildIndex_entry_sound (exports : List PublicSignature) (index : ApiIndex)
    (built : buildIndex exports = some index) (entry : IndexedSignature)
    (member : entry ∈ index) :
    entry.2 ∈ exports ∧ entry.1 = keyOf entry.2 := by
  induction exports generalizing index with
  | nil =>
      simp [buildIndex] at built
      subst index
      cases member
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          rw [insertSpec.2.2] at member
          rcases List.mem_cons.mp member with same | inTail
          · cases same
            exact ⟨by simp, rfl⟩
          · have tailSound := ih tailIndex tailBuilt inTail
            exact ⟨List.mem_cons.mpr (Or.inr tailSound.1), tailSound.2⟩

theorem buildIndex_length (exports : List PublicSignature) (index : ApiIndex)
    (built : buildIndex exports = some index) : index.length = exports.length := by
  induction exports generalizing index with
  | nil =>
      simp [buildIndex] at built
      subst index
      rfl
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          rw [insertSpec.2.2]
          have tailLength := ih tailIndex tailBuilt
          simp [tailLength]

theorem buildIndex_keys_nodup (exports : List PublicSignature) (index : ApiIndex)
    (built : buildIndex exports = some index) : (index.map Prod.fst).Nodup := by
  induction exports generalizing index with
  | nil =>
      simp [buildIndex] at built
      subst index
      simp
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          rw [insertSpec.2.2]
          apply List.nodup_cons.mpr
          constructor
          · intro keyMember
            have hasKeyTrue : hasKey tailIndex (keyOf head) = true := by
              unfold hasKey
              apply List.any_eq_true.mpr
              obtain ⟨entry, entryMember, keyEq⟩ := List.mem_map.mp keyMember
              exact ⟨entry, entryMember, by simp [keyEq]⟩
            rw [insertSpec.2.1] at hasKeyTrue
            cases hasKeyTrue
          · exact ih tailIndex tailBuilt

theorem buildIndex_success_keys_nodup (exports : List PublicSignature)
    (index : ApiIndex) (built : buildIndex exports = some index) :
    (exports.map keyOf).Nodup := by
  induction exports generalizing index with
  | nil => simp
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          have tailKeysNodup := ih tailIndex tailBuilt
          apply List.nodup_cons.mpr
          constructor
          · intro keyMember
            obtain ⟨tailSignature, tailMember, sameKey⟩ := List.mem_map.mp keyMember
            have tailRepresents := buildIndex_represents tail tailIndex tailBuilt tailSignature
            have entryMember : (keyOf tailSignature, tailSignature) ∈ tailIndex :=
              tailRepresents.mp tailMember
            have hasKeyTrue : hasKey tailIndex (keyOf head) = true := by
              unfold hasKey
              apply List.any_eq_true.mpr
              exact ⟨(keyOf tailSignature, tailSignature), entryMember, by
                simp [sameKey]⟩
            rw [insertSpec.2.1] at hasKeyTrue
            cases hasKeyTrue
          · exact tailKeysNodup

theorem buildIndex_rejects_duplicate_keys (exports : List PublicSignature)
    (duplicateKeys : ¬ (exports.map keyOf).Nodup) : buildIndex exports = none := by
  cases built : buildIndex exports with
  | none => rfl
  | some index => exact False.elim (duplicateKeys
      (buildIndex_success_keys_nodup exports index built))

theorem buildIndex_checks_normalized_set_fields (exports : List PublicSignature)
    (index : ApiIndex) (built : buildIndex exports = some index) :
    exports.all signatureWellFormedBool = true := by
  induction exports generalizing index with
  | nil => simp
  | cons head tail ih =>
      simp only [buildIndex] at built
      cases tailBuilt : buildIndex tail with
      | none => simp [tailBuilt] at built
      | some tailIndex =>
          have inserted : insertSignature tailIndex head = some index := by
            simpa [tailBuilt] using built
          have insertSpec := insertSignature_success_spec tailIndex head index inserted
          have tailValid := ih tailIndex tailBuilt
          simp [insertSpec.1, tailValid]

theorem buildIndex_implies_publicApiWellFormed (exports : List PublicSignature)
    (index : ApiIndex) (built : buildIndex exports = some index) :
    publicApiWellFormedBool exports = true := by
  have uniqueKeys := buildIndex_success_keys_nodup exports index built
  have validRows := buildIndex_checks_normalized_set_fields exports index built
  have uniqueSignatureKeys : (exports.map signatureKey).Nodup := by
    exact uniqueKeys
  simp [publicApiWellFormedBool, uniqueSignatureKeys, validRows]

theorem buildIndex_of_publicApiWellFormed (exports : List PublicSignature)
    (wellFormed : publicApiWellFormedBool exports = true) :
    ∃ index, buildIndex exports = some index := by
  induction exports with
  | nil => exact ⟨[], rfl⟩
  | cons head tail ih =>
      have parts : ((head :: tail).map signatureKey).Nodup ∧
          (head :: tail).all signatureWellFormedBool = true := by
        simpa [publicApiWellFormedBool] using wellFormed
      have keysNodup := parts.1
      have rowsValid := List.all_eq_true.mp parts.2
      have headValid := rowsValid head (by simp)
      have tailKeysNodup : (tail.map signatureKey).Nodup :=
        (List.nodup_cons.mp keysNodup).2
      have tailRowsValid : tail.all signatureWellFormedBool = true :=
        List.all_eq_true.mpr (fun signature member => rowsValid signature (by simp [member]))
      have tailWellFormed : publicApiWellFormedBool tail = true := by
        simp [publicApiWellFormedBool, tailKeysNodup, tailRowsValid]
      obtain ⟨tailIndex, tailBuilt⟩ := ih tailWellFormed
      have headKeyAbsent : signatureKey head ∉ tail.map signatureKey :=
        (List.nodup_cons.mp keysNodup).1
      have headKeyNotIndexed : hasKey tailIndex (keyOf head) = false := by
        cases hasKeyValue : hasKey tailIndex (keyOf head) with
        | false => rfl
        | true =>
            have anyTrue : tailIndex.any (fun entry => decide (entry.1 = keyOf head)) = true := by
              simpa [hasKey] using hasKeyValue
            obtain ⟨entry, entryMember, keyEq⟩ := List.any_eq_true.mp anyTrue
            have entrySound := buildIndex_entry_sound tail tailIndex tailBuilt entry entryMember
            have indexedKeyMember : signatureKey entry.2 ∈ tail.map signatureKey :=
              List.mem_map.mpr ⟨entry.2, entrySound.1, rfl⟩
            have keyEq' : entry.1 = keyOf head := of_decide_eq_true keyEq
            have sameKey : signatureKey entry.2 = signatureKey head := by
              simpa [keyOf] using entrySound.2.symm.trans keyEq'
            exact False.elim (headKeyAbsent (sameKey ▸ indexedKeyMember))
      refine ⟨(keyOf head, head) :: tailIndex, ?_⟩
      simp [buildIndex, tailBuilt, insertSignature, headValid, headKeyNotIndexed]

theorem buildIndex_exists_iff_publicApiWellFormed (exports : List PublicSignature) :
    (∃ index, buildIndex exports = some index) ↔ publicApiWellFormedBool exports = true := by
  constructor
  · rintro ⟨index, built⟩
    exact buildIndex_implies_publicApiWellFormed exports index built
  · exact buildIndex_of_publicApiWellFormed exports

theorem indexedTablesEquivalent_implies_publicApiEquivalent
    (leftExports rightExports : List PublicSignature)
    (leftIndex rightIndex : ApiIndex)
    (leftBuilt : buildIndex leftExports = some leftIndex)
    (rightBuilt : buildIndex rightExports = some rightIndex)
    (indicesAgree : indexedTablesEquivalentBool leftIndex rightIndex = true) :
    publicApiEquivalentBool leftExports rightExports = true := by
  have leftLength := buildIndex_length leftExports leftIndex leftBuilt
  have rightLength := buildIndex_length rightExports rightIndex rightBuilt
  have indexParts :
      ((leftIndex.length == rightIndex.length) = true ∧
        leftIndex.all (fun entry => rightIndex.any (indexedEntryEquivalentBool entry)) = true) ∧
      rightIndex.all (fun entry => leftIndex.any (fun candidate =>
        indexedEntryEquivalentBool candidate entry)) = true := by
    simpa only [indexedTablesEquivalentBool, Bool.and_eq_true] using indicesAgree
  have exportLength : (leftExports.length == rightExports.length) = true := by
    have lengthEq : leftExports.length = rightExports.length := by
      have indicesLength : leftIndex.length = rightIndex.length := by
        exact beq_iff_eq.mp indexParts.1.1
      omega
    simp [lengthEq]
  unfold publicApiEquivalentBool
  apply Bool.and_eq_true_iff.mpr
  constructor
  · apply Bool.and_eq_true_iff.mpr
    constructor
    · exact exportLength
    · apply List.all_eq_true.mpr
      intro signature signatureMember
      have leftEntryMember := (buildIndex_represents leftExports leftIndex leftBuilt signature).mp
        signatureMember
      have indexedMatch := (List.all_eq_true.mp indexParts.1.2)
        (keyOf signature, signature) leftEntryMember
      obtain ⟨entry, entryMember, entryEquivalent⟩ := List.any_eq_true.mp indexedMatch
      have entrySound := buildIndex_entry_sound rightExports rightIndex rightBuilt entry entryMember
      have entryFields : decide ((keyOf signature, signature).1 = entry.1) = true ∧
          signatureContractEquivalentBool signature entry.2 = true := by
        simpa only [indexedEntryEquivalentBool, Bool.and_eq_true] using entryEquivalent
      have contract := entryFields.2
      have observedMember : entry.2 ∈ rightExports := entrySound.1
      apply List.any_eq_true.mpr
      exact ⟨entry.2, observedMember, contract⟩
  · apply List.all_eq_true.mpr
    intro signature signatureMember
    have rightEntryMember := (buildIndex_represents rightExports rightIndex rightBuilt signature).mp
      signatureMember
    have indexedMatch := (List.all_eq_true.mp indexParts.2)
      (keyOf signature, signature) rightEntryMember
    obtain ⟨entry, entryMember, entryEquivalent⟩ := List.any_eq_true.mp indexedMatch
    have entrySound := buildIndex_entry_sound leftExports leftIndex leftBuilt entry entryMember
    have entryFields : decide (entry.1 = (keyOf signature, signature).1) = true ∧
        signatureContractEquivalentBool entry.2 signature = true := by
      simpa only [indexedEntryEquivalentBool, Bool.and_eq_true] using entryEquivalent
    have observedMember : entry.2 ∈ leftExports := entrySound.1
    apply List.any_eq_true.mpr
    exact ⟨entry.2, observedMember, entryFields.2⟩

theorem indexedTablesEquivalent_iff_publicApiEquivalent
    (leftExports rightExports : List PublicSignature)
    (leftIndex rightIndex : ApiIndex)
    (leftBuilt : buildIndex leftExports = some leftIndex)
    (rightBuilt : buildIndex rightExports = some rightIndex) :
    indexedTablesEquivalentBool leftIndex rightIndex = true ↔
      publicApiEquivalentBool leftExports rightExports = true := by
  constructor
  · exact indexedTablesEquivalent_implies_publicApiEquivalent
      leftExports rightExports leftIndex rightIndex leftBuilt rightBuilt
  · intro publicAgreement
    have publicParts :
        ((leftExports.length == rightExports.length) = true ∧
          leftExports.all (fun signature => rightExports.any
            (signatureContractEquivalentBool signature)) = true) ∧
        rightExports.all (fun signature => leftExports.any
          (fun other => signatureContractEquivalentBool other signature)) = true := by
      simpa only [publicApiEquivalentBool, Bool.and_eq_true] using publicAgreement
    have tableLengths : (leftIndex.length == rightIndex.length) = true := by
      have exportLengths : leftExports.length = rightExports.length :=
        beq_iff_eq.mp publicParts.1.1
      have indexLengths : leftIndex.length = rightIndex.length := by
        rw [buildIndex_length leftExports leftIndex leftBuilt,
          buildIndex_length rightExports rightIndex rightBuilt]
        exact exportLengths
      exact beq_iff_eq.mpr indexLengths
    have leftEntriesMatch : leftIndex.all (fun entry =>
        rightIndex.any (indexedEntryEquivalentBool entry)) = true := by
      apply List.all_eq_true.mpr
      intro entry entryMember
      have leftEntrySound := buildIndex_entry_sound
        leftExports leftIndex leftBuilt entry entryMember
      have apiMatch := (List.all_eq_true.mp publicParts.1.2)
        entry.2 leftEntrySound.1
      obtain ⟨rightSignature, rightSignatureMember, contractMatch⟩ :=
        List.any_eq_true.mp apiMatch
      have rightEntryMember :=
        (buildIndex_represents rightExports rightIndex rightBuilt rightSignature).mp
          rightSignatureMember
      have contractKey := signatureContractEquivalentBool_name_arity
        entry.2 rightSignature contractMatch
      have sameKey : keyOf entry.2 = keyOf rightSignature :=
        Prod.ext contractKey.1 contractKey.2
      have tableKey : entry.1 = keyOf rightSignature := leftEntrySound.2.trans sameKey
      apply List.any_eq_true.mpr
      refine ⟨(keyOf rightSignature, rightSignature), rightEntryMember, ?_⟩
      simp [indexedEntryEquivalentBool, tableKey, contractMatch]
    have rightEntriesMatch : rightIndex.all (fun entry =>
        leftIndex.any (fun candidate => indexedEntryEquivalentBool candidate entry)) = true := by
      apply List.all_eq_true.mpr
      intro entry entryMember
      have rightEntrySound := buildIndex_entry_sound
        rightExports rightIndex rightBuilt entry entryMember
      have apiMatch := (List.all_eq_true.mp publicParts.2)
        entry.2 rightEntrySound.1
      obtain ⟨leftSignature, leftSignatureMember, contractMatch⟩ :=
        List.any_eq_true.mp apiMatch
      have leftEntryMember :=
        (buildIndex_represents leftExports leftIndex leftBuilt leftSignature).mp
          leftSignatureMember
      have contractKey := signatureContractEquivalentBool_name_arity
        leftSignature entry.2 contractMatch
      have sameKey : keyOf leftSignature = keyOf entry.2 :=
        Prod.ext contractKey.1 contractKey.2
      have tableKey : keyOf leftSignature = entry.1 := sameKey.trans rightEntrySound.2.symm
      apply List.any_eq_true.mpr
      refine ⟨(keyOf leftSignature, leftSignature), leftEntryMember, ?_⟩
      simp [indexedEntryEquivalentBool, tableKey, contractMatch]
    unfold indexedTablesEquivalentBool
    apply Bool.and_eq_true_iff.mpr
    constructor
    · apply Bool.and_eq_true_iff.mpr
      exact ⟨tableLengths, leftEntriesMatch⟩
    · exact rightEntriesMatch

def compareIndexedExports (left right : List PublicSignature) : Bool :=
  match buildIndex left, buildIndex right with
  | some leftIndex, some rightIndex => indexedTablesEquivalentBool leftIndex rightIndex
  | _, _ => false

theorem compareIndexedExports_iff (left right : List PublicSignature) :
    compareIndexedExports left right = true ↔
      publicApiWellFormed left ∧ publicApiWellFormed right ∧ publicApiEquivalent left right := by
  constructor
  · intro accepted
    cases leftBuilt : buildIndex left with
    | none => simp [compareIndexedExports, leftBuilt] at accepted
    | some leftIndex =>
        cases rightBuilt : buildIndex right with
        | none => simp [compareIndexedExports, leftBuilt, rightBuilt] at accepted
        | some rightIndex =>
            have indexedAgreement :
                indexedTablesEquivalentBool leftIndex rightIndex = true := by
              simpa [compareIndexedExports, leftBuilt, rightBuilt] using accepted
            have apiAgreement :=
              (indexedTablesEquivalent_iff_publicApiEquivalent left right leftIndex rightIndex
                leftBuilt rightBuilt).mp indexedAgreement
            have leftWellFormedBool := buildIndex_implies_publicApiWellFormed
              left leftIndex leftBuilt
            have rightWellFormedBool := buildIndex_implies_publicApiWellFormed
              right rightIndex rightBuilt
            exact ⟨by simpa [publicApiWellFormed] using leftWellFormedBool,
              by simpa [publicApiWellFormed] using rightWellFormedBool,
              by simpa [publicApiEquivalent] using apiAgreement⟩
  · rintro ⟨leftWellFormed, rightWellFormed, apiEquivalent⟩
    have leftWellFormedBool : publicApiWellFormedBool left = true := by
      simpa [publicApiWellFormed] using leftWellFormed
    have rightWellFormedBool : publicApiWellFormedBool right = true := by
      simpa [publicApiWellFormed] using rightWellFormed
    have apiEquivalentBool : publicApiEquivalentBool left right = true := by
      simpa [publicApiEquivalent] using apiEquivalent
    obtain ⟨leftIndex, leftBuilt⟩ := buildIndex_of_publicApiWellFormed left leftWellFormedBool
    obtain ⟨rightIndex, rightBuilt⟩ := buildIndex_of_publicApiWellFormed right rightWellFormedBool
    have indexedAgreement :=
      (indexedTablesEquivalent_iff_publicApiEquivalent left right leftIndex rightIndex
        leftBuilt rightBuilt).mpr apiEquivalentBool
    simpa [compareIndexedExports, leftBuilt, rightBuilt] using indexedAgreement

def setOrderDemoLeft : PublicSignature :=
  { name := "encode"
    parameterTypes := ["Bytes"]
    resultType := "Bytes"
    arity := 1
    latentEffects := ["io", "filesystem"]
    throws := ["EncodeError", "TransportError"]
    capabilities := ["write", "network"] }

def setOrderDemoRight : PublicSignature :=
  { setOrderDemoLeft with
    latentEffects := ["filesystem", "io"]
    throws := ["TransportError", "EncodeError"]
    capabilities := ["network", "write"] }

theorem indexed_set_order_is_publicly_equivalent :
    publicApiEquivalentBool [setOrderDemoLeft] [setOrderDemoRight] = true := by
  apply indexedTablesEquivalent_implies_publicApiEquivalent
    [setOrderDemoLeft] [setOrderDemoRight]
    [(keyOf setOrderDemoLeft, setOrderDemoLeft)]
    [(keyOf setOrderDemoRight, setOrderDemoRight)]
  · decide +kernel
  · decide +kernel
  · decide +kernel

def duplicateArityDemoSignature : PublicSignature :=
  { arityOneDemoSignature with parameterTypes := ["Bool"] }

theorem duplicate_name_arity_index_is_rejected :
    buildIndex [arityOneDemoSignature, duplicateArityDemoSignature] = none := by
  decide +kernel

end Uniform.ReaderConditionals.ApiIndex
