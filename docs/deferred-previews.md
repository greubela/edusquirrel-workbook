# Deferred previews (design)

**Status: design, approved (D1–D3 decided below); turtle boards and Snap images implemented, CodeMirror previews open (D2).** Showing a section mounts all its previews at once. Each turtle board
(`TurtleJsxGraphRenderer`) builds its JSXGraph board in the mount's Laminar transaction, and each CodeMirror preview
builds its editor there too. Only Snap images already wait for a turn of their own (`SnapMorphicSession.readyToPreview`:
one image per browser task, one after another). In the embroidery workbook, section 2 holds 29 boards, so showing it
blocks the page for about 3 s (optimized build). Most of those boards lie far below the visible part. Each board also
reads `clientWidth`/`clientHeight` after the previous one added its SVG, which forces a layout every time.

## Design

**One scheduler for drawing previews.** [`PreviewTurns`](../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PreviewTurns.scala) (client, `webElements/basic`) hands out turns: one preview draws
per browser task, nearest to the visible area first. Snap's `previewTurn` chain moves into it, and turtle boards and
CodeMirror previews take their turns from it too. So there is one way to draw a preview later, not one per editor.

**Drawn when near the view.** A preview asks for its turn with `PreviewTurns.turnFor(element, owner)`; Snap previews through `SnapCodeEditorImpl.readyToPreview`. One
shared `IntersectionObserver` (margin of one viewport height) reports when the preview comes near the visible area,
and reports its size with that. The board uses that size instead of `clientWidth`, so no draw forces a layout. Unmounting
cancels a turn that has not run yet. A late result is already discarded today ("mounted editors own cleanup").

**No movement meanwhile.** Until it is drawn, a preview keeps the size it will have: boards have a fixed size from
their frame, and Snap keeps `reservedHeight` as it does today. It shows nothing but its frame and stays `aria-busy`.
Nothing moves when it is drawn (AGENTS.md, hover and layout rules).

**What stays.** The board's own drawing (`draw`, the suspended update) and Snap's renderer are unchanged. A changed
scene still replaces the board (`render(scenes)`); the new board takes the next turn, one browser task later when it
is in view.

## Decisions

- **D1, previews far below:** (a) draw them only when they come near the view, or (b) also draw them in idle turns
  after the visible ones, so that the page is complete for printing, the browser's find and screenshots. Recommended:
  (b). It keeps the first image fast and still ends with every preview drawn. **Decided: (b)**, in idle time
  (`requestIdleCallback`).
- **D2, CodeMirror previews:** include them now or in a second step. They already show an editable text area until
  CodeMirror is ready, so they never look empty. Recommended: second step, after measuring boards and Snap.
  **Decided: second step.**
- **D3, a section shown again:** keep drawing everything anew (Snap images now come from `SnapPreviewRenderer`'s
  cache, and boards cost about 70 ms each) or keep the last sections mounted. Recommended: draw anew, since keeping
  hidden editors is against the editor architecture ("no retained hidden editors"). **Decided: draw anew**, the
  simpler structure.

## Expected effect

Embroidery section 2: the first image after about the cost of the 3–5 visible boards (some 0.3–0.5 s) instead of
about 3 s. The rest follows in turns that never block for more than one board.
