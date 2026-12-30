# Compression workbook: two implementations

The catalogue offers only the native workbook at `homepage/workbook/compression/`. The standalone workbook at
`resources/programs/20260907Datenkompression/` stays in the repository, unlinked, until the migration is complete.
The standalone files, scripts and materials stay as they were published. Lesson content and its corrections of the
source: [compression lesson content](../../lookandfeel/workbooks/compression.md).

## Structure and state

The native edition rebuilds the seven source chapters with the shared workbook application, language maps and
interaction history: written questions, capacity calculators, text/image experiments and file simulations; materials
stay downloadable from their original paths. Models, algorithms and the interaction live in
[`interactions/compression`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/compression), browser
controls (and browser image APIs) in
[`editor/compression`](../../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/compression); the factory
supplies text and scenarios, editors never read workbook content.

Written answers render inline, experiments in the fullscreen dialog. Accepted values survive navigation and reload,
invalid numeric drafts stay local, playback stops on unmount and the slideshow position derives from the history. The
workbook ID is `CompressionWorkbook`.

## Maintenance and validation

The native content (`CompressionSourceContent`, `CompressionSourceData`) and its language maps are maintained by hand;
their keys keep the original edition's dotted paths (`CreateCompressionWorkbook.sourceKey`). Within a task, texts that
follow each other form one HTML entry (paragraphs, quotes, lists); untitled openers and bridges join the task they lead
into, and technical terms are `<abbr title="…">`. `generate-compression-slides.mjs` renders the
six static illustrations offline with the original canvas functions; the native client loads no original widget script
or iframe. `generate-compression-parity.mjs` creates fixtures from the original storage operations, which the shared
JVM/JS tests compare against. Content and layout changes are reviewed against the retained sources.

```sh
node tools/dev/generate-compression-parity.mjs
node tools/dev/generate-compression-slides.mjs
sbt 'coreJVM/testOnly *CompressionExperimentSpec'
sbt 'coreJVM/testOnly *WorkbookDefinitionsSpec'
npm run test:static
```
