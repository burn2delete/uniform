import Lean.Data.Json
import VersionRefinement

namespace Uniform.ReaderConditionals.VersionReceipt
open Uniform.ReaderConditionals VersionRefinement Lean

/-- The three observable fields of a successful `rc-version-compare`.
    The bridge maps only `RC-VERSION` failures to `none`. -/
structure Result where
  comparison : Int
  left : String
  right : String
  deriving DecidableEq, Repr

def sign : Ordering → Int
  | .lt => -1
  | .eq => 0
  | .gt => 1

def canonical (version : Version) : String :=
  String.intercalate "." (version.parts.map toString)

def expected (left right : String) : Option Result := do
  let order ← compareDecimalVersions left right
  let l ← parseVersionName ("v" ++ left)
  let r ← parseVersionName ("v" ++ right)
  pure ⟨sign order, canonical l, canonical r⟩

def verify (left right : String) (observed : Option Result) : Bool :=
  decide (expected left right = observed)

theorem accepted_sound (left right : String) (observed : Result)
    (checked : verify left right (some observed) = true) :
    ∃ l r, parseVersionName ("v" ++ left) = some l ∧
      parseVersionName ("v" ++ right) = some r ∧
      observed.comparison = sign (Version.compare l r) ∧
      observed.left = canonical l ∧ observed.right = canonical r := by
  unfold verify expected at checked
  rw [compareDecimalVersions_refines_parser] at checked
  cases hl : parseVersionName ("v" ++ left) <;> cases hr : parseVersionName ("v" ++ right) <;>
    simp [hl, hr] at checked
  subst observed
  simp

theorem rejection_iff (left right : String) :
    verify left right none = true ↔
      parseVersionName ("v" ++ left) = none ∨ parseVersionName ("v" ++ right) = none := by
  unfold verify expected
  rw [compareDecimalVersions_refines_parser]
  cases parseVersionName ("v" ++ left) <;> cases parseVersionName ("v" ++ right) <;> simp

def parseResult (result : Json) : Except String (Option Result) := do
  match ← (← result.getObjVal? "status").getStr? with
  | "accepted" =>
      if (← result.getObj?).size != 4 then throw "unexpected successful comparison fields"
      let comparison ← (← result.getObjVal? "comparison").getInt?
      let left ← (← result.getObjVal? "left").getStr?
      let right ← (← result.getObjVal? "right").getStr?
      pure (some ⟨comparison, left, right⟩)
  | "rejected" =>
      if (← result.getObj?).size != 3 || (← (← result.getObjVal? "message").getStr?).isEmpty then
        throw "malformed version refusal"
      if (← (← result.getObjVal? "id").getStr?) != "RC-VERSION" then
        throw "unexpected version refusal"
      pure none
  | _ => throw "unknown comparison result"

/-- Require the comparison and both normalized spellings to affect acceptance. -/
def checkRow (row : Json) : Except String Bool := do
  let left ← (← row.getObjVal? "left").getStr?
  let right ← (← row.getObjVal? "right").getStr?
  let result ← parseResult (← row.getObjVal? "result")
  if !verify left right result then
    throw s!"Stage2 decimal comparison differs from the specification for {left} and {right}"
  match result with
  | none =>
      if verify left right (some ⟨0, "0", "0"⟩) then throw "accepted a fabricated order"
      pure false
  | some observed =>
      if verify left right none ||
          verify left right (some { observed with comparison := observed.comparison + 1 }) ||
          verify left right (some { observed with left := observed.left ++ ".0" }) ||
          verify left right (some { observed with right := observed.right ++ ".0" }) then
        throw "accepted a changed ordering, outcome or normalized spelling"
      pure true

end Uniform.ReaderConditionals.VersionReceipt
