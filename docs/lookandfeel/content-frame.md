# Content frame: showing content large

Every shown content except running text (a drawing, a program, a shape comparison, a step replay, a console, code, an
image) lies in a [`ContentFrame`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/displayRenderer/ContentFrame.scala),
wherever it is embedded: an overview card, the editor's side panel, a matching or sorting item, a choice option or a
content display. The frame is the one way to show content large; cards, lines, tabs and interactions have no enlarge
button of their own.

Contract:

- **The same node.** Enlarging lifts the frame itself above the page (a popover in the top layer) under a header with
  its name and a close button. Nothing is built twice: boards keep their zoom, pan and step and follow the new size.
  Escape, the × or a click beside it returns it.
- **One level.** A frame inside an enlarged frame shows no button. Fullscreen editors count as the page, so content in
  their side panel can still be enlarged once.
- **Items.** An item that is itself a button (a matching item) takes the frame and its button apart
  (`ContentFrame.detached`) and places the button beside it. An enlarged frame keeps clicks and pointer presses from the
  item around it and takes pointer input again. Enlarging one item leaves the others in place.
- **Programs** offer enlarging only when their preview cuts them off; they fade out at the cut.
- **Drawings** (as boards, once turned to) pan by dragging and zoom by the wheel; their reset button (in the frame's corner row, left of the enlarge
  button; outside a frame in the board's own corner) or a double click returns them to the initial view. JSXGraph's navigation bar is off.
- **Height.** In the overview, framed content is at most `--preview-max-height` (`max(160px, 30vh)`, `dimensions.css`).
- **Images** keep their aspect ratio and stand centered, at most `--preview-max-height` high; enlarged, they show whole.
  Their caption stands below them, in the frame. A slide sets `--preview-max-height` to 60vh, since its image is the
  slide's main content.

The button shows while the frame is hovered or focused, and faintly always where there is no hover. There is no hover
zoom and no enlarged copy. Cards that show a preview are built with `ElementCard.preview`, those of [derived content](../architecture/derived-content.md) with `ElementCard.derived`.
