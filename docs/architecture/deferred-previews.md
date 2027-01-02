# Deferred previews

Showing a section must not draw all its previews in one go: a section can hold dozens of turtle drawings (29 in the
embroidery workbook's section 2) and Snap images, and drawing them in the mount's transaction blocks the page for
seconds and forces a layout per preview.

## One scheduler

[`PreviewTurns`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PreviewTurns.scala) (client,
`webElements/basic`) hands out turns: one preview draws per browser task, those in sight first. Turtle drawings
(`TurtleJsxGraphRenderer`), Snap images (`SnapCodeEditorImpl.readyToPreview`) and shown code (`CodeMirrorEditor` with
`Content.Shown`, once CodeMirror is loaded) take their turns from it; there is no second way to draw a preview later.
Edited code never waits for a turn.

- **Near the view first.** A preview asks with `PreviewTurns.turnFor(element, owner)`. One shared
  `IntersectionObserver` (margin of one viewport height) reports when it comes near the visible area, together with its
  size; a drawing's image uses that size instead of `clientWidth`, so no draw forces a layout.
- **Behind a dialog is out of sight.** While a dialog is open, the page behind it counts as out of sight: switching
  the language in the editor dialog redraws the page's code previews, which then wait for idle time instead of
  blocking the dialog.
- **The rest in idle time.** Previews out of sight draw afterwards in idle turns (`requestIdleCallback`), so the page
  ends complete for printing, the browser's find and screenshots.
- **Improvements in sight, in idle time.** Work that improves a preview already drawn takes
  `PreviewTurns.idleTurnFor(element, owner)`: one per idle turn, only while the preview is in sight. Out of sight it
  waits; nothing is scheduled for it until it comes into sight or a dialog closes.
- **Cards of an exercise selection only in sight.** A card (`HtmlExerciseSelectionRenderer`) takes an idle turn in sight
  before it makes its preview at all, as that runs a sample solution on the page's one shared worker: runs for a whole
  gallery would hold up the cards in sight and the checks of an opened exercise. Cards never scrolled to stay empty, also
  in print.
- **Unmounting** cancels a turn that has not run; a late result is discarded.
- **No movement.** Until drawn, a preview keeps the size it will have (boards from their frame, Snap its
  `reservedHeight`), shows only its frame and stays `aria-busy`.
- **A section shown again draws anew**: keeping sections mounted would retain hidden editors, which the editor
  architecture rules out. Snap images come from `SnapPreviewRenderer`'s cache.
- **Snap images are SVG text** (`SnapBlockImage`): Snap draws its blocks itself, on a canvas context that records the
  drawing commands (`SvgRecordingContext`, core `CanvasSvg`) instead of pixels. The cache so holds data, no DOM element,
  and who shows an image does not depend on Snap. After a Snap update, check that its blocks still draw the same: the
  recorder knows the commands Snap's blocks use and leaves out images (`drawImage`).

A changed scene replaces the panel (`render(scenes)`); its image takes the next turn.

## Turtle drawings: image first, board in idle time or when turned to

A turtle drawing first shows a static SVG image of its scene
([`TurtleSceneSvg`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleSceneSvg.scala),
core; 3 to 5 ms for 1,600 lines, 27 ms for 10,000 in a development build). Its interactive JSXGraph board (zoom, pan, angles, coordinates; tens of
milliseconds each, hundreds on a school laptop) is built in idle time while the drawing is in sight (an improvement,
see above), and at once when a learner turns to the drawing: the pointer enters it, it gets focus, the wheel or a touch
reaches it, or its content frame is enlarged. Drawings far below stay images until they come into sight. The board
replaces the image in the same view, and its reset button appears with it. A new scene shows as an image again.

- **One geometry.** Image and board draw the same
  [`TurtleScene`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleScene.scala)
  with the same bounds (`displayBounds`, `fitToRatio`), layers and CSS classes; the image leaves out what the board
  shows only while explored (angle sectors, the axes' ticks and numbers, labels near the pointer).
- **Few elements.** The image draws lines of one look as one path, and a drawing inside an `inert` element (the preview
  on an [exercise selection](exercise-selection.md)'s card) never becomes a board. The browser styles every element of
  the page anew when a dialog opens over it or closes, so thousands of elements per drawing delay every editor.
- **Without JSXGraph** (it failed to load) a drawing stays an image: whole, only not explorable.
- **No image cache**: an image is written once per showing, from a scene that is kept ([program forms](program-analysis-and-execution.md#a-program-in-another-form)).
