# Porting `claude/intelligent-einstein-vj03b3` to `andre-dev`

Instructions for agents; status in [GOALS.md](GOALS.md). Base every branch on `origin/andre-dev` and open a PR into
`andre-dev`. Read [DESIGN.md](DESIGN.md) and [WRITE_PIPELINES.md](WRITE_PIPELINES.md) first.

## Ground rules

- **One way to do a job, the `andre-dev` way.** Reading is the conversion pipeline (`ProgrammingStateConverter`,
  frontends → `NeutralProgram` → `ParsedProgramBuilder` → `BeExpression`); writing is `BeToJava` / `BeToPython` /
  `BeToSnap`; built-ins live in the intrinsic registry (`vm/conversion/intrinsics`, `IntrinsicSpellings`).
- **Do not merge the reference branch** or cherry-pick its conversion code: it uses readers and printers `andre-dev`
  deleted. It is a reference for behaviour and tests only; port behaviour by re-implementing it in the pipeline.
- **Class diagrams built from the parsers win** (`vm/conversion/views`). Do not port the expression-based diagram
  (`BeUmlDiagram`), its edits (`BeStructure`), the class-diagram annotation or BeExpression navigation in the Java and
  Python editors.
- **Keep the repository rules** in `AGENTS.md`.

Reference branch commits are cited by hash, e.g. `git show 6ae12ae19`.

## Status

Done: the block editor (`docs/block-editor.md`), the small independent commits (one client suite at a time, the
`FeedbackControl` part of `95bea70d6`, lists as program arguments, unfinished code in data tests), the built-ins of
area 3 (text, list index/remove/insert, random whole numbers, π, rounding, `None`), the round-trip corpora
(`vm/conversion/roundtrip`, `CorpusRoundTripSpec`, JVM `ExternalExecutionSpec`), whole numbers as `Int` and visibility
in `BeExpression`.

Open, each after a decision:

- A class diagram for the block editor and Snap: a composition through the Java writer and the Java UML route,
  mapping diagram keys to `BeFocus`; never a second diagram builder.
- The reference's warning for private members used outside their class (`PrivateMemberUses`, reference `860c172f8`).
