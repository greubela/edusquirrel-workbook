# Turtle drawings: layers, colours and hover

How every turtle drawing looks, in previews, comparisons and step replays. A drawing shows first as a static image,
then as an interactive board, built in idle time while in sight or at once when a learner turns to it
([deferred previews](../architecture/deferred-previews.md#turtle-drawings-image-first-board-in-idle-time-or-when-turned-to));
both look the same without hover. What a board shows comes from its
[derived content](../architecture/derived-content.md) view and scene.

- **Layers**, from the bottom: grid (axis ticks, while hovered), template, pen-up travel, the drawing, its deviations,
  later steps, the current step, the turtle (`TurtleScene.layer`; the current step lies above later steps
  so a later step never hides it). A view's scene decides which layers it shows.
- **Colours**, as CSS variables in one place (`--turtle-*`,
  `client-components.css`), each with a light and a dark editor variant: the template is a broad pale band; a
  comparison colours its lines by result: correct green, not in the target red, drawn twice orange, in the place of a target line but
  not in the colour it prescribes pink, and a missing line is
  a thin dashed line in the empty band. The steps draw what is done in the step navigator's colour (the accent), the
  current step and the turtle violet, later steps thin and dashed like missing lines; pen-up travel is pale and dotted.
  A drawing without a comparison or steps appears in the pen colours its program set (`TurtleScene.penColor`), in the ink
  colour before it set one; black is ink too, so that it stays visible in the dark editor. Texts the turtle wrote follow
  the same rule, also in the steps.
- **Own colours of a comparison** (`CompareShapePreview`): where the program set pen colours, a button beside the legend shows
  the drawing in them over the template, without legend, while it is hovered or focused (a tap focuses it). Then the
  colours of the results return, with the board in its initial view.
- **Given programs** generally set no pen colour: it distracts from the structure the exercise is about.
- **Legend** (`TurtleLegend`): centred below the drawing, only for layers the scene shows; two columns for a comparison,
  one for the steps.
- **Angles** come only from turn commands (`TurtleGraphic.renderAngles`): an arc's own turns and a graphic given as lines
  or SVG make none.
- **Hover**: without hover a board shows only its lines. Hovered or focused, and always in an enlarged frame, it adds the
  grid, the axes' numbers and the angles as faint sectors. Only what lies near the pointer (`NearPointerPixels`) is
  labelled: the degrees of angles and the coordinates of the nearest point, given as the axes show them (positive y
  upwards); hovering a line or sector labels its angles too.

## Download

The Code row of a programming exercise saves what the program draws (`DrawingDownload`, formats `TurtleImageFormat`),
where the line shows that drawing (`ProgrammingExercise.lineShowsDrawing`; [predict and run](predict-run.md) hides some):

- **PNG and SVG** (`TurtleSceneSvg.file`) show the drawing alone, its lines and texts in the program's pen colours, black
  before it set one, without axes, template or results; the PNG on white, the SVG on a transparent ground.
- **Line width**, alike in every file: the share of the whole drawing it has in a preview on the page
  (`TurtleScene.LineShare`); a sewn band has at least three rows, since a narrower one would not cover.
- **DST** (`EmbroideryFile`), for an embroidery machine, sews the lines in the order they were drawn, at TurtleStitch's size
  (100 steps are 2 cm) as bands filled with a tatami stitch: staggered rows 0.4 mm apart along the line, in stitches of
  about 2 mm, each row meeting itself at the corners. Jumps join separate lines. The format holds no texts and no colours, only
  the stops to change the thread.
