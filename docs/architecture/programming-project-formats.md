# Programming project formats (Layer 0)

[`ProgrammingStateConverter`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgrammingStateConverter.scala)
owns `readText`, asynchronous `readProject` (`Future[Either[ProjectError, RawProgram]]`; malformed input does not fail the
Future) and synchronous `writeProject`. They store and load only: no parsing, translating, role guessing or splitting.
Writing a program (`toRaw`, `toBytes`) is the language writers' job ([writing a project](#writing-a-project)); reading is
the [conversion pipeline](programming-conversions.md).

## Model

The models are in [`vm/conversion/project`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/project).
`RawProgram` is an ordered, non-empty collection of `TextBasedProgramModule`s plus dependencies (`RawProgram.of`,
`RawProgram.fromModules`; an archive without modules fails with `ProjectError.NoProgram`). A module is a `ModuleId`, a
`ModuleFormat` and exact text, nothing else ([text is the state](programming-conversions.md#text-is-the-state)).

- **Ids:** a relative path (`ModuleIdPathBased`; editors name modules after their class, `ModuleId.named`:
  `SecondMain.java`) or, while no name can be derived, a UUID (`ModuleIdUuidBased`, archived as `<uuid>.<ext>`).
  `ModuleId.renamed` follows a class rename (refused if another module holds the path). Persisted as
  `{"$type":"PathBased","path":…}` / `{"$type":"UuidBased","uuid":…}`; the manifest keeps plain paths.
- Merging drops exact duplicates and rejects conflicting identities or formats.

| Grammar entry point | Source | Annotated |
| --- | --- | --- |
| Java compilation unit | `.java` | `.evajava` |
| Java statements | `.jsh` | `.evajsh` |
| Python module | `.py` | `.evapy` |
| Snap project | `.xml` | `.evasnap` |
| Eva expression (`ProgrammingState.serializer` JSON) | `.evacode` | `.evaevacode` |

`ProgrammingProjectFormat.forFileName` recognizes these and `.zip`, case-insensitively (identities are case-sensitive).
A single file reads as `main.<ext>`.

## Storage contracts

- **Annotated files:** `edusquirrel-module` JSON envelope (version 1): kind, text, dependencies.
- **Archives:** a `project.json` manifest (`edusquirrel-project`, version 1) with ordered module paths, formats and
  program dependencies; it is authoritative over extensions. Without one, entries are classified by extension and unknown
  files rejected. Pinned by `ProjectModelSpec`; no earlier schemas are read.
- **`BlueJ(title)`:** a ZIP of one folder (`InfoUtil.fileNameSafe(title)`) with plain compilation units, `package.bluej`
  and `README.TXT` (title, library classes under `LIBRARIES`). No manifest or meta information; the files of the libraries
  the classes use stand beside them ([libraries](programming-conversions.md#libraries-and-built-ins)). Reading strips the folder and
  the BlueJ files and recognizes a library's file by its name.
- **`PythonFolder(title)`:** the same for Python modules, used where a program needs a library's file (`robot.py`).
- **Fidelity:** source bytes are strict UTF-8 and keep BOMs, whitespace, line endings and unfinished code. JSON and ZIP
  containers are written canonically. A plain single file cannot hold dependencies; writing one with them is rejected.
- **ZIP:** stored and DEFLATE entries, UTF-8 names, data descriptors; JavaScript inflates with native
  `DecompressionStream("deflate-raw")` (hence asynchronous reads). `ZipArchive.write` stores entries uncompressed at
  the caller's `modified` instant (`ProjectCodec.fixedTime` by default). Reading and writing give `Either[ZipArchiveError, …]`. Encrypted entries, symlinks, split archives and
  other compression are rejected; limits are 16 MiB per file, 64 MiB in total and 4,096 entries. Nothing is extracted
  to disk.

## Writing a project

`ProgrammingStateConverter.toRaw(program, format, humanLanguage)` writes a `ProgrammingState` as Layer 0; `toBytes`
packs it with `writeProject` (step `write-project-bytes`; a `ProjectError` fails with a localized message). A single file
of the state's own kind holds it as written. Otherwise
[`ProjectLayout`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/ProjectLayout.scala) runs one
[`LanguageWriter`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/LanguageWriter.scala) per kind
(`JavaWriter`, `JavaStatementsWriter`, `PythonWriter`, `SnapWriter`); each writes the program as parts (one per class,
keyed by canonical name, plus the global code) and composes any selection into one module with its imports:

| Format | Modules |
| --- | --- |
| `SingleFile` | `main.<ext>`, the whole program; a plain file drops libraries with a warning |
| `Archive`, `OneModulePerClass` | `<Class>.<ext>` per class (in its override's format), the global code (`Main.java`, `main.jsh`, `main.py`), the unused code |
| `Archive`, `OneModulePerPart` | `classes.<ext>` per class format, the global code, the unused code |
| `BlueJ` | `<Class>.java` per class as written (`TextBasedProgramModule.atomarModules`), without `package`; then each required library's class (e.g. `Turtle`) unless the program defines it |

File names are unique ignoring case (`_2`, `_3`, …). The [writing patterns](programming-conversions.md#writing-patterns)
report what each language changes. Writing fails when a Snap project would share the program with other kinds, or when
the writers of a mixed layout disagree on the classes.

**Unused code** (detached scripts, the `unused_code` functions) stays in a single file's text; archives write it apart
as the last module (`LanguageWriter.writeWithUnusedCodeApart`) in the format the layout's `unusedCode` names
(`UnusedCode.java`, `UnusedCode.jsh`, `unused_code.py`; none leaves it out with a warning). Reading recognizes the
reserved name (`ModuleId.holdsUnusedCode`) and places its functions before the start, so an archive reads back as its
single file does (`UnusedCodeLayoutSpec`).

Each writer writes the Normalized form: no normalizing pattern rewrites anything it writes (`WritingRoundTripLawSpec`).

### Java statements (`.jsh`)

Loose Java code in JShell's syntax: static fields and methods outside a class are module code, a `main` among them is
the start, other statements are the body of the entry function `main`. `JavaStatementsWriter` writes `Main`'s members
outside a class, then `main`'s body, so it runs in JShell and reads back as the `.java` does:

```java
static int count = 0;

static int twice(int x) {
    count = count + 1;
    return 2 * x;
}

int y = twice(3);
System.out.println(y + count);
```

`JShellExecutionSpec` checks the output against JShell. A `.jsh` keeps module comments, which `.java` drops; a program
started by a class's static `main` is written as that class, which JShell does not start; libraries (`Turtle`) are not
defined in a plain JShell. Converting a `.jsh` keeps it as written ([states](programming-conversions.md#states-and-what-converts-to-them)).

## Downloads and imports

The editor's download ([`ProjectDownload`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectDownload.scala))
saves [`ProgramDownload.file`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgramDownload.scala), the program as the
plain language runs it, named `InfoUtil.downloadName` (time, then subject). The language's profile says the format
(`LanguageProfile.download`): `BlueJ(title)` for Java, a single `.py` for Python or a `PythonFolder` where it needs a
library's file, `.ino`, Snap `.xml`.

- **In its own language** the program is normalized, as the editor's Normalize does it; running never normalizes. Several
  modules are written as one program (`mergeModules`), since they use each other's names and only read together. The lines this leaves out of each module
  are named as for one. A program
  with a syntax error (`ProgrammingStateConverter.unreadable`) is not saved. Valid code that has no shared form is saved as
  typed, and a Snap project as it is.
- **Into another language** it is converted as a language switch converts it (`convertToLanguage`), so a download fails
  where the switch is blocked, for the same reason.
- **The button says beforehand** what changes (`ProgramDownload.consequence`), with the sign and tooltip of a language
  tab ([controls and layout](../lookandfeel/controls-and-layout.md)).
- **A reference sketch** of a workbook is downloaded the same way. Its text is stored normalized, so that the download is
  what its author wrote (`PlantWorkshopStagesSpec`); its comments are line comments, which normalizing keeps.

 Eva commits the editor's drafts first, as a switch does; while drafts stay behind it saves nothing, as the file
would not hold what the editor shows. Why nothing was saved stands in Eva's
[notices row](../lookandfeel/messages.md#notices-row-after-an-action) and, in an exercise's Code row, beside the buttons
(`ProjectDownloadSpec`, `EvaEditorSpec`).

The Import dialog ([`ProjectImportDialog`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectImportDialog.scala))
has a file and a code area; the last one used is previewed and imported. The logic is
[`ProgramImport`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgramImport.scala) (`ProgramImportSpec`),
on the public converter API only:

- **Reading:** a file through `readProject` (`forFileName`; a ZIP or `.tar.gz`/`.tgz` ([`TarGzArchive`](../../modules/core/shared/src/main/scala/it/evadid/core/util/io/zip/TarGzArchive.scala),
  told apart by its first bytes) as `BlueJ`, which also takes an archive with its manifest at the root), pasted code through `readText`, then [`convert`](programming-conversions.md#states-and-what-converts-to-them).
- **Detection** (`ProgramImport.detect`): XML holding a Snap project is Snap; otherwise whichever of Java and Python
  leaves fewer unreadable spans; ties go to the answer's language, then Java. The user can override it.
- **Libraries:** only those of the exercise's starting answer (`EvaEditorEnvironment.startingAnswer`); others the
  program holds or calls (`ConvertedState.added`, `missing`) are listed as not provided, never added.
- **Preview and import** (debounced, in a Future): `ProgramImport.Plan` holds the languages, `unsupportedParts`, the
  libraries not provided and the conversion to the answer's language, shown by `EvaStateDialogs.report`. A failed
  conversion disables Import; Import writes the converted state as a MAJOR change, like a language switch.
