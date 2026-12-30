import VersionReceipt

open Lean
open Uniform.ReaderConditionals.VersionReceipt

def main (args : List String) : IO Unit := do
  let [path] := args | throw <| IO.userError "usage: RunVersions.lean INPUT.json"
  let text ← IO.FS.readFile path
  let outcomes ← match Json.parse text >>= Json.getArr? >>= (·.toList.mapM checkRow) with
    | .ok results => pure results
    | .error error => throw <| IO.userError error
  let accepted := outcomes.count true
  let refused := outcomes.count false
  if accepted == 0 || refused == 0 then
    throw <| IO.userError "expected both accepted and refused decimal comparisons"
  IO.println <| Json.compress <| Json.mkObj [
    ("stage2VersionComparisons", toJson outcomes.length),
    ("orders", toJson accepted),
    ("refusals", toJson refused),
    ("mutationChecks", toJson (4 * accepted + refused))]
