# Code and file conventions

Where new files go and how code is formatted. Package layering: [package structure](../architecture/package-structure.md).

## Where files go

Place new files by the [layout guide](../../README.md#repository-layout): reuse existing root, module, package and subject
directories; add a root directory only out of strong architectural or tooling necessity, stated in the guide. Temporary
material goes to ignored `tmp/work/<subject>/`, never loose in `tmp/work/` or in root scratch directories.

## Code style

Format before every commit with `tools/dev/format-scala.sh`, which formats the Scala and sbt files changed against the
base branch like IntelliJ's Reformat Code with the repository's [.editorconfig](../../.editorconfig) (pass files to format
others; the first run downloads IntelliJ into ignored `tmp/work/tooling/`). Commit the formatted files, not a separate
formatting commit.

Refer to classes and objects through imports, not fully qualified names (`Instant.parse(…)` after
`import java.time.Instant`). Keep a name qualified only where an import would clash (such as `java.util.List`) and in
`derives` clauses; one-segment library prefixes (`ujson.Obj`) stay.
