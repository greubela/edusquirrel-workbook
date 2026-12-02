# Programming project formats (Layer 0)

[`ProgrammingStateConverter`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgrammingStateConverter.scala)
owns `readText`, asynchronous `readProject` and synchronous `writeProject`. Reading returns
`Future[Either[ProjectError, RawProgram]]`; malformed input does not fail the Future.
No method parses, translates, guesses roles or splits source. Conversion layers and editor-state migration are separate work.

The public models are in [`vm/conversion/project`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/project).
`RawProgram` is an ordered collection of `RawModule`s plus program dependencies. Each module has a relative `ModuleId`,
its `ModuleFormat`, exact text and `ModuleMeta` (variable places/types, function signatures and visibility).
Merge drops exact duplicates and rejects a conflicting identity, including conflicting metadata or formats.

| Grammar entry point | Source | Annotated |
| --- | --- | --- |
| Java compilation unit | `.java` | `.evajava` |
| Java statements | `.jsh` | `.evajsh` |
| Python module | `.py` | `.evapy` |
| Snap project | `.xml` | `.evasnap` |

`ProgrammingProjectFormat.forFileName` recognizes these and `.zip`. A single-file read derives `main.<source extension>`
as its identity; archive paths are module identities. Filename detection is case-insensitive, identities are case-sensitive.
Class overrides in `ArchiveLayout` use canonical `BeEntityName` keys. Layout is an instruction to the future language
writer: the storage codec packs the modules it receives, without rearranging them or applying role-based omissions.

Annotated files use the `edusquirrel-module` JSON envelope (version 1): kind, text, metadata and dependencies.
Archives contain a `project.json` manifest with the `edusquirrel-project` schema (version 1), ordered module paths,
formats and metadata, plus program dependencies. The manifest is authoritative even when an entry's extension differs.
Without a manifest, entries are classified by extension; unknown files are rejected rather than silently discarded.
Annotated entries in a manifested archive must agree with its metadata; dependencies live in the manifest only.
Persisted names and the manifest layout are pinned by `ProjectModelSpec`; no earlier schemas are read.

Source bytes are strict UTF-8 and retain BOMs, whitespace and line endings, including unfinished code. Annotated JSON
and ZIP containers are written canonically: source text and data are lossless, original JSON layout, ZIP timestamps,
comments and compression choices are not retained. A plain single file cannot carry separate metadata or dependencies;
writing it with either is rejected. Use an annotated file or archive to retain them.

ZIP reads support stored and DEFLATE entries, UTF-8 names and data descriptors. JVM reads use the standard inflater;
JavaScript reads use native `DecompressionStream("deflate-raw")`, hence asynchronous reads and no new compression
dependency. A runtime without that API can still read plain/stored files, and receives a clear error for compressed ZIPs.
Writes reuse `ZipArchive` and store entries uncompressed. The codec checks paths, duplicate names, sizes and checksums;
it rejects encrypted entries, symlinks, split archives and unsupported compression. Limits are 16 MiB per file,
64 MiB total/input and 4,096 ZIP entries including the manifest. No files are extracted to disk.
