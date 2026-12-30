import Lean.Data.Json
import MatrixReceipt

open Lean
open Uniform.ReaderConditionals.MatrixCorrespondence.Runner

def main (args : List String) : IO Unit := do
  match args with
  | [path] =>
      let text ← IO.FS.readFile path
      let input ← match Json.parse text >>= verifyJson with
        | .ok input => pure input
        | .error error => throw <| IO.userError error
      if input.matrix.configurations.length < 2 then
        throw <| IO.userError "matrix mutation checks require at least two configurations"
      match input.matrix.configurations with
      | _ :: rowTwo :: _ =>
          if rowTwo.exports.isEmpty then
            throw <| IO.userError "public API mutation check requires a signature in row two"
      | _ => throw <| IO.userError "matrix mutation checks require at least two configurations"
      if input.comparisons.isEmpty then
        throw <| IO.userError "production comparison receipt is empty"
      let mutations := mutationResults input
      if mutations.any (fun (_, rejected) => !rejected) then
        throw <| IO.userError "one or more portable matrix mutations were accepted"
      let mutationStatus := Json.mkObj <| mutations.map fun (name, rejected) =>
        (name, toJson (if rejected then "rejected" else "accepted"))
      IO.println <| Json.compress <| Json.mkObj [
        ("status", toJson "accepted"),
        ("checkedConfigurations", toJson input.matrix.configurations.length),
        ("checkedComparisons", toJson input.comparisons.length),
        ("mutations", mutationStatus)]
  | _ =>
      throw <| IO.userError "usage: RunMatrix.lean RECEIPT.json"
