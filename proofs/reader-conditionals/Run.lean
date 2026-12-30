import Receipt

-- Run the compiled and audited checker for every invocation in the suite.
def main (args : List String) : IO Unit :=
  Uniform.ReaderConditionals.Receipt.main args
