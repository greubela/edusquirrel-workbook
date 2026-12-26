# Deferred previews

Showing a section must not draw all its previews in one go: a section can hold dozens of turtle boards (29 in the
embroidery workbook's section 2), each building a JSXGraph board, and drawing them in the mount's transaction blocks
the page for seconds and forces a layout per board.

## One scheduler

[`PreviewTurns`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PreviewTurns.scala) (client,
`webElements/basic`) hands out turns: one preview draws per browser task, nearest to the visible area first. Turtle
boards (`TurtleJsxGraphRenderer`) and Snap images (`SnapCodeEditorImpl.readyToPreview`) take their turns from it; there
is no second way to draw a preview later.

- **Near the view first.** A preview asks with `PreviewTurns.turnFor(element, owner)`. One shared
  `IntersectionObserver` (margin of one viewport height) reports when it comes near the visible area, together with its
  size; the board uses that size instead of `clientWidth`, so no draw forces a layout.
- **The rest in idle time.** Previews far below draw afterwards in idle turns (`requestIdleCallback`), so the page ends
  complete for printing, the browser's find and screenshots.
- **Unmounting** cancels a turn that has not run; a late result is discarded.
- **No movement.** Until drawn, a preview keeps the size it will have (boards from their frame, Snap its
  `reservedHeight`), shows only its frame and stays `aria-busy`.
- **A section shown again draws anew**: keeping sections mounted would retain hidden editors, which the editor
  architecture rules out. Snap images come from `SnapPreviewRenderer`'s cache.

A changed scene replaces the board (`render(scenes)`); the new board takes the next turn.

## Open

- CodeMirror previews still build their editor in the mount's transaction. They show an editable text area until
  CodeMirror is ready, so they never look empty; moving them to `PreviewTurns` is the next step.
