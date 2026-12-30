import Lean.Data.Json
import Uniform.ReaderConditionals.Model
import Uniform.ReaderConditionals.SelectedEquality
import Uniform.ReaderConditionals.Admission
import Uniform.ReaderConditionals.AdmissionLaws

open Lean
open Uniform.ReaderConditionals
open Uniform.ReaderConditionals.SelectedEquality
open Uniform.ReaderConditionals.Admission

namespace Uniform.ReaderConditionals.Receipt

def field (value : Json) (key : String) : Except String Json := value.getObjVal? key
def stringField (value : Json) (key : String) : Except String String := do
  let item ← field value key
  item.getStr?
def natField (value : Json) (key : String) : Except String Nat := do
  let item ← field value key
  item.getNat?
def boolField (value : Json) (key : String) : Except String Bool := do
  let item ← field value key
  item.getBool?
def arrayField (value : Json) (key : String) : Except String (List Json) := do
  let item ← field value key
  return (← item.getArr?).toList
def asString (value : Json) : Except String String := value.getStr?
def asNat (value : Json) : Except String Nat := value.getNat?
def spanField (value : Json) (key : String) : Except String Span := do
  let span ← field value key
  let start ← natField span "start"
  let stop ← natField span "stop"
  if start > stop then throw "span start is after span stop"
  pure ⟨start, stop⟩
def stringsField (value : Json) (key : String) : Except String (List String) := do
  (← arrayField value key).mapM asString
def natsField (value : Json) (key : String) : Except String (List Nat) := do
  (← arrayField value key).mapM asNat

def dimensionOf (value : String) : Except String Dimension :=
  match value with
  | "target" => pure .target
  | "runtime" => pure .runtime
  | "os" => pure .os
  | "arch" => pure .arch
  | "hardware" => pure .hardware
  | "platform" => pure .platform
  | _ => throw s!"unknown platform dimension: {value}"

def parsePlatformSpec (value : Json) : Except String PlatformSpec := do
  let name ← stringField value "name"
  let dimension ← dimensionOf (← stringField value "dimension")
  let scheme ← stringField value "scheme"
  if scheme != "decimal" then throw s!"unknown version scheme: {scheme}"
  pure ⟨name, dimension, .decimal⟩

def parseBackendSpec (value : Json) : Except String BackendSpec := do
  let name ← stringField value "name"
  let selectors ← stringsField value "selectors"
  let platforms ← stringsField value "platforms"
  pure ⟨name, selectors, platforms⟩

def parseRegistry (value : Json) : Except String Registry := do
  let schemaVersion ← natField value "schemaVersion"
  let revision ← stringField value "revision"
  let platforms ← (← arrayField value "platforms").mapM parsePlatformSpec
  let backends ← (← arrayField value "backends").mapM parseBackendSpec
  pure ⟨schemaVersion, revision, platforms, backends⟩

def parseVersionText (text : String) : Except String Version := do
  match parseVersionName ("v" ++ text) with
  | some version => pure version
  | none => throw s!"invalid normalized version string: {text}"

def parsePlatformVersion (value : Json) : Except String (Platform × Option Version) := do
  let parts ← value.getArr?
  if parts.size != 2 then throw "descriptor platform entry must have two items"
  let platform ← asString parts[0]!
  let versionJson := parts[1]!
  let version ← if versionJson == Json.null then pure none
    else some <$> (asString versionJson >>= parseVersionText)
  pure (platform, version)

def parseDescriptor (value : Json) : Except String Descriptor := do
  let registryRevision ← stringField value "registryRevision"
  let target ← stringField value "target"
  let platforms ← (← arrayField value "platforms").mapM parsePlatformVersion
  let locked ← boolField value "locked"
  pure ⟨registryRevision, target, platforms, locked⟩

partial def parseRawForm (value : Json) : Except String RawForm := do
  let id ← natField value "id"
  let span ← spanField value "span"
  let raw ← stringField value "raw"
  let nodeJson ← field value "node"
  let tag ← stringField nodeJson "tag"
  match tag with
  | "keyword" => return .keyword id span raw (← stringField nodeJson "text")
  | "symbol" => return .symbol id span raw (← stringField nodeJson "text")
  | "atom" => return .atom id span raw (← stringField nodeJson "text")
  | "collection" =>
      let kind ← stringField nodeJson "kind"
      let children ← (← arrayField nodeJson "children").mapM parseRawForm
      return .collection id span raw kind children
  | "abbreviation" =>
      let kind ← stringField nodeJson "kind"
      let children ← (← arrayField nodeJson "children").mapM parseRawForm
      return .abbreviation id span raw kind children
  | "conditional" =>
      let splice ← boolField nodeJson "splice"
      let pairs ← parseRawForm (← field nodeJson "pairs")
      return .conditional id span raw splice pairs
  | _ => throw s!"unknown raw form tag: {tag}"

partial def parseSelectedForm (value : Json) : Except String SelectedForm := do
  let sourceId ← natField value "sourceId"
  let span ← spanField value "span"
  let raw ← stringField value "raw"
  let nodeJson ← field value "node"
  let tag ← stringField nodeJson "tag"
  let node ← match tag with
    | "keyword" => pure (.keyword raw (← stringField nodeJson "text"))
    | "symbol" => pure (.symbol raw (← stringField nodeJson "text"))
    | "atom" => pure (.atom raw (← stringField nodeJson "text"))
    | "collection" => do
        let kind ← stringField nodeJson "kind"
        let children ← (arrayField nodeJson "children").bind (fun xs => xs.mapM parseSelectedForm)
        pure (.collection raw kind children)
    | "abbreviation" => do
        let kind ← stringField nodeJson "kind"
        let children ← (arrayField nodeJson "children").bind (fun xs => xs.mapM parseSelectedForm)
        pure (.abbreviation raw kind children)
    | _ => throw s!"unknown selected form tag: {tag}"
  pure ⟨sourceId, span, raw, node⟩

structure EdgeRow where
  id : Nat
  parent : Option Nat
  children : List Nat
  deriving DecidableEq, Repr

def parseEdgeRow (value : Json) : Except String EdgeRow := do
  let id ← natField value "id"
  let parentJson ← field value "parent"
  let parent ← if parentJson == Json.null then pure none else some <$> asNat parentJson
  let children ← natsField value "children"
  pure ⟨id, parent, children⟩

structure DecisionReceipt where
  formId : Nat
  selectorId : Nat
  sourceIndex : Nat
  branchId : Nat
  splice : Bool
  insertedIds : List Nat
  span : Span
  deriving DecidableEq, Repr

def parseDecision (value : Json) : Except String DecisionReceipt := do
  let formId ← natField value "formId"
  let selectorId ← natField value "selectorId"
  let sourceIndex ← natField value "sourceIndex"
  let branchId ← natField value "branchId"
  let splice ← boolField value "splice"
  let insertedIds ← natsField value "insertedIds"
  let span ← spanField value "span"
  pure ⟨formId, selectorId, sourceIndex, branchId, splice, insertedIds, span⟩

structure ActualReceipt where
  actualForms : List SelectedForm
  decisions : List DecisionReceipt
  selectedOccurrenceIds : List Nat
  actualRootIds : List Nat
  rawOccurrenceIds : List Nat
  actualOccurrenceIds : List Nat
  actualRows : List EdgeRow
  deriving Repr

structure ActualDiagnostic where
  code : String
  span : Span
  descriptor : Option Descriptor
  conditionalSpan : Option Span
  platform : Option Platform
  deriving DecidableEq, Repr

def parseActualDiagnostic (value : Json) : Except String (Option ActualDiagnostic) := do
  if value == Json.null then pure none
  else
    let code ← stringField value "code"
    let span ← spanField value "span"
    let request ← field value "descriptor"
    let descriptor ← if request == Json.null then pure none else some <$> parseDescriptor request
    let conditionalSpan ← if (← field value "conditionalSpan") == Json.null
      then pure none else some <$> spanField value "conditionalSpan"
    let platformName ← field value "platform"
    let platform ← if platformName == Json.null then pure none else some <$> asString platformName
    pure (some ⟨code, span, descriptor, conditionalSpan, platform⟩)

def parseReceipt (value : Json) : Except String ActualReceipt := do
  let actualForms ← (← arrayField value "actualForms").mapM parseSelectedForm
  let decisions ← (← arrayField value "decisions").mapM parseDecision
  let selectedOccurrenceIds ← natsField value "selectedOccurrenceIds"
  let actualRootIds ← natsField value "actualRootIds"
  let rawOccurrenceIds ← natsField value "rawOccurrenceIds"
  let actualOccurrenceIds ← natsField value "actualOccurrenceIds"
  let actualRows ← (← arrayField value "actualRows").mapM parseEdgeRow
  pure ⟨actualForms, decisions, selectedOccurrenceIds, actualRootIds,
    rawOccurrenceIds, actualOccurrenceIds, actualRows⟩

def digestShape (text : String) : Bool :=
  text.startsWith "sha256:" && text.length == 71 &&
    (text.toList.drop 7).all (fun char =>
      (char.toNat >= 48 && char.toNat <= 57) ||
      (char.toNat >= 97 && char.toNat <= 102))

structure ActiveC2Receipt where
  rawArtifactId : String
  activeArtifactId : String
  sourceArtifactId : String
  selectionIdentity : String
  selectedProjectionId : String
  deriving DecidableEq, Repr

structure ActualAuthority where
  selectedTarget : String
  declaredTargets : List String
  portable : Bool
  deriving DecidableEq, Repr

def parseActualAuthority (value : Json) : Except String (Option ActualAuthority) := do
  if value == Json.null then pure none
  else
    let selectedTarget ← stringField value "selectedTarget"
    let declaredTargets ← stringsField value "declaredTargets"
    let portable ← boolField value "portable"
    pure (some ⟨selectedTarget, declaredTargets, portable⟩)

def parseActiveC2Receipt (value : Json) : Except String (Option ActiveC2Receipt) := do
  if value == Json.null then pure none
  else
    let rawArtifactId ← stringField value "rawArtifactId"
    let activeArtifactId ← stringField value "activeArtifactId"
    let sourceArtifactId ← stringField value "sourceArtifactId"
    let selectionIdentity ← stringField value "selectionIdentity"
    let selectedProjectionId ← stringField value "selectedProjectionId"
    pure (some ⟨rawArtifactId, activeArtifactId, sourceArtifactId,
      selectionIdentity, selectedProjectionId⟩)

def activeC2ReceiptValid (receipt : ActiveC2Receipt) : Bool :=
  receipt.rawArtifactId == receipt.sourceArtifactId &&
  digestShape receipt.rawArtifactId &&
  digestShape receipt.activeArtifactId &&
  digestShape receipt.selectionIdentity &&
  digestShape receipt.selectedProjectionId

def parseMode (text : String) : Except String BuildMode :=
  match text with
  | "local" => pure .local
  | "reproducible" => pure .reproducible
  | _ => throw s!"unknown build mode: {text}"

def parseImplementationIdentities (value : Json) : Except String (List (String × String)) := do
  let registryId ← stringField value "registry-id"
  let selectorsId ← stringField value "selectors-id"
  let projectionId ← stringField value "projection-id"
  let values := [("registry", registryId), ("selectors", selectorsId), ("projection", projectionId)]
  if values.any (fun row => !digestShape row.2) then
    throw "implementation identity is not a canonical SHA-256 digest"
  pure values

structure Input where
  sourceId : String
  sourceDigest : String
  readerRevision : String
  outcome : String
  actualDiagnostic : Option ActualDiagnostic
  activeC2Diagnostic : Option ActualDiagnostic
  registry : Registry
  registryRevision : String
  backend : Backend
  mode : BuildMode
  descriptor : Descriptor
  implementationIdentities : List (String × String)
  activeC2Receipt : Option ActiveC2Receipt
  actualAuthority : Option ActualAuthority
  rawForms : List RawForm
  receipt : ActualReceipt

def parseInput (value : Json) : Except String Input := do
  if (← natField value "schemaVersion") != 1 then throw "unsupported receipt schema"
  let sourceId ← stringField value "sourceId"
  let sourceDigest ← stringField value "sourceDigest"
  let readerRevision ← stringField value "readerRevision"
  let outcome ← stringField value "outcome"
  let actualDiagnostic ← parseActualDiagnostic (← field value "actualDiagnostic")
  let activeC2Diagnostic ← parseActualDiagnostic (← field value "activeC2Diagnostic")
  let registry ← parseRegistry (← field value "registry")
  let registryRevision ← stringField value "registryRevision"
  let backend ← stringField value "backend"
  let mode ← parseMode (← stringField value "mode")
  let descriptor ← parseDescriptor (← field value "descriptor")
  let implementationIdentities ← parseImplementationIdentities (← field value "implementationIdentities")
  let activeC2Receipt ← parseActiveC2Receipt (← field value "activeC2Receipt")
  let actualAuthority ← parseActualAuthority (← field value "actualAuthority")
  let rawForms ← (← arrayField value "rawForms").mapM parseRawForm
  let receipt ← parseReceipt value
  if !digestShape sourceId || !digestShape sourceDigest then
    throw "source identity or source content digest is not a canonical SHA-256 digest"
  if readerRevision != "r2" then throw "unsupported reader revision"
  if outcome != "accepted" && outcome != "rejected" then throw "unknown selection outcome"
  if registryRevision != registry.revision then throw "loaded registry revision does not match the receipt"
  if descriptor.registryRevision != registryRevision then throw "descriptor uses a different registry revision"
  if implementationIdentities.length != 3 then throw "implementation identity set is incomplete"
  if activeC2Receipt.any (fun receipt => !activeC2ReceiptValid receipt) then
    throw "authenticated SH03 active C2 receipt identity is incomplete or inconsistent"
  pure ⟨sourceId, sourceDigest, readerRevision, outcome, actualDiagnostic, activeC2Diagnostic,
    registry, registryRevision, backend, mode,
    descriptor, implementationIdentities, activeC2Receipt, actualAuthority, rawForms, receipt⟩

partial def rawFormIds (form : RawForm) : List Nat :=
  form.id :: rawFormIdsList (rawChildren form)
where
  rawChildren : RawForm → List RawForm
    | .keyword _ _ _ _ | .symbol _ _ _ _ | .atom _ _ _ _ => []
    | .collection _ _ _ _ children | .abbreviation _ _ _ _ children => children
    | .conditional _ _ _ _ pairs => [pairs]
  rawFormIdsList : List RawForm → List Nat
    | [] => []
    | form :: rest => rawFormIds form ++ rawFormIdsList rest

partial def rawFormSpans (form : RawForm) : List (Nat × Span) :=
  (form.id, form.span) :: rawFormSpansList (rawChildren form)
where
  rawChildren : RawForm → List RawForm
    | .keyword _ _ _ _ | .symbol _ _ _ _ | .atom _ _ _ _ => []
    | .collection _ _ _ _ children | .abbreviation _ _ _ _ children => children
    | .conditional _ _ _ _ pairs => [pairs]
  rawFormSpansList : List RawForm → List (Nat × Span)
    | [] => []
    | form :: rest => rawFormSpans form ++ rawFormSpansList rest

def findRawSpan (forms : List RawForm) (id : Nat) : Option Span :=
  ((forms.flatMap rawFormSpans).find? (fun row => row.1 == id)).map Prod.snd

def natInsert (value : Nat) : List Nat → List Nat
  | [] => [value]
  | head :: tail => if value ≤ head then value :: head :: tail else head :: natInsert value tail
def sortNats (values : List Nat) : List Nat :=
  values.foldl (fun sorted value => natInsert value sorted) []

def selectedChildren (form : SelectedForm) : List SelectedForm :=
  match form.node with
  | .collection _ _ children | .abbreviation _ _ children => children
  | .keyword _ _ | .symbol _ _ | .atom _ _ => []

partial def selectedFormIds (form : SelectedForm) : List Nat :=
  form.sourceId :: selectedFormIdsList (selectedChildren form)
where
  selectedFormIdsList : List SelectedForm → List Nat
    | [] => []
    | form :: rest => selectedFormIds form ++ selectedFormIdsList rest

def edgeInsert (row : EdgeRow) : List EdgeRow → List EdgeRow
  | [] => [row]
  | head :: tail => if row.id ≤ head.id then row :: head :: tail else head :: edgeInsert row tail
def sortEdges (rows : List EdgeRow) : List EdgeRow :=
  rows.foldl (fun sorted row => edgeInsert row sorted) []

partial def selectedEdgesAt (parent : Option Nat) (form : SelectedForm) : List EdgeRow :=
  let children := selectedChildren form
  ⟨form.sourceId, parent, children.map SelectedForm.id⟩ ::
    selectedEdgesList (some form.sourceId) children
where
  selectedEdgesList (parent : Option Nat) : List SelectedForm → List EdgeRow
    | [] => []
    | form :: rest => selectedEdgesAt parent form ++ selectedEdgesList parent rest

def expectedSelectedIds (trace : SelectionTrace) : List Nat :=
  trace.selectedForms.flatMap selectedFormIds
def expectedRows (trace : SelectionTrace) : List EdgeRow :=
  sortEdges (trace.selectedForms.flatMap (selectedEdgesAt none))

def decisionFor (forms : List RawForm) (selection : Selection) : Except String DecisionReceipt := do
  let some span := findRawSpan forms selection.formId
    | throw s!"model decision has no source conditional with ID {selection.formId}"
  pure ⟨selection.formId, selection.selectorId, selection.sourceIndex, selection.branchId,
    selection.splice, selection.insertedIds, span⟩

def expectedDecisions (forms : List RawForm) (trace : SelectionTrace) : Except String (List DecisionReceipt) :=
  trace.decisions.mapM (decisionFor forms)

def receiptMatches (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt) : Prop :=
  actual.actualForms = trace.selectedForms ∧
  actual.decisions = decisions ∧
  actual.selectedOccurrenceIds = trace.selectedOccurrences ∧
  actual.actualRootIds = trace.selectedForms.map SelectedForm.id ∧
  actual.rawOccurrenceIds = sortNats (rawForms.flatMap rawFormIds) ∧
  actual.actualOccurrenceIds = sortNats trace.selectedOccurrences ∧
  actual.actualRows = expectedRows trace

def verifyReceipt (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt) : Bool :=
  selectedFormsEq actual.actualForms trace.selectedForms &&
  decide (actual.decisions = decisions) &&
  decide (actual.selectedOccurrenceIds = trace.selectedOccurrences) &&
  decide (actual.actualRootIds = trace.selectedForms.map SelectedForm.id) &&
  decide (actual.rawOccurrenceIds = sortNats (rawForms.flatMap rawFormIds)) &&
  decide (actual.actualOccurrenceIds = sortNats trace.selectedOccurrences) &&
  decide (actual.actualRows = expectedRows trace)

def decisionSummary (rows : List DecisionReceipt) : String :=
  String.intercalate "; " (rows.map fun row =>
    let inserted := String.intercalate "," (row.insertedIds.map toString)
    s!"{row.formId}/{row.selectorId}/{row.sourceIndex}/{row.branchId}/{row.splice}/[{inserted}]@{row.span.start}-{row.span.stop}")

def firstReceiptMismatch (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt) : String :=
  if !(selectedFormsEq actual.actualForms trace.selectedForms) then "selected forms"
  else if actual.decisions != decisions then
    s!"decision rows expected [{decisionSummary decisions}] got [{decisionSummary actual.decisions}]"
  else if actual.selectedOccurrenceIds != trace.selectedOccurrences then "selected occurrence IDs"
  else if actual.actualRootIds != trace.selectedForms.map SelectedForm.id then "selected root IDs"
  else if actual.rawOccurrenceIds != sortNats (rawForms.flatMap rawFormIds) then "raw occurrence IDs"
  else if actual.actualOccurrenceIds != sortNats trace.selectedOccurrences then "emitted occurrence IDs"
  else if actual.actualRows != expectedRows trace then "emitted occurrence edges"
  else "unknown field"

theorem verifyReceipt_sound (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt)
    (accepted : verifyReceipt actual rawForms trace decisions = true) :
    receiptMatches actual rawForms trace decisions := by
  simp [verifyReceipt] at accepted
  rcases accepted with ⟨⟨⟨⟨⟨⟨formsEq, decisionsEq⟩, occurrenceEq⟩,
    rootsEq⟩, rawIdsEq⟩, selectedIdsEq⟩, rowsEq⟩
  have formsProp : actual.actualForms = trace.selectedForms :=
    selectedFormsEq_sound actual.actualForms trace.selectedForms formsEq
  exact ⟨formsProp, decisionsEq, occurrenceEq, rootsEq, rawIdsEq, selectedIdsEq, rowsEq⟩

theorem accepted_tree_matches_model_eq (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt)
    (accepted : verifyReceipt actual rawForms trace decisions = true) :
    actual.actualForms = trace.selectedForms :=
  (verifyReceipt_sound actual rawForms trace decisions accepted).1

def acceptedInputModel (input : Input) : Except String (AdmissionResult × List DecisionReceipt) :=
  match Admission.checkModule input.registry input.descriptor input.backend input.mode input.rawForms with
  | .error _ => .error "model rejected accepted input"
  | .ok admission =>
      (expectedDecisions input.rawForms admission.trace).map
        (fun decisions => (admission, decisions))

def sortPlatformNames (names : List String) : List String :=
  names.mergeSort (fun left right => decide (left ≤ right))

def authorityReceiptMatches (actual : ActualAuthority) (expected : Authority.Decision) : Bool :=
  decide (actual.selectedTarget = expected.selectedTarget) &&
  decide (actual.declaredTargets = sortPlatformNames expected.authority.targets) &&
  decide (actual.portable = expected.portable)

def authorityReceiptMatchesProp (actual : ActualAuthority) (expected : Authority.Decision) : Prop :=
  actual.selectedTarget = expected.selectedTarget ∧
  actual.declaredTargets = sortPlatformNames expected.authority.targets ∧
  actual.portable = expected.portable

theorem authorityReceiptMatches_sound (actual : ActualAuthority) (expected : Authority.Decision)
    (accepted : authorityReceiptMatches actual expected = true) :
    authorityReceiptMatchesProp actual expected := by
  simp [authorityReceiptMatches, Bool.and_eq_true] at accepted
  exact ⟨accepted.1.1, ⟨accepted.1.2, accepted.2⟩⟩

def firstAuthorityMismatch (actual : ActualAuthority) (expected : Authority.Decision) : String :=
  if actual.selectedTarget != expected.selectedTarget then "selected target"
  else if actual.declaredTargets != sortPlatformNames expected.authority.targets then
    "declared targets"
  else if actual.portable != expected.portable then "portability flag"
  else "unknown authority field"

def verifyAcceptedInput (input : Input) : Bool :=
  match acceptedInputModel input with
  | .error _ => false
  | .ok (admission, decisions) =>
      match input.actualAuthority with
      | none => false
      | some actual =>
          authorityReceiptMatches actual admission.authority &&
          verifyReceipt input.receipt input.rawForms admission.trace decisions

theorem verifyAcceptedInput_sound (input : Input)
    (accepted : verifyAcceptedInput input = true) :
    ∃ admission decisions actual,
      acceptedInputModel input = .ok (admission, decisions) ∧
      input.actualAuthority = some actual ∧
      authorityReceiptMatchesProp actual admission.authority ∧
      receiptMatches input.receipt input.rawForms admission.trace decisions := by
  unfold verifyAcceptedInput at accepted
  cases model : acceptedInputModel input with
  | error failure => simp [model] at accepted
  | ok result =>
    cases result with
    | mk admission decisions =>
      simp [model] at accepted
      cases authority : input.actualAuthority with
      | none => simp [authority] at accepted
      | some actual =>
        simp [authority, Bool.and_eq_true] at accepted
        exact ⟨admission, decisions, actual, rfl, rfl,
          authorityReceiptMatches_sound actual admission.authority accepted.1,
          verifyReceipt_sound input.receipt input.rawForms admission.trace decisions accepted.2⟩

theorem acceptedInputModel_admitted
    (input : Input) (admission : AdmissionResult) (decisions : List DecisionReceipt)
    (model : acceptedInputModel input = .ok (admission, decisions)) :
    Admission.checkModule input.registry input.descriptor input.backend input.mode
      input.rawForms = .ok admission := by
  cases checked : Admission.checkModule input.registry input.descriptor input.backend input.mode
      input.rawForms with
  | error d => simp [acceptedInputModel, checked] at model
  | ok result =>
    cases rows : expectedDecisions input.rawForms result.trace with
    | error d => simp [acceptedInputModel, checked, rows, Except.map] at model
    | ok values =>
      simp [acceptedInputModel, checked, rows, Except.map] at model
      rw [model.1]

/-- A verified receipt is tied to an admitted request, independently of how
    many dispatches the selected program visits. -/
theorem verified_receipt_has_valid_destination
    (input : Input) (verified : verifyAcceptedInput input = true) :
    validateDescriptor input.registry input.backend input.mode input.descriptor = .ok () := by
  obtain ⟨admission, decisions, _, model, _⟩ := verifyAcceptedInput_sound input verified
  exact accepted_module_has_valid_descriptor input.registry input.descriptor input.backend
    input.mode input.rawForms admission (acceptedInputModel_admitted input admission decisions model)

/-- The recorded target set and portability flag agree with admission, and
    the same raw namespace and protected occurrences survive manual selection. -/
theorem verified_receipt_preserves_manual_authority
    (input : Input) (manual : Isolation.CompiledModule)
    (verified : verifyAcceptedInput input = true)
    (compiled : Isolation.compileManuallyProjected input.registry input.descriptor
      input.backend input.mode input.rawForms = .ok manual) :
    ∃ admission actual,
      Admission.checkModule input.registry input.descriptor input.backend input.mode
        input.rawForms = .ok admission ∧
      input.actualAuthority = some actual ∧
      authorityReceiptMatchesProp actual admission.authority ∧
      admission.authority.projection = manual.authority := by
  obtain ⟨admission, decisions, actual, model, present, grant, _⟩ :=
    verifyAcceptedInput_sound input verified
  have admitted := acceptedInputModel_admitted input admission decisions model
  exact ⟨admission, actual, admitted, present, grant,
    admitted_manual_authority_agrees input.registry input.descriptor input.backend input.mode
      input.rawForms admission manual admitted compiled⟩

/-- If the separately projected compiler accepts the same raw occurrences,
    any verified production receipt contains exactly its forms and roots.
    The request's target is authorized by the original header. -/
theorem verified_receipt_matches_manual_compilation
    (input : Input) (manual : Isolation.CompiledModule)
    (verified : verifyAcceptedInput input = true)
    (compiled : Isolation.compileManuallyProjected input.registry input.descriptor
      input.backend input.mode input.rawForms = .ok manual) :
    input.receipt.actualForms = manual.forms ∧
    input.receipt.actualRootIds = manual.forms.map SelectedForm.id ∧
    ∃ actual, input.actualAuthority = some actual ∧
      actual.selectedTarget = input.descriptor.target ∧
      input.descriptor.target ∈ actual.declaredTargets := by
  obtain ⟨admission, decisions, actual, model, existsAuth, grant, receipt⟩ :=
    verifyAcceptedInput_sound input verified
  have accepted := acceptedInputModel_admitted input admission decisions model
  obtain ⟨selected, member, _, forms⟩ :=
    admitted_manual_compilation_agrees input.registry input.descriptor input.backend
      input.mode input.rawForms admission manual accepted compiled
  refine ⟨receipt.1.trans forms, ?_, actual, existsAuth, grant.1.trans selected, ?_⟩
  · rw [receipt.2.2.2.1, forms]
  · rw [grant.2.1]
    simpa [sortPlatformNames] using member

/-- A valid model trace fixes every public field of the selection record. -/
theorem receiptMatches_unique {left right : ActualReceipt} {forms : List RawForm}
    {trace : SelectionTrace} {decisions : List DecisionReceipt}
    (hl : receiptMatches left forms trace decisions)
    (hr : receiptMatches right forms trace decisions) : left = right := by
  cases left
  cases right
  simp only [receiptMatches] at hl hr
  obtain ⟨l1, l2, l3, l4, l5, l6, l7⟩ := hl
  obtain ⟨r1, r2, r3, r4, r5, r6, r7⟩ := hr
  simp only [l1, l2, l3, l4, l5, l6, l7, r1, r2, r3, r4, r5, r6, r7]

/-- The two adapters can carry different authentication evidence. For a common
    raw invocation successful validation forces identical authority, decisions,
    selected forms, spans, identities and ordered occurrence edges. -/
theorem verifyAcceptedInput_agreement (seed active : Input)
    (reg : seed.registry = active.registry)
    (desc : seed.descriptor = active.descriptor)
    (backend : seed.backend = active.backend)
    (mode : seed.mode = active.mode)
    (raw : seed.rawForms = active.rawForms)
    (left : verifyAcceptedInput seed = true)
    (right : verifyAcceptedInput active = true) :
    seed.actualAuthority = active.actualAuthority ∧ seed.receipt = active.receipt := by
  have same : acceptedInputModel seed = acceptedInputModel active := by
    unfold acceptedInputModel
    rw [reg, desc, backend, mode, raw]
  obtain ⟨admission, rows, auth, ok, name, grant, first⟩ := verifyAcceptedInput_sound seed left
  obtain ⟨admission', rows', auth', ok', name', grant', second⟩ :=
    verifyAcceptedInput_sound active right
  rw [ok, ok'] at same
  obtain ⟨rfl, rfl⟩ := Prod.mk.inj (Except.ok.inj same)
  rw [raw] at first
  refine ⟨?_, receiptMatches_unique first second⟩
  rw [name, name']
  cases auth
  cases auth'
  simp only [authorityReceiptMatchesProp] at grant grant'
  obtain ⟨l1, l2, l3⟩ := grant
  obtain ⟨r1, r2, r3⟩ := grant'
  simp only [l1, l2, l3, r1, r2, r3]

def freshReceiptId (actual : ActualReceipt) : Nat :=
  1 + (actual.selectedOccurrenceIds ++ actual.actualRootIds ++ actual.actualOccurrenceIds).foldl max 0

def corruptSelectedForms (forms : List SelectedForm) : List SelectedForm :=
  match forms with
  | [] => [⟨0, ⟨0, 0⟩, "<tampered>", .atom "<tampered>" "<tampered>"⟩]
  | form :: rest => { form with raw := form.raw ++ "<tampered>" } :: rest

def corruptDecisionRows (rows : List DecisionReceipt) : List DecisionReceipt :=
  match rows with
  | [] => [⟨0, 0, 1, 0, false, [], ⟨0, 0⟩⟩]
  | row :: rest => { row with sourceIndex := row.sourceIndex + 1 } :: rest

def mutationsRejected (actual : ActualReceipt) (rawForms : List RawForm)
    (trace : SelectionTrace) (decisions : List DecisionReceipt) : Bool :=
  let fresh := freshReceiptId actual
  let formsMutation := { actual with actualForms := corruptSelectedForms actual.actualForms }
  let decisionsMutation := { actual with decisions := corruptDecisionRows actual.decisions }
  let occurrenceMutation := { actual with actualOccurrenceIds := actual.actualOccurrenceIds ++ [fresh] }
  let edgeMutation := { actual with actualRows := actual.actualRows ++ [⟨fresh, none, []⟩] }
  !(verifyReceipt formsMutation rawForms trace decisions) &&
  !(verifyReceipt decisionsMutation rawForms trace decisions) &&
  !(verifyReceipt occurrenceMutation rawForms trace decisions) &&
  !(verifyReceipt edgeMutation rawForms trace decisions)

def diagnosticCodeName : DiagnosticCode → String
  | .descriptor => "RC-DESCRIPTOR"
  | .unlocked => "RC-UNLOCKED"
  | .version => "RC-VERSION"
  | .unknown => "RC-UNKNOWN"
  | .unsupported => "RC-UNSUPPORTED"
  | .selector => "RC-SELECTOR"
  | .pairs => "RC-PAIRS"
  | .default => "RC-DEFAULT"
  | .duplicate => "RC-DUPLICATE"
  | .missingVersion => "RC-MISSING-VERSION"
  | .noMatch => "RC-NO-MATCH"
  | .splice => "RC-SPLICE"
  | .position => "RC-POSITION"
  | .map => "RC-MAP"
  | .binding => "RC-BINDING"
  | .metadata => "C2-METADATA"
  | .authority => "RC-AUTHORITY"
  | .target => "RC-TARGET"
  | .portability => "RC-PORTABILITY"

def verifyRejectedReceipt (actual : ActualDiagnostic) (receipt : ActualReceipt)
    (rawForms : List RawForm) (expected : Diagnostic) : Bool :=
  (actual.code == diagnosticCodeName expected.code) &&
  decide (actual.span = expected.span) &&
  decide (receipt.rawOccurrenceIds = sortNats (rawForms.flatMap rawFormIds)) &&
  receipt.actualForms.isEmpty && decide (receipt.decisions = []) &&
  decide (receipt.selectedOccurrenceIds = []) && decide (receipt.actualRootIds = []) &&
  decide (receipt.actualOccurrenceIds = []) && decide (receipt.actualRows = [])

def rejectedReceiptMatches (actual : ActualDiagnostic) (receipt : ActualReceipt)
    (rawForms : List RawForm) (expected : Diagnostic) : Prop :=
  actual.code = diagnosticCodeName expected.code ∧
  actual.span = expected.span ∧
  receipt.rawOccurrenceIds = sortNats (rawForms.flatMap rawFormIds) ∧
  receipt.actualForms = [] ∧
  receipt.decisions = [] ∧
  receipt.selectedOccurrenceIds = [] ∧
  receipt.actualRootIds = [] ∧
  receipt.actualOccurrenceIds = [] ∧
  receipt.actualRows = []

theorem verifyRejectedReceipt_sound (actual : ActualDiagnostic) (receipt : ActualReceipt)
    (rawForms : List RawForm) (expected : Diagnostic)
    (accepted : verifyRejectedReceipt actual receipt rawForms expected = true) :
    rejectedReceiptMatches actual receipt rawForms expected := by
  simp [verifyRejectedReceipt, Bool.and_eq_true] at accepted
  rcases accepted with ⟨⟨⟨⟨⟨⟨⟨⟨codeEq, spanEq⟩, rawIdsEq⟩, formsEmpty⟩,
    decisionsEq⟩, selectedEq⟩, rootsEq⟩, occurrenceEq⟩, edgesEq⟩
  exact ⟨codeEq, spanEq, rawIdsEq, formsEmpty, decisionsEq, selectedEq,
    rootsEq, occurrenceEq, edgesEq⟩

def verifyActiveC2Diagnostic (actual : ActualDiagnostic) (expected : Diagnostic) : Bool :=
  (actual.code == diagnosticCodeName expected.code) && decide (actual.span = expected.span)

theorem verifyActiveC2Diagnostic_sound (actual : ActualDiagnostic) (expected : Diagnostic)
    (accepted : verifyActiveC2Diagnostic actual expected = true) :
    actual.code = diagnosticCodeName expected.code ∧ actual.span = expected.span := by
  simp [verifyActiveC2Diagnostic, Bool.and_eq_true] at accepted
  exact accepted

/-- Retain the enclosing dispatch independently of the diagnostic. A
    selector's own span is narrower than its conditional, even when nested. -/
def selectorSites : Nat → RawForm → List (Span × Span)
  | 0, _ => []
  | fuel + 1, .conditional _ span _ _ pairs =>
      let sites := match pairs with
        | .collection _ _ _ "list" children =>
            children.zipIdx.filterMap fun (node, index) =>
              if index % 2 = 0 then some (node.span, span) else none
        | _ => []
      sites ++ selectorSites fuel pairs
  | fuel + 1, .collection _ _ _ _ children
  | fuel + 1, .abbreviation _ _ _ _ children => children.flatMap (selectorSites fuel)
  | _ + 1, _ => []

def dispatchForSelector (forms : List RawForm) (selector : Span) : Option Span :=
  let sites := forms.flatMap fun form => selectorSites form.workFuel form
  (sites.find? (fun site => decide (site.1 = selector))).map Prod.snd

def verifyDiagnosticContext (actual : ActualDiagnostic) (descriptor : Descriptor)
    (forms : List RawForm) (expected : Diagnostic) : Bool :=
  match expected.code with
  | .noMatch =>
      decide (actual.descriptor = some descriptor) &&
      decide (actual.conditionalSpan = some expected.span)
  | .missingVersion =>
      match actual.platform, actual.conditionalSpan with
      | some p, some span =>
          decide (actual.descriptor = some descriptor) &&
          decide (lookupDescriptorPlatform descriptor p = some none) &&
          decide (expected = missingVersionDiagnostic expected.span p) &&
          decide (dispatchForSelector forms expected.span = some span)
      | _, _ => false
  | _ => true

theorem noMatchContext_sound (actual : ActualDiagnostic) (descriptor : Descriptor)
    (forms : List RawForm) (expected : Diagnostic) (noMatch : expected.code = .noMatch)
    (valid : verifyDiagnosticContext actual descriptor forms expected = true) :
    actual.descriptor = some descriptor ∧ actual.conditionalSpan = some expected.span := by
  simpa [verifyDiagnosticContext, noMatch] using valid

theorem missingVersionContext_sound (actual : ActualDiagnostic) (descriptor : Descriptor)
    (forms : List RawForm) (expected : Diagnostic) (missing : expected.code = .missingVersion)
    (valid : verifyDiagnosticContext actual descriptor forms expected = true) :
    ∃ p span, actual.platform = some p ∧ actual.conditionalSpan = some span ∧
      actual.descriptor = some descriptor ∧ lookupDescriptorPlatform descriptor p = some none ∧
      expected = missingVersionDiagnostic expected.span p ∧
      dispatchForSelector forms expected.span = some span := by
  cases hp : actual.platform <;> cases hs : actual.conditionalSpan <;>
    simp [verifyDiagnosticContext, missing, hp, hs] at valid
  obtain ⟨⟨⟨request, absent⟩, diagnostic⟩, location⟩ := valid
  exact ⟨_, _, rfl, rfl, request, absent, diagnostic, location⟩

def checkDiagnosticContext (actual : ActualDiagnostic) (input : Input)
    (expected : Diagnostic) : Except String Unit := do
  if !verifyDiagnosticContext actual input.descriptor input.rawForms expected then
    throw s!"{actual.code} reports an inconsistent request, platform or conditional span"
  if expected.code = .noMatch ∨ expected.code = .missingVersion then
    let changed := { input.descriptor with platforms := [] }
    if verifyDiagnosticContext { actual with descriptor := some changed }
        input.descriptor input.rawForms expected then
      throw "diagnostic ignored a change to the requested platform versions"

def verifyJson (json : Json) : Except String
    (String × String × Nat × Nat × Option String × Bool × Option String) := do
  let input ← parseInput json
  if input.outcome == "accepted" then
    if input.actualDiagnostic.isSome || input.activeC2Diagnostic.isSome then
      throw "accepted receipt unexpectedly contains a diagnostic"
    let acceptedCheck := verifyAcceptedInput input
    match acceptedInputModel input with
    | .ok (admission, decisions) =>
        if acceptedCheck then
          let .ok manual := Isolation.compileManuallyProjected input.registry input.descriptor
              input.backend input.mode input.rawForms
            | throw "manual projection or compilation rejected accepted source"
          if admission.authority.projection != manual.authority then
            throw "manual and recursive selection disagree on the protected source occurrences"
          if !selectedFormsEq input.receipt.actualForms manual.forms then
            throw "selected production syntax differs from manual compilation"
          if mutationsRejected input.receipt input.rawForms admission.trace decisions then
            pure ("accepted", input.sourceId, input.receipt.selectedOccurrenceIds.length,
              decisions.length, none, input.activeC2Receipt.isSome, none)
          else throw "receipt mutation self-check failed"
        else
          match input.actualAuthority with
          | none => throw "accepted production receipt has no authority metadata"
          | some authority =>
              if authorityReceiptMatches authority admission.authority then
                throw s!"production selection receipt or selected occurrence tree differs in {firstReceiptMismatch input.receipt input.rawForms admission.trace decisions}"
              else
                throw s!"production authority metadata differs in {firstAuthorityMismatch authority admission.authority}"
    | .error error => throw error
  else
    if input.activeC2Receipt.isSome || input.actualAuthority.isSome then
      throw "refusal unexpectedly contains a selected product or authority"
    match Admission.checkModule input.registry input.descriptor input.backend input.mode input.rawForms with
    | .ok _ => throw "production rejected a reader conditional that the Lean model accepts"
    | .error diagnostic =>
        let some actual := input.actualDiagnostic
          | throw "rejected production receipt has no structured diagnostic"
        if !verifyRejectedReceipt actual input.receipt input.rawForms diagnostic then
          throw s!"production diagnostic {actual.code} at {actual.span.start}-{actual.span.stop} differs from model refusal {diagnosticCodeName diagnostic.code} at {diagnostic.span.start}-{diagnostic.span.stop}: {diagnostic.detail}"
        let some activeC2Diagnostic := input.activeC2Diagnostic
          | throw "authenticated SH03 C2 entrypoint did not return a structured refusal"
        if !verifyActiveC2Diagnostic activeC2Diagnostic diagnostic then
          throw s!"SH03 diagnostic {activeC2Diagnostic.code} at {activeC2Diagnostic.span.start}-{activeC2Diagnostic.span.stop} differs from model refusal {diagnosticCodeName diagnostic.code} at {diagnostic.span.start}-{diagnostic.span.stop}: {diagnostic.detail}"
        checkDiagnosticContext actual input diagnostic
        checkDiagnosticContext activeC2Diagnostic input diagnostic
        pure ("rejected", input.sourceId, input.receipt.rawOccurrenceIds.length, 0,
          some (diagnosticCodeName diagnostic.code), false,
          some (activeC2Diagnostic.code))

def main (args : List String) : IO Unit := do
  match args with
  | [path] =>
      let text ← IO.FS.readFile path
      let json ← match Json.parse text with
        | .ok json => pure json
        | .error error => throw (IO.userError s!"invalid JSON: {error}")
      match verifyJson json with
      | .ok (status, sourceId, occurrenceCount, decisionCount, diagnostic,
            authenticatedActiveC2, activeC2Diagnostic) =>
          let output := Json.mkObj [
            ("status", toJson status),
            ("sourceId", toJson sourceId),
            ("readerRevision", toJson "r2"),
            ("checkedOccurrences", toJson occurrenceCount),
            ("checkedDecisions", toJson decisionCount),
            ("diagnostic", match diagnostic with | none => Json.null | some code => toJson code),
            ("activeC2Rejection", match activeC2Diagnostic with | none => Json.null | some code => toJson code),
            ("modelComparison", toJson "passed"),
            ("authenticatedActiveC2", toJson authenticatedActiveC2),
            ("mutationChecks", if status == "accepted" then toJson "passed" else Json.null)]
          IO.println output.compress
      | .error error => throw (IO.userError error)
  | _ => throw (IO.userError "usage: lean --run Run.lean INPUT.json")

end Uniform.ReaderConditionals.Receipt
