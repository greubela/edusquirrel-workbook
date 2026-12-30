# Deferred previews

Showing a section must not draw all its previews in one go: a section can hold dozens of turtle drawings (29 in the
embroidery workbook's section 2) and Snap images, and drawing them in the mount's transaction blocks the page for
seconds and forces a layout per preview.

## One scheduler

[`PreviewTurns`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PreviewTurns.scala) (client,
`webElements/basic`) hands out turns: one preview draws per browser task, nearest to the visible area first. Turtle
drawings (`TurtleJsxGraphRenderer`) and Snap images (`SnapCodeEditorImpl.readyToPreview`) take their turns from it; there
is no second way to draw a preview later.

- **Near the view first.** A preview asks with `PreviewTurns.turnFor(element, owner)`. One shared
  `IntersectionObserver` (margin of one viewport height) reports when it comes near the visible area, together with its
  size; a drawing's image uses that size instead of `clientWidth`, so no draw forces a layout.
- **The rest in idle time.** Previews far below draw afterwards in idle turns (`requestIdleCallback`), so the page ends
  complete for printing, the browser's find and screenshots.
- **Unmounting** cancels a turn that has not run; a late result is discarded.
- **No movement.** Until drawn, a preview keeps the size it will have (boards from their frame, Snap its
  `reservedHeight`), shows only its frame and stays `aria-busy`.
- **A section shown again draws anew**: keeping sections mounted would retain hidden editors, which the editor
  architecture rules out. Snap images come from `SnapPreviewRenderer`'s cache.

A changed scene replaces the panel (`render(scenes)`); its image takes the next turn.

## Turtle drawings: image first, board when turned to

A turtle drawing first shows a static SVG image of its scene
([`TurtleSceneSvg`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleSceneSvg.scala),
core; well under a millisecond per drawing). Its interactive JSXGraph board (zoom, pan, angles, coordinates; tens of
milliseconds each, hundreds on a school laptop) is built only when a learner turns to the drawing: the pointer enters
it, it gets focus, the wheel or a touch reaches it, or its content frame is enlarged. The board replaces the image in
the same view, and its reset button appears with it. A new scene shows as an image again.

- **One geometry.** Image and board draw the same
  [`TurtleScene`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleScene.scala)
  with the same bounds (`displayBounds`, `fitToRatio`), layers and CSS classes; the image leaves out what the board
  shows only while explored (angle sectors, the axes' ticks and numbers, labels near the pointer).
- **Without JSXGraph** (it failed to load) a drawing stays an image: whole, only not explorable.
- **No image cache**: writing an image costs less than caching it would save.

## Open

- CodeMirror previews still build their editor in the mount's transaction. They show an editable text area until
  CodeMirror is ready, so they never look empty; moving them to `PreviewTurns` is the next step.
