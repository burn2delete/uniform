import Lean.Data.Json
import Receipt
import ReplacementSound
import ApiIndex
import Uniform.ReaderConditionals.Portability
import Uniform.ReaderConditionals.PortabilityLaws

open Lean
open Uniform.ReaderConditionals
open Uniform.ReaderConditionals.Portability
open Uniform.ReaderConditionals.ApiIndex
open Uniform.ReaderConditionals.Receipt

namespace Uniform.ReaderConditionals.MatrixCorrespondence.Runner

structure ComparisonObservation where
  passed : Bool
  exports : List PublicSignature
  deriving DecidableEq, Repr

structure MatrixInput where
  destinations : List Descriptor
  matrix : PortableMatrix
  result : ComparisonObservation
  comparisons : List ComparisonObservation

def parseSignature (value : Json) : Except String PublicSignature := do
  let name ← Receipt.stringField value "name"
  let parameterTypes ← Receipt.stringsField value "parameterTypes"
  let resultType ← Receipt.stringField value "resultType"
  let arity ← Receipt.natField value "arity"
  let latentEffects ← Receipt.stringsField value "latentEffects"
  let throws ← Receipt.stringsField value "throws"
  let capabilities ← Receipt.stringsField value "capabilities"
  pure ⟨name, parameterTypes, resultType, arity, latentEffects, throws, capabilities⟩

def parseConfiguration (value : Json) : Except String CheckedConfiguration := do
  let descriptor ← Receipt.parseDescriptor (← Receipt.field value "descriptor")
  let sourceIdentity ← Receipt.stringField value "sourceIdentity"
  let sourceHash ← Receipt.stringField value "sourceHash"
  let moduleId ← Receipt.stringField value "moduleId"
  let declaredTargets ← Receipt.stringsField value "declaredTargets"
  let portable ← Receipt.boolField value "portable"
  let checked ← Receipt.boolField value "checked"
  let exports ← (← Receipt.arrayField value "exports").mapM parseSignature
  let privateImplementationId ← Receipt.stringField value "privateImplementationId"
  pure ⟨descriptor, sourceIdentity, sourceHash, moduleId, declaredTargets,
    portable, checked, exports, privateImplementationId⟩

def parseObservation (value : Json) : Except String ComparisonObservation := do
  let passed ← Receipt.boolField value "passed"
  let exports ← (← Receipt.arrayField value "exports").mapM parseSignature
  pure ⟨passed, exports⟩

def parseMatrixInput (value : Json) : Except String MatrixInput := do
  let declaredTargets ← Receipt.stringsField value "declaredTargets"
  let destinations ←
    (← Receipt.arrayField value "destinations").mapM Receipt.parseDescriptor
  let configurations ←
    (← Receipt.arrayField value "configurations").mapM parseConfiguration
  let result ← parseObservation (← Receipt.field value "result")
  let comparisons ← (← Receipt.arrayField value "comparisons").mapM parseObservation
  if configurations.any (fun configuration =>
      !Receipt.digestShape configuration.sourceIdentity ||
      !Receipt.digestShape configuration.sourceHash) then
    throw "a configuration source identity or content hash is not canonical SHA-256"
  pure ⟨destinations, ⟨declaredTargets, configurations⟩, result, comparisons⟩

/-- Preserve source row order: first application per target is its representative. -/
def splitRepresentativeRows (seen : List Platform) :
    List CheckedConfiguration → List CheckedConfiguration × List CheckedConfiguration
  | [] => ([], [])
  | configuration :: rest =>
      if configuration.descriptor.target ∈ seen then
        let (representatives, extras) := splitRepresentativeRows seen rest
        (representatives, configuration :: extras)
      else
        let (representatives, extras) :=
          splitRepresentativeRows (configuration.descriptor.target :: seen) rest
        (configuration :: representatives, extras)

def splitRepresentatives (configurations : List CheckedConfiguration) :
    List CheckedConfiguration × List CheckedConfiguration :=
  splitRepresentativeRows [] configurations

def destinationsMatch (destinations : List Descriptor)
    (configurations : List CheckedConfiguration) : Bool :=
  match destinations, configurations with
  | [], [] => true
  | destination :: ds, configuration :: cs =>
      descriptorsEquivalentBool destination configuration.descriptor &&
      destinationsMatch ds cs
  | _, _ => false

def modelCompare (targets : List Platform) (configurations : List CheckedConfiguration) :
    Option (List PublicSignature) :=
  match comparePortableMatrix ⟨targets, configurations⟩ with
  | .accepted exports => some exports
  | .refused => none

def rowTarget (configuration : CheckedConfiguration) : Platform :=
  configuration.descriptor.target

def replacementOutput (targets : List Platform)
    (representatives : List CheckedConfiguration) (configuration : CheckedConfiguration) :
    Option (List PublicSignature) :=
  modelCompare targets (replaceTarget rowTarget representatives configuration)

def replacementChecks (targets : List Platform)
    (representatives extras : List CheckedConfiguration)
    (baseline : List PublicSignature) : Bool :=
  match extras with
  | [] => true
  | configuration :: rest =>
      decide (replacementOutput targets representatives configuration = some baseline) &&
      replacementChecks targets representatives rest baseline

def observationsMatch (observations : List ComparisonObservation)
    (expected : List (List PublicSignature)) : Bool :=
  match observations, expected with
  | [], [] => true
  | observation :: os, exports :: es =>
      observation.passed && decide (observation.exports = exports) && observationsMatch os es
  | _, _ => false

/-- Replay the implementation's name/arity indexing step over each
    independently extracted table, including additional versions. -/
def indexedRowsMatch (input : MatrixInput) : Bool :=
  input.matrix.configurations.all (fun row =>
    compareIndexedExports input.result.exports row.exports)

def productionChecks (input : MatrixInput) : List Bool :=
  let (representatives, extras) := splitRepresentatives input.matrix.configurations
  let targets := input.matrix.declaredTargets
  [destinationsMatch input.destinations input.matrix.configurations,
   input.result.passed,
   indexedRowsMatch input,
   decide (modelCompare targets representatives = some input.result.exports),
   replacementChecks targets representatives extras input.result.exports,
   decide (modelCompare targets input.matrix.configurations = some input.result.exports),
   observationsMatch input.comparisons
     (List.replicate (extras.length + 1) input.result.exports)]

def productionMatrixCheck (input : MatrixInput) : Bool :=
  (productionChecks input).all (fun check => check)

theorem productionMatrixCheck_flag (input : MatrixInput) (flag : Bool)
    (member : flag ∈ productionChecks input)
    (accepted : productionMatrixCheck input = true) : flag = true := by
  have allChecks : ∀ check ∈ productionChecks input, check = true := by
    simpa [productionMatrixCheck] using (List.all_eq_true.mp accepted)
  exact allChecks flag member

def modifyListAt {α : Type} : List α → Nat → (α → α) → List α
  | [], _, _ => []
  | item :: rest, 0, update => update item :: rest
  | item :: rest, index + 1, update => item :: modifyListAt rest index update

def verifyJson (json : Json) : Except String MatrixInput :=
  match parseMatrixInput json with
  | .error error => .error error
  | .ok input =>
      if productionMatrixCheck input then .ok input
      else .error "production portability matrix receipt did not match the shared model"

def alteredSourceHash (configuration : CheckedConfiguration) : CheckedConfiguration :=
  { configuration with sourceHash :=
      if configuration.sourceHash == "sha256:" ++ String.ofList (List.replicate 64 '0')
      then "sha256:" ++ String.ofList (List.replicate 64 '1')
      else "sha256:" ++ String.ofList (List.replicate 64 '0') }

def alteredSignature (signature : PublicSignature) : PublicSignature :=
  { signature with resultType :=
      if signature.resultType == "uniform/matrix-mutated"
      then "uniform/matrix-mutated-again" else "uniform/matrix-mutated" }

def alteredApi (configuration : CheckedConfiguration) : CheckedConfiguration :=
  let exports := modifyListAt configuration.exports 0 alteredSignature
  { configuration with exports := exports }

def mutationSource (input : MatrixInput) : MatrixInput :=
  let configurations := modifyListAt input.matrix.configurations 1 alteredSourceHash
  { input with matrix := { input.matrix with configurations := configurations } }

def mutationAbi (input : MatrixInput) : MatrixInput :=
  let configurations := modifyListAt input.matrix.configurations 1 alteredApi
  { input with matrix := { input.matrix with configurations := configurations } }

def mutationDuplicateArity (input : MatrixInput) : MatrixInput :=
  let configurations := modifyListAt input.matrix.configurations 1 (fun row =>
    { row with exports := row.exports ++ row.exports.take 1 })
  { input with matrix := { input.matrix with configurations := configurations } }

def mutationMissingConfiguration (input : MatrixInput) : MatrixInput :=
  { input with
    matrix := { input.matrix with configurations := input.matrix.configurations.dropLast } }

def mutationDuplicatedConfiguration (input : MatrixInput) : MatrixInput :=
  match input.matrix.configurations, input.destinations with
  | configuration :: _, destination :: _ =>
      { input with
        destinations := input.destinations ++ [destination]
        matrix := { input.matrix with configurations := input.matrix.configurations ++ [configuration] } }
  | _, _ => input

def mutationComparisonObservation (input : MatrixInput) : MatrixInput :=
  { input with comparisons :=
      modifyListAt input.comparisons 0 (fun observation =>
        { observation with passed := false }) }

def mutationResults (input : MatrixInput) : List (String × Bool) :=
  [("sourceHash", !productionMatrixCheck (mutationSource input)),
   ("publicApi", !productionMatrixCheck (mutationAbi input)),
   ("duplicateArity", !indexedRowsMatch (mutationDuplicateArity input) &&
     !productionMatrixCheck (mutationDuplicateArity input)),
   ("missingConfiguration", !productionMatrixCheck (mutationMissingConfiguration input)),
   ("duplicateConfiguration", !productionMatrixCheck (mutationDuplicatedConfiguration input)),
   ("comparisonObservation", !productionMatrixCheck (mutationComparisonObservation input))]

theorem modelCompare_some_iff (targets : List Platform)
    (configurations : List CheckedConfiguration) (exports : List PublicSignature) :
    modelCompare targets configurations = some exports ↔
      comparePortableMatrix ⟨targets, configurations⟩ = .accepted exports := by
  unfold modelCompare
  cases comparePortableMatrix ⟨targets, configurations⟩ <;> simp

theorem productionMatrixCheck_sound (input : MatrixInput)
    (accepted : productionMatrixCheck input = true) :
    comparePortableMatrix input.matrix = .accepted input.result.exports := by
  have fullCheck := productionMatrixCheck_flag input
    (decide (modelCompare input.matrix.declaredTargets input.matrix.configurations =
      some input.result.exports)) (by simp [productionChecks]) accepted
  have fullModel : modelCompare input.matrix.declaredTargets input.matrix.configurations =
      some input.result.exports := of_decide_eq_true fullCheck
  exact (modelCompare_some_iff input.matrix.declaredTargets
    input.matrix.configurations input.result.exports).mp fullModel

theorem verifyJson_accepted (json : Json) (input : MatrixInput)
    (verified : verifyJson json = .ok input) :
    productionMatrixCheck input = true := by
  unfold verifyJson at verified
  cases hParsed : parseMatrixInput json with
  | error error => simp [hParsed] at verified
  | ok parsed =>
      cases hCheck : productionMatrixCheck parsed with
      | false => simp [hParsed, hCheck] at verified
      | true =>
          simp [hParsed, hCheck] at verified
          cases verified
          exact hCheck

theorem verifyJson_sound (json : Json) (input : MatrixInput)
    (verified : verifyJson json = .ok input) :
    comparePortableMatrix input.matrix = .accepted input.result.exports := by
  exact productionMatrixCheck_sound input (verifyJson_accepted json input verified)

theorem productionMatrixCheck_indexed (input : MatrixInput)
    (accepted : productionMatrixCheck input = true) :
    ∀ row ∈ input.matrix.configurations,
      compareIndexedExports input.result.exports row.exports = true := by
  have indexed := productionMatrixCheck_flag input (indexedRowsMatch input)
    (by simp [productionChecks]) accepted
  exact List.all_eq_true.mp indexed

theorem verifyJson_indexed_sound (json : Json) (input : MatrixInput)
    (verified : verifyJson json = .ok input) :
    ∀ row ∈ input.matrix.configurations,
      compareIndexedExports input.result.exports row.exports = true ∧
      publicApiWellFormed input.result.exports ∧ publicApiWellFormed row.exports ∧
      publicApiEquivalent input.result.exports row.exports := by
  have accepted := verifyJson_accepted json input verified
  intro row member
  have indexed := productionMatrixCheck_indexed input accepted row member
  exact ⟨indexed, (compareIndexedExports_iff _ _).mp indexed⟩

theorem modelCompare_sound (targets : List Platform)
    (configurations : List CheckedConfiguration) (exports : List PublicSignature)
    (accepted : modelCompare targets configurations = some exports) :
    ∀ configuration ∈ configurations,
      publicApiEquivalent exports configuration.exports := by
  have acceptedModel := (modelCompare_some_iff targets configurations exports).mp accepted
  have valid := comparePortableMatrix_accepted_implies_valid
    ⟨targets, configurations⟩ exports acceptedModel
  rcases valid with ⟨_, nonempty, _, _, _, _, _, _, _, agree⟩
  have outputIsFirst : exports = firstPublicApi configurations := by
    unfold comparePortableMatrix at acceptedModel
    by_cases isValid : matrixValid ⟨targets, configurations⟩
    · simp [isValid] at acceptedModel
      exact acceptedModel.symm
    · simp [isValid] at acceptedModel
  intro configuration member
  have rowAgree := publicApisAgree_reference_equivalent configurations agree
    configuration member
  rw [outputIsFirst]
  exact rowAgree

theorem productionReplacementSequenceSound
    (targets : List Platform)
    (rows representatives extras : List CheckedConfiguration)
    (baseline : List PublicSignature)
    (baseAccepted : modelCompare targets representatives = some baseline)
    (replacementsAccepted : ∀ configuration ∈ extras,
      replacementOutput targets representatives configuration = some baseline)
    (rowsCovered : ∀ configuration ∈ rows,
      configuration ∈ representatives ∨ configuration ∈ extras)
    (representativesCoverExtras : ∀ configuration ∈ extras,
      ∃ representative ∈ representatives,
        representative.descriptor.target = configuration.descriptor.target) :
    ∀ configuration ∈ rows, publicApiEquivalent baseline configuration.exports := by
  apply MatrixCorrespondence.representative_replacement_sound
    (fun actual expected => publicApiEquivalent expected actual) rowTarget
    CheckedConfiguration.exports (modelCompare targets)
  · exact modelCompare_sound targets
  · exact baseAccepted
  · intro configuration member
    exact replacementsAccepted configuration member
  · exact rowsCovered
  · exact representativesCoverExtras

theorem replacementChecks_sound
    (targets : List Platform)
    (representatives extras : List CheckedConfiguration)
    (baseline : List PublicSignature)
    (accepted : replacementChecks targets representatives extras baseline = true) :
    ∀ configuration ∈ extras,
      replacementOutput targets representatives configuration = some baseline := by
  induction extras with
  | nil => intro configuration member; cases member
  | cons head tail ih =>
      intro configuration member
      have pieces : replacementOutput targets representatives head = some baseline ∧
          replacementChecks targets representatives tail baseline = true := by
        simpa [replacementChecks] using accepted
      rcases List.mem_cons.mp member with same | inTail
      · subst configuration
        exact pieces.1
      · exact ih pieces.2 configuration inTail

theorem splitRepresentatives_partition (configurations : List CheckedConfiguration) :
    ∀ configuration ∈ configurations,
      configuration ∈ (splitRepresentatives configurations).1 ∨
      configuration ∈ (splitRepresentatives configurations).2 := by
  have aux (seen : List Platform) (rows : List CheckedConfiguration) :
      ∀ configuration ∈ rows,
        configuration ∈ (splitRepresentativeRows seen rows).1 ∨
        configuration ∈ (splitRepresentativeRows seen rows).2 := by
    induction rows generalizing seen with
    | nil => intro configuration member; cases member
    | cons head tail ih =>
        intro configuration member
        rcases List.mem_cons.mp member with same | inTail
        · subst configuration
          by_cases alreadySeen : head.descriptor.target ∈ seen
          · simp [splitRepresentativeRows, alreadySeen]
          · simp [splitRepresentativeRows, alreadySeen]
        · by_cases alreadySeen : head.descriptor.target ∈ seen
          · rcases ih seen configuration inTail with inRep | inExtra
            · simp [splitRepresentativeRows, alreadySeen, inRep]
            · simp [splitRepresentativeRows, alreadySeen, inExtra]
          · rcases ih (head.descriptor.target :: seen) configuration inTail with
              inRep | inExtra
            · simp [splitRepresentativeRows, alreadySeen, inRep]
            · simp [splitRepresentativeRows, alreadySeen, inExtra]
  exact aux [] configurations

theorem splitExtras_have_representative (configurations : List CheckedConfiguration) :
    ∀ configuration ∈ (splitRepresentatives configurations).2,
      ∃ representative ∈ (splitRepresentatives configurations).1,
        representative.descriptor.target = configuration.descriptor.target := by
  have aux (seen : List Platform) (rows : List CheckedConfiguration) :
      ∀ configuration ∈ (splitRepresentativeRows seen rows).2,
        configuration.descriptor.target ∈ seen ∨
        ∃ representative ∈ (splitRepresentativeRows seen rows).1,
          representative.descriptor.target = configuration.descriptor.target := by
    induction rows generalizing seen with
    | nil => intro configuration member; cases member
    | cons head tail ih =>
        intro configuration member
        by_cases alreadySeen : head.descriptor.target ∈ seen
        · simp [splitRepresentativeRows, alreadySeen] at member ⊢
          rcases member with same | inTail
          · subst configuration
            exact Or.inl alreadySeen
          · exact ih seen configuration inTail
        · simp [splitRepresentativeRows, alreadySeen] at member ⊢
          rcases ih (head.descriptor.target :: seen) configuration member with
            inSeen | ⟨representative, inTailRepresentatives, sameTarget⟩
          · rcases List.mem_cons.mp inSeen with same | inSeenTail
            · exact Or.inr (Or.inl same.symm)
            · exact Or.inl inSeenTail
          · exact Or.inr (Or.inr ⟨representative, inTailRepresentatives, sameTarget⟩)
  intro configuration member
  have result := aux [] configurations configuration member
  rcases result with inSeen | represented
  · cases inSeen
  · exact represented

theorem productionMatrixCheck_replacements_sound (input : MatrixInput)
    (accepted : productionMatrixCheck input = true) :
    comparePortableMatrix input.matrix = .accepted input.result.exports ∧
      (∀ configuration ∈ input.matrix.configurations,
        publicApiEquivalent input.result.exports configuration.exports) ∧
      input.result.passed = true ∧
      observationsMatch input.comparisons
        (List.replicate ((splitRepresentatives input.matrix.configurations).2.length + 1)
          input.result.exports) = true := by
  let representatives := (splitRepresentatives input.matrix.configurations).1
  let extras := (splitRepresentatives input.matrix.configurations).2
  have baselineFlag := productionMatrixCheck_flag input
    (decide (modelCompare input.matrix.declaredTargets representatives =
      some input.result.exports)) (by simp [productionChecks, representatives]) accepted
  have baseline : modelCompare input.matrix.declaredTargets representatives =
      some input.result.exports := of_decide_eq_true baselineFlag
  have replacementFlag := productionMatrixCheck_flag input
    (replacementChecks input.matrix.declaredTargets representatives extras input.result.exports)
    (by simp [productionChecks, representatives, extras]) accepted
  have replacementResults := replacementChecks_sound input.matrix.declaredTargets
    representatives extras input.result.exports replacementFlag
  have partition := splitRepresentatives_partition input.matrix.configurations
  have covered : ∀ configuration ∈ input.matrix.configurations,
      configuration ∈ representatives ∨ configuration ∈ extras := by
    simpa [representatives, extras] using partition
  have hasRepresentative := splitExtras_have_representative input.matrix.configurations
  have extrasHaveRepresentative : ∀ configuration ∈ extras,
      ∃ representative ∈ representatives,
        representative.descriptor.target = configuration.descriptor.target := by
    simpa [representatives, extras] using hasRepresentative
  have rowAgreement := productionReplacementSequenceSound input.matrix.declaredTargets
    input.matrix.configurations representatives extras input.result.exports baseline
    replacementResults covered extrasHaveRepresentative
  have resultFlag := productionMatrixCheck_flag input input.result.passed
    (by simp [productionChecks]) accepted
  have observationsFlag := productionMatrixCheck_flag input
    (observationsMatch input.comparisons
      (List.replicate (extras.length + 1) input.result.exports))
    (by simp [productionChecks, extras]) accepted
  have modelAgreement := productionMatrixCheck_sound input accepted
  refine ⟨modelAgreement, rowAgreement, resultFlag, ?_⟩
  simpa [extras] using observationsFlag

theorem verifyJson_replacements_sound (json : Json) (input : MatrixInput)
    (verified : verifyJson json = .ok input) :
    comparePortableMatrix input.matrix = .accepted input.result.exports ∧
      (∀ configuration ∈ input.matrix.configurations,
        publicApiEquivalent input.result.exports configuration.exports) ∧
      input.result.passed = true ∧
      observationsMatch input.comparisons
        (List.replicate ((splitRepresentatives input.matrix.configurations).2.length + 1)
          input.result.exports) = true := by
  exact productionMatrixCheck_replacements_sound input (verifyJson_accepted json input verified)

end Uniform.ReaderConditionals.MatrixCorrespondence.Runner
