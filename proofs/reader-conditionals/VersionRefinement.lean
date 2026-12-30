import Uniform.ReaderConditionals.Model

namespace Uniform.ReaderConditionals.VersionRefinement
open Uniform.ReaderConditionals

/- The decimal comparison operates on the same digit lists, lengths and
   zero padding as the production reader. Unbounded natural numbers give
   the specification used in the proofs. -/

/-- One already-decoded decimal character. The `Fin 10` bound is the exact
    precondition established by the runtime `rc-digit` decoder. -/
abbrev DecimalDigit := Fin 10

/-- Interpret a digit list as a base-ten natural number, with the first digit
    most significant. -/
def decimalValue : List DecimalDigit → Nat
  | [] => 0
  | digit :: rest => digit.val * 10 ^ rest.length + decimalValue rest

/-- The component normalizer removes the whole zero prefix. An all-zero or
    empty input is represented by one zero. Valid source components are
    nonempty, so the empty case is only a totality convention. -/
def normalizePart : List DecimalDigit → List DecimalDigit
  | [] => [0]
  | digit :: rest =>
      if digit.val = 0 then normalizePart rest else digit :: rest

def canonicalPart : List DecimalDigit → Prop
  | [] => False
  | [_] => True
  | digit :: _ => digit.val ≠ 0

def allZero : List DecimalDigit → Prop
  | [] => True
  | digit :: rest => digit.val = 0 ∧ allZero rest

theorem normalizePart_allZero (digits : List DecimalDigit) (zero : allZero digits) :
    normalizePart digits = [0] := by
  induction digits with
  | nil => rfl
  | cons digit rest ih =>
      have ⟨headZero, restZero⟩ := zero
      simp [normalizePart, headZero, ih restZero]

theorem decimalValue_lt_pow (digits : List DecimalDigit) :
    decimalValue digits < 10 ^ digits.length := by
  induction digits with
  | nil => simp [decimalValue]
  | cons digit rest ih =>
      have digitBound : digit.val ≤ 9 := by omega
      calc
        decimalValue (digit :: rest) =
            digit.val * 10 ^ rest.length + decimalValue rest := rfl
        _ ≤ 9 * 10 ^ rest.length + decimalValue rest := by
          exact Nat.add_le_add_right (Nat.mul_le_mul_right _ digitBound) _
        _ < 9 * 10 ^ rest.length + 10 ^ rest.length :=
          Nat.add_lt_add_left ih _
        _ = 10 ^ (rest.length + 1) := by
          simp only [Nat.pow_succ]
          omega

theorem normalizePart_value (digits : List DecimalDigit) :
    decimalValue (normalizePart digits) = decimalValue digits := by
  induction digits with
  | nil => simp [normalizePart, decimalValue]
  | cons digit rest ih =>
      by_cases zero : digit.val = 0
      · simp [normalizePart, zero, decimalValue, ih]
      · simp [normalizePart, zero]

theorem normalizePart_nonempty (digits : List DecimalDigit) :
    normalizePart digits ≠ [] := by
  induction digits with
  | nil => simp [normalizePart]
  | cons digit rest ih =>
      by_cases zero : digit.val = 0
      · simp [normalizePart, zero, ih]
      · simp [normalizePart, zero]

theorem normalizePart_canonical (digits : List DecimalDigit) :
    canonicalPart (normalizePart digits) := by
  induction digits with
  | nil => simp [normalizePart, canonicalPart]
  | cons digit rest ih =>
      by_cases zero : digit.val = 0
      · simpa [normalizePart, zero] using ih
      · cases rest with
        | nil => simp [normalizePart, zero, canonicalPart]
        | cons next tail => simp [normalizePart, zero, canonicalPart]

theorem canonicalPart_lower_bound {digit : DecimalDigit} {rest : List DecimalDigit}
    (restNonempty : rest ≠ []) (canonical : canonicalPart (digit :: rest)) :
    10 ^ rest.length ≤ decimalValue (digit :: rest) := by
  have digitPositive : 1 ≤ digit.val := by
    simp [canonicalPart] at canonical
    omega
  calc
    10 ^ rest.length = 1 * 10 ^ rest.length := by omega
    _ ≤ digit.val * 10 ^ rest.length := Nat.mul_le_mul_right _ digitPositive
    _ ≤ digit.val * 10 ^ rest.length + decimalValue rest := Nat.le_add_right ..
    _ = decimalValue (digit :: rest) := rfl

theorem canonicalValue_lower_bound {digits : List DecimalDigit}
    (canonical : canonicalPart digits) (long : 1 < digits.length) :
    10 ^ (digits.length - 1) ≤ decimalValue digits := by
  cases digits with
  | nil => simp [canonicalPart] at canonical
  | cons digit rest =>
      cases rest with
      | nil => simp at long
      | cons next tail =>
          have exponent : (digit :: next :: tail).length - 1 = (next :: tail).length := by
            simp
          rw [exponent]
          exact canonicalPart_lower_bound (by simp) canonical

theorem canonicalPart_value_zero {digits : List DecimalDigit}
    (canonical : canonicalPart digits) (zero : decimalValue digits = 0) :
    digits = [0] := by
  cases digits with
  | nil => simp [canonicalPart] at canonical
  | cons digit rest =>
      cases rest with
      | nil =>
          have digitZero : digit.val = 0 := by simpa [decimalValue] using zero
          have digitEq : digit = (0 : DecimalDigit) := Fin.ext digitZero
          simp [digitEq]
      | cons next tail =>
          have lower := canonicalValue_lower_bound canonical (by simp)
          have positive : 1 ≤ 10 ^ ((digit :: next :: tail).length - 1) :=
            Nat.one_le_pow _ _ (by omega)
          omega

theorem normalizePart_value_zero_iff (digits : List DecimalDigit) :
    decimalValue digits = 0 ↔ normalizePart digits = [0] := by
  constructor
  · intro zero
    have normalizedZero : decimalValue (normalizePart digits) = 0 := by
      rw [normalizePart_value]
      exact zero
    exact canonicalPart_value_zero (normalizePart_canonical digits) normalizedZero
  · intro normalizedZero
    rw [← normalizePart_value digits, normalizedZero]
    simp [decimalValue]

theorem canonical_length_lt_value_lt {left right : List DecimalDigit}
    (leftCanonical : canonicalPart left) (rightCanonical : canonicalPart right)
    (lengthLt : left.length < right.length) :
    decimalValue left < decimalValue right := by
  have leftNonempty : left ≠ [] := by
    cases left with
    | nil => simp [canonicalPart] at leftCanonical
    | cons => simp
  have leftLengthPositive : 0 < left.length := by
    cases left with
    | nil => simp at leftNonempty
    | cons => simp
  have expLt : left.length ≤ right.length - 1 := by omega
  have rightLong : 1 < right.length := by omega
  calc
    decimalValue left < 10 ^ left.length := decimalValue_lt_pow left
    _ ≤ 10 ^ (right.length - 1) := Nat.pow_le_pow_right (by omega) expLt
    _ ≤ decimalValue right := canonicalValue_lower_bound rightCanonical rightLong

theorem decimalValue_cons_lt {leftDigit rightDigit : DecimalDigit}
    {leftTail rightTail : List DecimalDigit} (tailLength : leftTail.length = rightTail.length)
    (headLt : leftDigit.val < rightDigit.val) :
    decimalValue (leftDigit :: leftTail) < decimalValue (rightDigit :: rightTail) := by
  have tailBound := decimalValue_lt_pow leftTail
  have headSuccessorLe : leftDigit.val + 1 ≤ rightDigit.val := by omega
  have leftPrefixBound :
      leftDigit.val * 10 ^ leftTail.length + decimalValue leftTail <
        (leftDigit.val + 1) * 10 ^ leftTail.length := by
    calc
      leftDigit.val * 10 ^ leftTail.length + decimalValue leftTail <
          leftDigit.val * 10 ^ leftTail.length + 10 ^ leftTail.length :=
        Nat.add_lt_add_left tailBound _
      _ = (leftDigit.val + 1) * 10 ^ leftTail.length := by simp [Nat.add_mul]
  have middleBound :
      (leftDigit.val + 1) * 10 ^ leftTail.length ≤
        rightDigit.val * 10 ^ rightTail.length := by
    rw [← tailLength]
    exact Nat.mul_le_mul_right _ headSuccessorLe
  have rightLowerBound : rightDigit.val * 10 ^ rightTail.length ≤
      rightDigit.val * 10 ^ rightTail.length + decimalValue rightTail := Nat.le_add_right ..
  calc
    decimalValue (leftDigit :: leftTail) =
        leftDigit.val * 10 ^ leftTail.length + decimalValue leftTail := rfl
    _ < (leftDigit.val + 1) * 10 ^ leftTail.length := leftPrefixBound
    _ ≤ rightDigit.val * 10 ^ rightTail.length := middleBound
    _ ≤ rightDigit.val * 10 ^ rightTail.length + decimalValue rightTail := rightLowerBound
    _ = decimalValue (rightDigit :: rightTail) := rfl

def compareDigitsLex : List DecimalDigit → List DecimalDigit → Ordering
  | [], [] => .eq
  | [], _ :: _ => .lt
  | _ :: _, [] => .gt
  | leftDigit :: leftTail, rightDigit :: rightTail =>
      match compare leftDigit.val rightDigit.val with
      | .eq => compareDigitsLex leftTail rightTail
      | order => order

theorem compareDigitsLex_value {left right : List DecimalDigit}
    (sameLength : left.length = right.length) :
    compareDigitsLex left right = compare (decimalValue left) (decimalValue right) := by
  induction left generalizing right with
  | nil =>
      cases right with
      | nil => rfl
      | cons digit rest => simp at sameLength
  | cons leftDigit leftTail ih =>
      cases right with
      | nil => simp at sameLength
      | cons rightDigit rightTail =>
          have tailsSameLength : leftTail.length = rightTail.length :=
            Nat.succ.inj sameLength
          cases digitOrder : compare leftDigit.val rightDigit.val with
          | lt =>
              have digitLt : leftDigit.val < rightDigit.val :=
                Nat.compare_eq_lt.mp digitOrder
              have valueLt := decimalValue_cons_lt tailsSameLength digitLt
              simp [compareDigitsLex, digitOrder, Nat.compare_eq_lt.mpr valueLt]
          | gt =>
              have digitGt : rightDigit.val < leftDigit.val :=
                Nat.compare_eq_gt.mp digitOrder
              have valueGt := @decimalValue_cons_lt rightDigit leftDigit
                rightTail leftTail tailsSameLength.symm digitGt
              have valueLt : decimalValue (rightDigit :: rightTail) <
                  decimalValue (leftDigit :: leftTail) := valueGt
              simp [compareDigitsLex, digitOrder, Nat.compare_eq_gt.mpr valueLt]
          | eq =>
              have headsEq : leftDigit = rightDigit := by
                apply Fin.ext
                exact Nat.compare_eq_eq.mp digitOrder
              subst rightDigit
              have headEqOrder : compare leftDigit.val leftDigit.val = .eq :=
                Nat.compare_eq_eq.mpr rfl
              simp only [compareDigitsLex, headEqOrder]
              rw [ih tailsSameLength]
              cases tailOrder : compare (decimalValue leftTail) (decimalValue rightTail) with
              | lt =>
                  have tailLt := Nat.compare_eq_lt.mp tailOrder
                  have wholeLt : decimalValue (leftDigit :: leftTail) <
                      decimalValue (leftDigit :: rightTail) := by
                    have powerSame : 10 ^ leftTail.length = 10 ^ rightTail.length := by
                      rw [tailsSameLength]
                    simpa [decimalValue, powerSame] using
                      Nat.add_lt_add_left tailLt (leftDigit.val * 10 ^ leftTail.length)
                  exact (Nat.compare_eq_lt.mpr wholeLt).symm
              | eq =>
                  have tailEq := Nat.compare_eq_eq.mp tailOrder
                  have wholeEq : decimalValue (leftDigit :: leftTail) =
                      decimalValue (leftDigit :: rightTail) := by
                    rw [decimalValue, decimalValue, tailsSameLength, tailEq]
                  exact (Nat.compare_eq_eq.mpr wholeEq).symm
              | gt =>
                  have tailGt : decimalValue rightTail < decimalValue leftTail :=
                    Nat.compare_eq_gt.mp tailOrder
                  have wholeGt : decimalValue (leftDigit :: rightTail) <
                      decimalValue (leftDigit :: leftTail) := by
                    have powerSame : 10 ^ leftTail.length = 10 ^ rightTail.length := by
                      rw [tailsSameLength]
                    simpa [decimalValue, powerSame] using
                      Nat.add_lt_add_left tailGt (leftDigit.val * 10 ^ leftTail.length)
                  exact (Nat.compare_eq_gt.mpr wholeGt).symm

/-- Algorithm corresponding to `rc-version-normalize-part` followed by
    `rc-version-component-compare`, on lists of decoded decimal digits. -/
def compareDecimalPart (left right : List DecimalDigit) : Ordering :=
  let left := normalizePart left
  let right := normalizePart right
  match compare left.length right.length with
  | .eq => compareDigitsLex left right
  | order => order

theorem compareDecimalPart_value (left right : List DecimalDigit) :
    compareDecimalPart left right = compare (decimalValue left) (decimalValue right) := by
  have leftCanonical := normalizePart_canonical left
  have rightCanonical := normalizePart_canonical right
  have leftValue := normalizePart_value left
  have rightValue := normalizePart_value right
  change (match compare (normalizePart left).length (normalizePart right).length with
    | .eq => compareDigitsLex (normalizePart left) (normalizePart right)
    | order => order) = compare (decimalValue left) (decimalValue right)
  cases lengthOrder : compare (normalizePart left).length (normalizePart right).length with
  | lt =>
      have lengthLt : (normalizePart left).length < (normalizePart right).length :=
        Nat.compare_eq_lt.mp lengthOrder
      have valueLt := canonical_length_lt_value_lt leftCanonical rightCanonical lengthLt
      rw [← leftValue, ← rightValue]
      exact (Nat.compare_eq_lt.mpr valueLt).symm
  | eq =>
      have lengths : (normalizePart left).length = (normalizePart right).length :=
        Nat.compare_eq_eq.mp lengthOrder
      rw [← leftValue, ← rightValue]
      exact compareDigitsLex_value lengths
  | gt =>
      have lengthGt : (normalizePart right).length < (normalizePart left).length :=
        Nat.compare_eq_gt.mp lengthOrder
      have valueGt := canonical_length_lt_value_lt rightCanonical leftCanonical lengthGt
      rw [← leftValue, ← rightValue]
      exact (Nat.compare_eq_gt.mpr valueGt).symm

/-- The dotted-version loop compares each present component and supplies zero
    for a missing component, continuing until both lists are exhausted. -/
def comparePartsPadded : List Nat → List Nat → Ordering
  | [], [] => .eq
  | left :: leftTail, [] =>
      (compare left 0).then (comparePartsPadded leftTail [])
  | [], right :: rightTail =>
      (compare 0 right).then (comparePartsPadded [] rightTail)
  | left :: leftTail, right :: rightTail =>
      (compare left right).then (comparePartsPadded leftTail rightTail)

theorem compareZero_lt_of_not_single_zero {parts : List Nat}
    (nonempty : parts ≠ []) (notSingleZero : parts ≠ [0]) :
    compare ([0] : List Nat) parts = .lt := by
  cases parts with
  | nil => exact (nonempty rfl).elim
  | cons first rest =>
      cases first with
      | zero =>
          cases rest with
          | nil => exact (notSingleZero rfl).elim
          | cons next tail =>
              simp [List.compare_cons_cons]
      | succ number =>
          have zeroLt : compare (0 : Nat) (number + 1) = .lt :=
            Nat.compare_eq_lt.mpr (by omega)
          simp [List.compare_cons_cons, zeroLt]

theorem compare_not_single_zero_gt {parts : List Nat}
    (nonempty : parts ≠ []) (notSingleZero : parts ≠ [0]) :
    compare parts ([0] : List Nat) = .gt := by
  cases parts with
  | nil => exact (nonempty rfl).elim
  | cons first rest =>
      cases first with
      | zero =>
          cases rest with
          | nil => exact (notSingleZero rfl).elim
          | cons next tail =>
              simp [List.compare_cons_cons]
      | succ number =>
          have zeroGt : compare (number + 1) (0 : Nat) = .gt :=
            Nat.compare_eq_gt.mpr (by omega)
          simp [List.compare_cons_cons, zeroGt]

theorem normalizeParts_cons (head : Nat) (tail : List Nat) :
    normalizeParts (head :: tail) =
      if normalizeParts tail = [0] then [head] else head :: normalizeParts tail := by
  cases tail with
  | nil => simp [normalizeParts]
  | cons next rest => simp [normalizeParts]

theorem normalizeParts_cons_compare (leftHead rightHead : Nat)
    (leftTail rightTail : List Nat) :
    compare (normalizeParts (leftHead :: leftTail))
        (normalizeParts (rightHead :: rightTail)) =
      (compare leftHead rightHead).then
        (compare (normalizeParts leftTail) (normalizeParts rightTail)) := by
  by_cases leftZeroTail : normalizeParts leftTail = [0] <;>
    by_cases rightZeroTail : normalizeParts rightTail = [0]
  · rw [normalizeParts_cons, normalizeParts_cons]
    simp [leftZeroTail, rightZeroTail, List.compare_cons_cons]
  · have rightNonempty : normalizeParts rightTail ≠ [] := normalizeParts_ne_nil rightTail
    have rightZeroLt : compare ([0] : List Nat) (normalizeParts rightTail) = .lt :=
      compareZero_lt_of_not_single_zero rightNonempty rightZeroTail
    have rightNilLt : compare ([] : List Nat) (normalizeParts rightTail) = .lt := by
      cases normalized : normalizeParts rightTail with
      | nil => exact (rightNonempty normalized).elim
      | cons head tail => simp
    rw [normalizeParts_cons, normalizeParts_cons]
    simp [leftZeroTail, rightZeroTail, List.compare_cons_cons, rightZeroLt, rightNilLt]
  · have leftNonempty : normalizeParts leftTail ≠ [] := normalizeParts_ne_nil leftTail
    have leftGtZero : compare (normalizeParts leftTail) ([0] : List Nat) = .gt :=
      compare_not_single_zero_gt leftNonempty leftZeroTail
    have leftNilGt : compare (normalizeParts leftTail) ([] : List Nat) = .gt := by
      cases normalized : normalizeParts leftTail with
      | nil => exact (leftNonempty normalized).elim
      | cons head tail => simp
    rw [normalizeParts_cons, normalizeParts_cons]
    simp [leftZeroTail, rightZeroTail, List.compare_cons_cons, leftGtZero, leftNilGt]
  · rw [normalizeParts_cons, normalizeParts_cons]
    simp [leftZeroTail, rightZeroTail, List.compare_cons_cons]

theorem comparePartsPadded_nil_left (right : List Nat) :
    comparePartsPadded [] right = compare (normalizeParts []) (normalizeParts right) := by
  induction right with
  | nil => simp [comparePartsPadded, normalizeParts]
  | cons head tail ih =>
      rw [comparePartsPadded, ih]
      have normalizedHeads := normalizeParts_cons_compare 0 head [] tail
      simpa [normalizeParts] using normalizedHeads.symm

theorem comparePartsPadded_normalize (left right : List Nat) :
    comparePartsPadded left right = compare (normalizeParts left) (normalizeParts right) := by
  induction left generalizing right with
  | nil => exact comparePartsPadded_nil_left right
  | cons leftHead leftTail ih =>
      cases right with
      | nil =>
          rw [comparePartsPadded, ih []]
          have normalizedHeads := normalizeParts_cons_compare leftHead 0 leftTail []
          simpa [normalizeParts] using normalizedHeads.symm
      | cons rightHead rightTail =>
          rw [comparePartsPadded, normalizeParts_cons_compare]
          simp [ih]

/-- Drop trailing zero components while keeping a single zero for an
    all-zero version. The empty input makes the function total. The
    parser requires at least one nonempty component. -/
def normalizeComponents : List (List DecimalDigit) → List (List DecimalDigit)
  | [] => [[0]]
  | head :: tail =>
      let rest := normalizeComponents tail
      if rest = [[0]] then [normalizePart head] else normalizePart head :: rest

theorem normalizeComponents_ne_nil (parts : List (List DecimalDigit)) :
    normalizeComponents parts ≠ [] := by
  cases parts with
  | nil => simp [normalizeComponents]
  | cons head tail => simp only [normalizeComponents]; split <;> simp

theorem normalizeComponents_zero (parts : List (List DecimalDigit)) :
    (normalizeComponents parts).map decimalValue = [0] ↔ normalizeComponents parts = [[0]] := by
  cases parts with
  | nil => simp [normalizeComponents, decimalValue]
  | cons head tail =>
      simp only [normalizeComponents]
      split
      · simp [normalizePart_value, normalizePart_value_zero_iff]
      · simp [normalizeComponents_ne_nil]

theorem normalizeComponents_value (parts : List (List DecimalDigit)) :
    (normalizeComponents parts).map decimalValue = normalizeParts (parts.map decimalValue) := by
  induction parts with
  | nil => simp [normalizeComponents, decimalValue, normalizeParts]
  | cons head tail ih =>
      rw [List.map_cons, normalizeParts_cons, ← ih]
      simp only [normalizeComponents, normalizeComponents_zero]
      split <;> simp [normalizePart_value]

theorem normalizePart_idempotent (part : List DecimalDigit) :
    normalizePart (normalizePart part) = normalizePart part := by
  induction part with
  | nil => simp [normalizePart]
  | cons digit tail ih =>
      by_cases h : digit.val = 0 <;> simp [normalizePart, h, ih]

theorem normalizeComponents_canonical (parts : List (List DecimalDigit)) :
    (normalizeComponents parts).map normalizePart = normalizeComponents parts := by
  induction parts with
  | nil => simp [normalizeComponents, normalizePart]
  | cons head tail ih =>
      simp only [normalizeComponents]
      split <;> simp [normalizePart_idempotent, ih]

/-- The inner comparison receives canonical digits. Equal inputs take
    the fast path. Otherwise compare widths and then successive digits. -/
def compareComponent (left right : List DecimalDigit) : Ordering :=
  if left = right then .eq else
    match compare left.length right.length with
    | .eq => compareDigitsLex left right
    | order => order

theorem compareComponent_normalized (left right : List DecimalDigit) :
    compareComponent (normalizePart left) (normalizePart right) =
      compare (decimalValue left) (decimalValue right) := by
  unfold compareComponent
  split
  · next same =>
      rw [← normalizePart_value left, ← normalizePart_value right, same]
      exact (Nat.compare_eq_eq.mpr rfl).symm
  · exact compareDecimalPart_value left right

/-- `rc-version-parts-compare` supplies the digit string "0" at
    indexes beyond the shorter input. -/
def compareDecoded : List (List DecimalDigit) → List (List DecimalDigit) → Ordering
  | [], [] => .eq
  | left :: leftTail, [] =>
      (compareComponent left [0]).then (compareDecoded leftTail [])
  | [], right :: rightTail =>
      (compareComponent [0] right).then (compareDecoded [] rightTail)
  | left :: leftTail, right :: rightTail =>
      (compareComponent left right).then (compareDecoded leftTail rightTail)

theorem compareDecoded_value (left right : List (List DecimalDigit)) :
    compareDecoded (left.map normalizePart) (right.map normalizePart) =
      comparePartsPadded (left.map decimalValue) (right.map decimalValue) := by
  have zeroLeft (digits : List DecimalDigit) :
      compareComponent [0] (normalizePart digits) = compare 0 (decimalValue digits) :=
    compareComponent_normalized [] digits
  have zeroRight (digits : List DecimalDigit) :
      compareComponent (normalizePart digits) [0] = compare (decimalValue digits) 0 :=
    compareComponent_normalized digits []
  induction left generalizing right with
  | nil =>
      induction right with
      | nil => simp [compareDecoded, comparePartsPadded]
      | cons head tail ih =>
          simpa only [List.map_nil, List.map_cons, compareDecoded, comparePartsPadded,
            zeroLeft] using congrArg (Ordering.then (compare 0 (decimalValue head))) ih
  | cons head tail ih =>
      cases right with
      | nil =>
          simpa only [List.map_nil, List.map_cons, compareDecoded, comparePartsPadded,
            zeroRight] using congrArg (Ordering.then (compare (decimalValue head) 0)) (ih [])
      | cons digit rest =>
          simp only [List.map_cons, compareDecoded, comparePartsPadded,
            compareComponent_normalized, ih]

theorem compareNormalizedComponents_refines_Version (left right : List (List DecimalDigit)) :
    compareDecoded (normalizeComponents left) (normalizeComponents right) =
      Version.compare ⟨left.map decimalValue⟩ ⟨right.map decimalValue⟩ := by
  have comparison := compareDecoded_value (normalizeComponents left) (normalizeComponents right)
  simpa only [normalizeComponents_canonical, normalizeComponents_value, comparePartsPadded_normalize,
    normalizeParts_idempotent, Version.compare] using comparison

/-- `rc-digit` tests the ten ASCII digits in order. Using their Unicode
    scalar values here makes the bounds explicit. -/
def decodeDigit (c : Char) : Option DecimalDigit :=
  if c.toNat = 48 then some 0 else
  if c.toNat = 49 then some 1 else
  if c.toNat = 50 then some 2 else
  if c.toNat = 51 then some 3 else
  if c.toNat = 52 then some 4 else
  if c.toNat = 53 then some 5 else
  if c.toNat = 54 then some 6 else
  if c.toNat = 55 then some 7 else
  if c.toNat = 56 then some 8 else
  if c.toNat = 57 then some 9 else none

theorem decodeDigit_value (c : Char) :
    (decodeDigit c).map Fin.val = digitValue c := by
  unfold decodeDigit
  repeat' split
  all_goals simp_all [digitValue]
  all_goals first | rfl | omega

private def accumulate (state : Option Nat) (character : Char) : Option Nat := do
  let before ← state
  let digit ← digitValue character
  pure (before * 10 + digit)

private theorem accumulate_value (chars : List Char) (state : Option Nat) :
    chars.foldl accumulate state = (do
      let before ← state
      let digits ← chars.mapM decodeDigit
      pure (before * 10 ^ digits.length + decimalValue digits)) := by
  induction chars generalizing state with
  | nil => cases state <;> simp [decimalValue]
  | cons c rest ih =>
      rw [List.foldl_cons, ih, List.mapM_cons]
      unfold accumulate
      rw [← decodeDigit_value]
      cases state <;> cases decodeDigit c <;> cases rest.mapM decodeDigit <;>
        simp [decimalValue, Nat.pow_succ, Nat.add_mul, Nat.mul_assoc,
          Nat.mul_comm, Nat.add_assoc]

def decodePart (chars : List Char) : Option (List DecimalDigit) :=
  if chars.isEmpty then none else chars.mapM decodeDigit

theorem decodePart_value (chars : List Char) :
    (decodePart chars).map decimalValue = parseDecimalChars chars := by
  unfold decodePart parseDecimalChars
  split
  · rfl
  · change (chars.mapM decodeDigit).map decimalValue = chars.foldl accumulate (some 0)
    rw [accumulate_value]
    cases chars.mapM decodeDigit <;> simp

theorem decodeParts_value (parts : List (List Char)) :
    (parts.mapM decodePart).map (List.map decimalValue) = parts.mapM parseDecimalChars := by
  induction parts with
  | nil => rfl
  | cons head tail ih =>
      rw [List.mapM_cons, List.mapM_cons, ← decodePart_value, ← ih]
      cases decodePart head <;> cases tail.mapM decodePart <;> simp

/-- `rc-version-split` rejects a nondigit immediately and rejects an
    empty component at either a dot or the end of input. -/
def splitLoop : List Char → List DecimalDigit → List (List DecimalDigit) →
    Option (List (List DecimalDigit))
  | [], part, done => if part.isEmpty then none else some (done ++ [part])
  | c :: rest, part, done =>
      if c = '.' then
        if part.isEmpty then none else splitLoop rest [] (done ++ [part])
      else do
        let digit ← decodeDigit c
        splitLoop rest (part ++ [digit]) done

private theorem finishPart (chars : List Char) :
    decodePart chars = (do
      let part ← chars.mapM decodeDigit
      if part.isEmpty then none else some part) := by
  cases chars with
  | nil => rfl
  | cons c rest =>
      simp only [decodePart, List.isEmpty_cons, Bool.false_eq_true, ite_false, List.mapM_cons]
      cases decodeDigit c <;> cases rest.mapM decodeDigit <;> simp

private theorem splitLoop_correct (input current : List Char) (completed : List (List Char)) :
    ((splitCharsAt.go '.' input current completed).mapM decodePart) = (do
      let part ← current.reverse.mapM decodeDigit
      let done ← completed.reverse.mapM decodePart
      splitLoop input part done) := by
  induction input generalizing current completed with
  | nil =>
      rw [splitCharsAt.go, List.reverse_cons, List.mapM_append, List.mapM_cons,
        finishPart current.reverse]
      cases current.reverse.mapM decodeDigit <;> cases completed.reverse.mapM decodePart <;>
        simp [splitLoop]
      split <;> rfl
  | cons c rest ih =>
      rw [splitCharsAt.go]
      by_cases dot : c = '.'
      · rw [ite_eq_left dot, ih, List.reverse_cons, List.mapM_append, List.mapM_cons,
          finishPart current.reverse]
        cases current.reverse.mapM decodeDigit <;> cases completed.reverse.mapM decodePart <;>
          simp [splitLoop, dot]
        split <;> rfl
      · rw [ite_eq_right dot, ih, List.reverse_cons, List.mapM_append, List.mapM_cons]
        cases current.reverse.mapM decodeDigit <;> cases completed.reverse.mapM decodePart <;>
          cases digit : decodeDigit c <;> simp [splitLoop, dot, digit]

def decodeVersion (digits : List Char) := splitLoop digits [] []

theorem decodeVersion_value (digits : List Char) :
    (decodeVersion digits).map (List.map decimalValue) =
      (splitCharsAt '.' digits).mapM parseDecimalChars := by
  rw [← decodeParts_value, splitCharsAt, splitLoop_correct]
  simp [decodeVersion]

theorem parseVersionName_decimal (text : String) :
    parseVersionName ("v" ++ text) =
      (decodeVersion text.toList).map fun parts =>
        (⟨(normalizeComponents parts).map decimalValue⟩ : Version) := by
  simp [parseVersionName, ← decodeVersion_value]
  by_cases empty : text = ""
  · subst text; rfl
  · cases decodeVersion text.toList <;> simp [empty, normalizeComponents_value]

/-- Return no ordering for an invalid component on either side. No
    fixed-width arithmetic is needed to compare the decoded inputs. -/
def compareDecimalVersions (left right : String) : Option Ordering := do
  let l ← decodeVersion left.toList
  let r ← decodeVersion right.toList
  pure (compareDecoded (normalizeComponents l) (normalizeComponents r))

theorem compareDecimalVersions_refines_parser (left right : String) :
    compareDecimalVersions left right = (do
      let l ← parseVersionName ("v" ++ left)
      let r ← parseVersionName ("v" ++ right)
      pure (Version.compare l r)) := by
  rw [parseVersionName_decimal, parseVersionName_decimal]
  unfold compareDecimalVersions
  cases decodeVersion left.toList <;> cases decodeVersion right.toList <;>
    simp [compareNormalizedComponents_refines_Version, normalizeComponents_value,
      Version.compare, normalizeParts_idempotent]

end Uniform.ReaderConditionals.VersionRefinement
