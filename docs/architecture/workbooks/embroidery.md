# Embroidery workbooks: construction and drawing comparison

The two editions, `homepage/workbook/embroidery/` (`CreateEmbroideryWorkbook`) and
`homepage/workbook/embroidery-preview/` (`CreateEmbroideryPreviewWorkbook`), are built under
`modules/core/shared/src/main/scala/it/evadid/workbook/content/`; the programs both explore are in
`EmbroideryExplorations`. Programs persist through the shared `ProgrammingState` model and use the regular Eva/Snap
editors. Tasks, stitching chapter and teaching limits: [embroidery workbooks](../../lookandfeel/workbooks/embroidery.md).

## Drawing comparison and rendering

Recreation compares drawn strokes independently of pen-up travel: moving without
drawing cannot satisfy a target. Source-image travel marks must not become
stitches. Other renderer consumers can choose to compare travel as well.
The `Segments` and `Strokes` policies compare canonical pieces
([`SegmentArrangement`](../../../modules/core/shared/src/main/scala/it/evadid/vm/execution/turtle/SegmentArrangement.scala)):
both drawings are split together at crossings, shared endpoints and collinear
overlaps, so lines split or joined differently than in the target still match.
Each target piece must be drawn once; drawing it again marks a duplicate, and
missing or unexpected parts are reported per piece
([`TurtleGradingLogic.compareLines`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleGradingLogic.scala)).
`AnyDrawing` has no target: a free design passes once it draws a line, and its exercise shows only its own drawing
(`ProgrammingExercise.freeDrawing`, the masterpiece).

Previews reuse unchanged geometry, batch graph updates and release boards on
unmount. Dense targets simplify angle annotations while retaining the drawing.
Opening/closing fullscreen should preserve the workbook's existing previews;
empty programs display a prompt instead of creating a native Snap thumbnail.
See [startup loading](../browser-startup-loading.md) for runtime readiness and
[editor architecture](../eva-editor.md) for mount ownership.

## Verification

Shared-platform tests cover executable conversions, including modulo and
recursion. Client tests cover target geometry, travel/stroke distinctions and
separate workbook identity. Browser checks exercise solved patterns, stable
previews and saved programs after reopen/reload.

```sh
sbt 'coreJVM/testOnly *TurtleProgramRoundTripSpec'
sbt 'coreJVM/testOnly *WorkbookDefinitionsSpec' 'client/testOnly *TurtleJsxGraphRendererSpec'
sbt buildClientDev buildWorkerDev
npm run test:workbooks -- embroidery-preview-workbook
```
