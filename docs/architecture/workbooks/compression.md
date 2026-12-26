# Compression workbook: two implementations

The catalogue offers the native workbook at `homepage/workbook/compression/` and
retains the standalone workbook at `resources/programs/20260907Datenkompression/`.
The standalone files, scripts and materials are unchanged.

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

## Accuracy notes

The original lesson text is retained. Explicit notes correct these source issues:

- Base64 is encoding, not encryption. The original strings remain visible with
  that correction, including in the optional encryption chapter.
- Variable blocks and averaging illustrate information loss. Actual JPEG uses
  fixed 8×8 transforms and quantization. Block and file-size estimates are teaching
  models, not JPEG encoding or measured file sizes. Face/eye challenges use the
  original parameter thresholds; learners must assess actual visibility.
- ZIP usually compresses entries independently. Shared dictionaries across files
  are available in solid 7z/RAR modes.
- The storage scenarios use 16×1024³ bytes, correctly labeled **16 GiB**, and the
  exact source compression factors with 48 MiB archive overhead. These are authored
  assumptions, not measured compression rates. Format conversion can discard
  formatting, image layers or working information.
- Video/photo calculators consistently use decimal MB. The standalone calculators
  mix binary and decimal assumptions for a “2 GB” card.
- The supplied `Screenshot.jpg` actually contains PNG data, also in the original
  embedded widget data. This is stated in the native screenshot experiment; its
  projected size is a teaching estimate, not a generated JPEG.
- The inspector's 13,460-byte DOCX is the original illustrative assumption, not the
  measured size of the supplied material DOCX. The TXT size is measured as UTF-8.
- RLE includes multi-digit counts and Unicode byte costs. The prose source's
  simplified “two characters per tuple” is not used as a general byte calculation.

## Maintenance and validation

`tools/dev/sync-compression-source.mjs` generates the native content, scenario constants, language entries (only those
the workbook reads, in their declared formats) and the embedded photo from the retained source; reviewed annotations
are in `resources/workbookresources/compression/source-corrections.json`. `generate-compression-slides.mjs` renders the
six static illustrations offline with the original canvas functions; the native client loads no original widget script
or iframe. `generate-compression-parity.mjs` creates fixtures from the original storage operations, which the shared
JVM/JS tests compare against. Content and layout changes are reviewed against the retained sources.

```sh
node tools/dev/sync-compression-source.mjs
node tools/dev/generate-compression-parity.mjs
node tools/dev/generate-compression-slides.mjs
sbt 'coreJVM/testOnly *CompressionExperimentSpec'
sbt 'coreJVM/testOnly *WorkbookDefinitionsSpec'
npm run test:static
```
