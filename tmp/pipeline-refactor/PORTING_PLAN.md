# Porting `claude/intelligent-einstein-vj03b3` to `andre-dev`: open work

Instructions for agents. Base every branch on `origin/andre-dev` and open a PR into `andre-dev`. Read
[DESIGN.md](DESIGN.md) and [WRITE_PIPELINES.md](WRITE_PIPELINES.md) first.

## Ground rules

- **Golden rule: one way to do a job, the `andre-dev` way.** Reading is `vm/pipeline` (`JavaProgramParser`,
  `PythonProgramParser`, `SnapToNeutral` → `NeutralProgram` → `ParsedProgramBuilder` → `BeExpression`). Writing is
  `BeToJava` / `BeToPython` / `BeToSnap` behind the `Pipelines` routes. Built-ins live in the intrinsic
  registry (`vm/conversion/intrinsics`, `IntrinsicSpellings`).
- **Do not merge `claude/intelligent-einstein-vj03b3`**, and do not cherry-pick its conversion code. It still uses the
  old readers and printers that `andre-dev` deleted, including `JavaParser`, `PythonAstParserSimple`,
  `BeExpressionToJavaStr`, `BeExpressionToPythonString`, `GenericJavaLikeStringPrinter`, `JavaSpelling`,
  `SourceLiterals`, `DecimalPlaces`, `WholeTruncation` and `JavaOperandWidths`. It is a reference for behaviour and tests
  only. Port behaviour by re-implementing it in the pipeline.
- **Class diagrams built from the parsers win** (`vm/conversion/views`, `JavaUmlDiagram`/`PythonUmlDiagram`, `JavaDeclarations`).
  Do not port these from the reference branch:
  - the expression-based diagram (`BeUmlDiagram`);
  - its edits (`BeStructure`, the `editor/code/uml` package);
  - the class-diagram annotation (`ClassDiagramSource`, the annotation format);
  - BeExpression navigation in the Java/Python editors.
- **Keep the repository rules** in `AGENTS.md`: state rule, cache rule, persisted-data policy (explicit persisted names),
  and concise docs.

Reference branch commits are cited by hash, e.g. `git show 6ae12ae19`.

## 1. Block editor (done in branch `claude/block-editor-port`, PR into `andre-dev`)

Porting the reference branch's final block editor onto `andre-dev`:
- drop gaps and C-blocks;
- dragging, with free scripts (`BeFreeScripts`);
- word order per language;
- variable blocks and the variable dialog;
- a focused body chosen in a select (main, functions, methods);
- the palette.

Reference commits:
- `281f8a15e` drop gaps and C-blocks
- `8316f409d` open empty bodies and word order per language
- `2c9b9ec17` dragging and free scripts
- `1337ac667` function focus and variable blocks
- `243230ce4`, `b95d84885` focus follow-ups
- `6ae12ae19` palette

Changes to the reference version:
- No class-diagram panel; `BeProgramStructure` is trimmed to focus and variables. Adding, renaming and deleting
  classes and functions belongs to the parser-based diagrams.
- Block labels use `BeToPython.fragment`.
- `andre-dev`'s `BeForEach` (`collection`) is drawn with a `for each _ in _` header.

Open:
1. Done: specs, `docs/block-editor.md`, `tools/dev/block-editor.browser.test.mjs`.
2. Done: `BeBlockLibrary.values` keeps templates every language reads and writes (list, for-each, append, length). The
   membership (`x in xs`: Snap cannot write `ListContains` yet), text, π, rounding, random and `index_of` templates wait
   for area 3.
4. Later, after a decision: give the block editor a class diagram. The candidate is a composition through
   `javaWriting` → the Java UML route, mapping diagram keys to `BeFocus`. It must not come back as a second diagram builder.

## 2. Small independent commits (done in branch `claude/block-editor-port`, except where noted)

Each one is its own small PR.

- **`60eb3575b`** — client tests run one suite at a time (`build.sbt`), and the editor specs keep the shared dialog
  stand-ins. Check whether `andre-dev`'s client suite still needs it.
- **`95bea70d6`** — only the `FeedbackControl` part: annotations record their outcome without holding a lock over the
  answer's states. The `JavaLibraryClasses`/`PythonLibraryClasses` files in that commit are UML; skip them.
- **`2380fd2e8`** — drop the number-list and sudoku modules (`BeIntrinsic.NumberList`/`Sudoku`, `DataLibraries`).
  Tests pass lists as arguments instead (`ProgramArguments`, `ProgramDataTestGrader`, `SortListExercise`,
  `CreateGdp1WorkbookDraft`, Snap palette). Re-implement it on `andre-dev`. The reference touches deleted printers and
  `TurtleStitchToBeExpressionParser`, so use `BeToJava`/`BeToPython`/`BeToSnap` and `SnapToNeutral` instead.
- Done: `60eb3575b` (one suite at a time), the `FeedbackControl` part of `95bea70d6`, and `2380fd2e8` (lists as
  arguments; the "correct swap by removing and inserting" GDP1 case waits for area 3).
- Open: **Unfinished code in data tests and the preview** (`ProgrammingStateBeExpression.unfinishedCode` in the reference
  branch's `ProgrammingState.scala`): `ProgramDataTestGrader` and `ProgramDataPreview` report "cannot be run yet"
  instead of a run failure. Port this only if `andre-dev`'s tolerant parsers leave unparsable parts in programs.

## 3. Built-ins and interpreter features missing on `andre-dev`

Add each feature through the intrinsic registry: one theme file, spellings for Java, Python and Snap, the interpreter,
and the writers.

| Feature | Java / Python / Snap | Reference |
| --- | --- | --- |
| Text: length, letter at index, upper, lower, trim/strip, contains, split | `t.length()`/`len(t)`, `String.valueOf(t.charAt(i))`/`t[i]`, `WorkbookText.split(t, sep)`/`t.split(sep)` | `045a95ff2`, `bf5a99f69`, `TextFunctionality.scala` |
| Lists: index of, remove at, insert | `xs.indexOf(x)`, `xs.remove(i)`, `xs.add(i, x)` / `index_of`, `pop(i)`, `insert` | `bf5a99f69` (`ListContains` exists on both; keep `andre-dev`'s) |
| Random whole number | `WorkbookRandom.between(a, b)` / `randint(a, b)` / `pick random` | `bf5a99f69` |
| π, rounding halves up | `Math.PI`, `(int) Math.round(x)` / `math.pi`, `math.floor(x + 0.5)` / Snap `round` | `045a95ff2` |
| `None` value; `is` / `is not` (Java `== null`) | interpreter `Value.Nothing` | `e11b3a7f9` (`BeProgramInterpreter`) |

With removing and inserting at an index, restore the GDP1 case "a correct swap that removes and inserts fails only
`testSwapOwnCode`" in `Gdp1WorkbookSpec` (reference branch, same spec), which `andre-dev` cannot run yet.

Then add the matching block palette templates (area 1, step 2) and Snap blocks (`dba197968` shows the Snap side of
text predicates).

## 4. Round-trip corpora as pipeline specs (the main quality gate)

Port these test files from the reference branch, in
`modules/core/shared/src/test/scala/it/evadid/vm/conversion/roundtrip/`:
- `RoundTripCase`, `PythonCorpus` (≈250 programs) and `JavaCorpus` (≈260);
- `RoundTripChecks`, `PythonRoundTripSpec`, `JavaRoundTripSpec` and `CrossLanguageCorpusSpec`;
- `modules/core/jvm/.../roundtrip/ExternalExecutionSpec.scala`, which runs `java` and `python3`.

How:
1. Rewrite `RoundTripChecks` on `andre-dev`'s routes. Read with `ProgrammingState.fromRaw`; write with
   `javaWriting`/`pythonWriting`; compare normalized programs (`javaNormalized`/`pythonNormalized`) as
   `WRITE_PIPELINES.md` prescribes. Keep the behaviour check (interpreter output) and the check that placeholders keep
   their text.
2. Adopt `andre-dev`'s decided normalizations in the expectations. For example, `print(a, b)` through Java is one joined
   text, and Java mains are global code.
3. Fix the failures in the pipeline, not in the tests. Write down any case that turns out to be a decision, not a bug.
   Known candidates, from bugs found on the reference branch:
   - Java number literals `0x1F`, `017`, `1_000`, `10L`, `2.5f`; `andre-dev` rejects them, the reference reads them
     canonically.
   - Java int `/` and `%`: a remainder of ints must stay an int (`7 % 3` printed `1.0` once), and `s == null` must not
     become `s.equals(null)`.
   - A for-each over a variable declared before it; a comment above a class staying with it; constructor visibility
     through Python.
   - Unsupported rather than wrongly read: overloads, `toString`/`equals` overrides, abstract classes, enums, records,
     `var`, a bare `charAt`, and standard-library calls without a shared form (`System.out.print`, `String.format`,
     `Collections.sort`).

Reference commits: `73bb31be9`, `7d596318f`, `e11b3a7f9`, `ffb4dfea8`. The reasoning is in the reference branch's
`docs/programming-conversions.md`, section "Round trips and the shared subset".

## 5. Decisions needed before work

- **Whole numbers as `Int`** (reference `73bb31be9`). Whole literals are `Int`, there are `Int` operator overloads, and a
  whole number in a decimal slot prints as `3.0` or `float(n)`. This is a model-level change to `ParsedProgramBuilder`,
  `ParsedTypeInference` and the writers. Ask before porting.
- **Visibility in BeExpression**: done in branch `claude/visibility-in-beexpression` (PR into `andre-dev`). Open: the
  reference's warning for private members used outside their class (`PrivateMemberUses`, reference `860c172f8`), and
  visibility of Java global code (`Main`'s static members), which is module code without visibility.
- **A class diagram for the block editor and Snap** (area 1, step 4).

## 6. `andre-dev`'s own open items (from DESIGN.md / WRITE_PIPELINES.md)

- Turtle and System as intrinsic themes (the binder still resolves them by name).
- Editor commits: commit sizes and TEMPORARY states done; drafts by definition path in a local editor Var, see
  [GOALS.md](GOALS.md) §3.
- Snap: names in the human language (W9); sets and dictionaries unsupported.
- Set algebra; `d.get(k)` without a default.
- The worker constructor for pipelines.
- Removing `CppParser` and `BeExpressionToLispString`.
