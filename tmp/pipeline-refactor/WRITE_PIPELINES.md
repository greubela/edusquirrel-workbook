# Write pipelines

Implemented; status in [GOALS.md](GOALS.md). The writers are `BeToJava` (also `.jsh`), `BeToPython` and `BeToSnap`
behind the `LanguageWriter`s and the steps `be-to-java`, `be-to-python`, `be-to-snap` / `be-to-snap-xml`; built-ins
are spelled through `IntrinsicSpellings.spelling`. The old printers (`GenericJavaLikeStringPrinter`,
`toStringInLanguage`, `JavaSpelling`, `SnapProjectXml`, …) are deleted. Maintained description:
[programming conversions](../../docs/programming-conversions.md) and
[writing a project](../../docs/programming-project-formats.md#writing-a-project).

```
BeExpression ─ BeToJava (one match; type-dependent choices) → normalized Java, one part per class + global code
Python alike; Snap: BeToSnap → (SnapScalaModel.Document, SnapStateMetaInformation) → XML
```

## Agreed principles

- **One source of truth per target language.** Its writer is the only way a `BeExpression` becomes text, for whole
  programs and fragments (`ProgrammingStateConverter.fragment`) alike.
- **Grouped by target, not spread over node classes.** One immutable converter per target with one exhaustive match
  over `BeExpression`; no per-node printing methods.
- **Types are decided in the converter.** Choices that need static types, bound call targets or scopes (Java casts vs
  `Integer.parseInt`, text `.equals`, `(double) a / b`, list item casts, `String.valueOf`/`str()` in text `+`,
  `Main.f(…)`, declarations on first assignment, Python `global` and `ClassVar`) are made by the converter, which writes
  one canonical form. The neutral layer stays reading-only.
- **Writers write the normalized form.** Writers write `i = i + 1`, `x = x + y`, `len(xs) - n`, not the idioms, so
  patterns need no inverters. Java's global code is written as `public class Main`.
- **The converter emits strings.** It creates no `SourceSpan`s or trees.
- **Round trips compare normalized programs**: the reading steps up to Normalized with spans erased
  (`Pipelines.rawComparable`, `LayoutFreeProgram`). A round trip through any languages gives the same normalized
  program, and writing is a fixpoint (`WritingRoundTripLawSpec`). Normalizing with the reading steps alone keeps
  reading losses visible.
- **Known normalizations of round trips.** Through Java, `print(a, b)` becomes one joined text. Through Snap, division
  reads as IEEE division and variables get Snap's types and values once; a second pass changes nothing.

## Decisions

- **A. Types on the write side:** made by the per-language converter from `BeExpression`; the neutral layer is not
  used for writing (it would have to carry types and call kinds again).
- **B. Normalized form:** writers write the form the reading patterns produce; round trips compare normalized
  programs, so patterns need no inverses.
- **C. Formatting:** writing is canonical (no source layout kept); comments survive.
- **D. Grouping:** one converter per target with one exhaustive match, no per-node printing methods.
- **Libraries:** Java writes no library code (libraries are the state's dependencies, exported as files); Python's
  imports and helpers depend on the program's calls, so `BeToPython` writes them.
- **Persisted data** is unaffected: state formats do not change.
- **Writing patterns** (D9 in [GOALS.md](GOALS.md)): what a target cannot hold is changed by explicit `WritingPattern`s
  (rewrite steps before the writer, or reported by the writer as it writes); the change stays when the text is read back. No meta information is written
  beside Java's or Python's text.
