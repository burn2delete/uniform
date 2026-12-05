# Language Reference

The Uniform reference is organized for lookup. Guides teach a path through the
language; reference pages state the relevant rules and current support
boundary.

## Reference Pages

- [The Reader](reader.md) - source files, symbols, literals, collections,
  comments, quoting, and metadata.
- [Evaluation](evaluation.md) - how forms produce values and effects.
- [Special Forms](special-forms.md) - the small semantic core.
- [Command Line](cli.md) - current public commands and product-boundary
  metadata.
- [Glossary](glossary.md) - Uniform-specific language and artifact terms.

## Support Labels

- **Available now**: exercised through the public `uniform` executable.
- **Language contract**: normatively specified, but not necessarily available
  through the public executable.

Some compiler artifact commands expose internal evidence for more of the
design. Their existence is not a public runtime-support claim.

## Normative References

If a public reference page and a normative contract appear to disagree, use
the contract and treat the public page as stale:

- [L1 - Surface Syntax](../../phase-01-core-language/011-l1-surface-syntax-specification.md)
- [L2 - Core Semantics](../../phase-01-core-language/012-l2-core-language-semantics.md)
- [L3 - Namespaces and Modules](../../phase-01-core-language/013-l3-namespace-and-module-system-specification.md)
- [D3 - Terminology](../../phase-00-foundation-and-thesis/004-d3-terminology-and-concept-model.md)
- [T1 - CLI](../../phase-13-tooling-and-developer-experience/177-t1-cli-specification.md)
