# Programming project formats (Layer 0)

[`ProgrammingStateConverter`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgrammingStateConverter.scala)
owns `readText`, asynchronous `readProject` and synchronous `writeProject`. Reading returns
`Future[Either[ProjectError, RawProgram]]`; malformed input does not fail the Future.
These methods do not parse, translate, guess roles or split source. Writing a program (`toRaw`, `toBytes`) is the
language writers' job ([writing a project](#writing-a-project)); reading is the [conversion pipeline](programming-conversions.md).

The public models are in [`vm/conversion/project`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/project).
`RawProgram` is an ordered, non-empty collection of `TextBasedProgramModule`s plus program dependencies: `RawProgram.of`
takes a first module, `RawProgram.fromModules` gives none for no modules, and readers fail an archive or BlueJ project
without modules with `ProjectError.NoProgram` (the import dialog's own message). Each module has a `ModuleId`, its
`ModuleFormat` and exact text, nothing else ([text is the state](programming-conversions.md#text-is-the-state)). An id is
a relative path (`ModuleIdPathBased`: files, archives, and modules an editor names after their class, `ModuleId.named`:
class `SecondMain` → `SecondMain.java`, a Python class → `<Class>.py`) or a UUID (`ModuleIdUuidBased`, only while no
name can be derived); a program may mix them, and writing an archive names a UUID module `<uuid>.<ext>`. Renaming a
module's class renames a path derived from it, a UUID and the file of a public Java class (`ModuleId.renamed`; a path
another module holds is refused). States persist ids as `{"$type":"PathBased","path":…}` / `{"$type":"UuidBased","uuid":…}`;
the archive manifest keeps plain paths.
Merge drops exact duplicates and rejects a conflicting identity, including conflicting formats.

| Grammar entry point | Source | Annotated |
| --- | --- | --- |
| Java compilation unit | `.java` | `.evajava` |
| Java statements | `.jsh` | `.evajsh` |
| Python module | `.py` | `.evapy` |
| Snap project | `.xml` | `.evasnap` |
| Eva expression (the shared tree's `ProgrammingState.serializer` JSON) | `.evacode` | `.evaevacode` |

`ProgrammingProjectFormat.forFileName` recognizes these and `.zip` (an archive). A single-file read derives `main.<source extension>`
as its identity; archive paths are module identities. Filename detection is case-insensitive, identities are case-sensitive.
Class overrides in `ArchiveLayout` use canonical `BeEntityName` keys. Layout is an instruction to the language
writers: the storage codec packs the modules it receives, without rearranging them or applying role-based omissions.

Annotated files use the `edusquirrel-module` JSON envelope (version 1): kind, text and dependencies.
Archives contain a `project.json` manifest with the `edusquirrel-project` schema (version 1), ordered module paths,
formats, plus program dependencies. The manifest is authoritative even when an entry's extension differs.
Without a manifest, entries are classified by extension; unknown files are rejected rather than silently discarded.
Annotated entries in a manifested archive keep no dependencies of their own; they live in the manifest only.
Persisted names and the manifest layout are pinned by `ProjectModelSpec`; no earlier schemas are read.

`BlueJ(title)` is a ZIP of one folder (`InfoUtil.fileNameSafe(title)`) holding plain Java compilation units,
`package.bluej` (each class a target) and `README.TXT` (the title; the dependencies' classes, `KnownDependencies.javaClass`,
under `LIBRARIES`). It has no manifest and keeps no meta information; it keeps libraries only as their classes, so
writing rejects a dependency without its class. Reading strips the folder, `package.bluej` and `README.TXT`, and the
library classes read back as ordinary modules.

Source bytes are strict UTF-8 and retain BOMs, whitespace and line endings, including unfinished code. Annotated JSON
and ZIP containers are written canonically: source text and data are lossless, original JSON layout, ZIP timestamps,
comments and compression choices are not retained. A plain single file cannot carry separate metadata or dependencies;
writing it with either is rejected. Use an annotated file or archive to retain them.

ZIP reads support stored and DEFLATE entries, UTF-8 names and data descriptors. JVM reads use the standard inflater;
JavaScript reads use native `DecompressionStream("deflate-raw")`, hence asynchronous reads and no new compression
dependency. A runtime without that API can still read plain/stored files, and receives a clear error for compressed ZIPs.
`ZipDirectory.write` stores entries uncompressed, modified at the caller's `modified` instant as the viewer's local time
(`ProjectCodec.fixedTime` by default, so writes are reproducible). The codec checks paths, duplicate names, sizes and checksums;
it rejects encrypted entries, symlinks, split archives and unsupported compression. Limits are 16 MiB per file,
64 MiB total/input and 4,096 ZIP entries including the manifest. No files are extracted to disk.

## Writing a project

`ProgrammingStateConverter.toRaw(program, format, humanLanguage)` writes a `ProgrammingState` as Layer 0;
`toBytes` then packs it with `writeProject` (step `write-project-bytes`, `ProjectLayout.packing`: a `ProjectError`
fails it with a localized message). A single file
of the state's own kind holds it as written (Java or Python text trimmed, Snap's project XML); Eva's holds the shared
tree's state. Otherwise [`ProjectLayout`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/ProjectLayout.scala)
runs one [`LanguageWriter`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/LanguageWriter.scala) per kind the
format names (`JavaWriter` and `JavaStatementsWriter`, `PythonWriter`, `SnapWriter`, wrapping `BeToJava`, `BeToPython`, `BeToSnap`). Each writes the whole
program as parts — one per class, keyed by the class's canonical name, and the global code — and composes any selection of
them into one module's text with the imports it needs. The layout then selects:

| Format | Modules |
| --- | --- |
| `SingleFile` | One module `main.<ext>`, the whole program as its state of that language prints it |
| `Archive`, `OneModulePerClass` | `<Class>.<ext>` per class (in its override's format), the global code (`Main.java`, `main.jsh`, `main.py`), and the unused code |
| `Archive`, `OneModulePerPart` | `classes.<ext>` per class format, the global code, and the unused code |
| `BlueJ` | `<Class>.java` per class as written (its module's atomic modules, `TextBasedProgramModule.atomarModules`: with all imports and the comments before it), without `package` (other languages and Java loose code are written as classes first); then the class of each library the program requires (`Turtle` with forwarding methods for the spellings it calls) unless the program defines it: these libraries are the project's dependencies |

File names are unique ignoring case (`_2`, `_3`, … otherwise). Snap keeps its meta information in the project's scene
header; the writers' [writing patterns](programming-conversions.md#writing-patterns) report what each language changes
as the writing step's diagnostics. Writing fails, with a step
diagnostic, when a Snap project would share the program with other kinds (it holds the whole program), or when the
writers of a mixed layout disagree on the classes (Python writes classes of static members only as module code). A plain
single file drops the libraries, with a warning.

Unused code (detached scripts, the `unused_code` functions) stays in a single file's text. An archive's writers write it
apart (`LanguageWriter.writeWithUnusedCodeApart`) as the last module, in the format `ArchiveLayout.unusedCode` names:
`UnusedCode.java`, a class of the functions as static methods, `UnusedCode.jsh`, those methods alone, or `unused_code.py`, the functions; `None` leaves it
out with a warning (`ArchiveLayout.default` writes it in its global code's format). Reading recognizes such a module by
its reserved name (`ModuleId.holdsUnusedCode`, Layer 1's `Program.unusedCode`) and lowers its functions as module
functions before the start (`def main()`, Java's first `main`), where converting Snap places detached scripts; so an
archive reads back as its single file does (`UnusedCodeLayoutSpec`).

### Java statements (`.jsh`)

A `.jsh` module is loose Java code in JShell's syntax: imports, class declarations, methods and statements without an
enclosing class. The Java frontend reads it as it reads loose code beside classes (`JavaToNeutral`): static fields and
methods outside a class are module code, a `main` among them is the program's start, all other statements are the
body of the entry function `main` (their variables are its locals); comments stay with what follows them.
`JavaStatementsWriter` writes the generated `Main`'s members outside a class in the same spellings as `.java`, then
its `main`'s body as statements, so it runs in JShell (`static` is optional there) and reads back as the `.java` does:

```java
static int count = 0;

static int twice(int x) {
    count = count + 1;
    return 2 * x;
}

int y = twice(3);
System.out.println(y + count);
```

`WritingRoundTripLawSpec` checks that law, `JShellExecutionSpec` the output against JShell. A `.jsh` keeps module
comments, which `.java` drops. A program started by a class's static `main` (`class Main` + `Main.main()`) is
written as that class, which reading starts as it starts a `.java` class, while JShell does not. JShell continues
after a statement that throws; the libraries (`Turtle`) are not defined in a plain JShell. Converting a `.jsh` reads it
to the shared tree, so the editor's Java state stays class-based.

Each writer writes the Normalized form: no normalizing pattern rewrites anything a writer writes, alone or as a whole
(`WritingRoundTripLawSpec`).

## Downloads and imports

The editor's download ([`ProjectDownload`](../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectDownload.scala))
writes `ProgrammingStateConverter.toBytes` in the format of the state's language: `BlueJ(title)` for Java, a single
`.py`, Snap `.xml` or Eva `.evacode` file otherwise, named `InfoUtil.downloadName` (time, then subject) plus the
extension. When nothing is saved, the failed step's localized message is shown beside the button
(`ProjectDownloadSpec` pins every language's download).

The Import button ([`ProjectImportDialog`](../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectImportDialog.scala))
opens a dialog with a file area and a code area; the last one used is previewed and imported. The logic is
[`ProgramImport`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgramImport.scala) (`ProgramImportSpec`),
on the public converter API only:

- **Reading:** a file through `readProject` in the format of `ProgrammingProjectFormat.forFileName` (a ZIP as `BlueJ`,
  which also takes an archive with its manifest at the root), pasted code through `readText`, then converted as all
  raw text is ([`convert`](programming-conversions.md#states-and-what-converts-to-them): one module by `readState`, an
  `.evacode` file by the state's serializer, several BlueJ classes as several modules of a text-based state, a `.jsh` to
  the shared tree).
- **Detection** (`ProgramImport.detect`): XML holding a Snap project is Snap; otherwise Java or Python, whichever parse
  leaves fewer unreadable spans (`SourceView.unreadable`); ties go to the answer's language, then Java. The user can
  override it.
- **Libraries:** the state depends only on the libraries of the exercise's starting answer
  (`EvaEditorEnvironment.startingAnswer`); those it holds or calls beyond them (`ConvertedState.added`, `missing`) are
  listed as not provided, never added.
- **Preview and import** (debounced, in a Future): `ProgramImport.Plan` holds the languages, what only an import reports
  (`unsupportedParts`, the libraries not provided) and the conversion to the answer's language
  (`convertToLanguage`, a `ConvertedState`), shown by the report of Eva's dialogs (`EvaStateDialogs.report`: changes and
  dependencies). A failed conversion disables Import; Import writes the converted state as a MAJOR change, like a
  language switch.
