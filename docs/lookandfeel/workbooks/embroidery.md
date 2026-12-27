# Embroidery workbooks: tasks and stitching

Two editions teach turtle programming towards an embroidered design: `embroidery` and the separate
`embroidery-preview` edition with geometric previews (own workbook ID, language namespace and saved answers). Both
support German and English. Their construction and drawing comparison are in the
[embroidery architecture](../../architecture/workbooks/embroidery.md).

## Tasks without TurtleStitch before the end

Stitching comes only in the last part of the workbook, so the tasks before it need no TurtleStitch:

- **Recreate a shape**: every recreation task is a programming exercise with a turtle target
  (`ProgrammingExercise.recreateTurtleShape`: program card and "Output vs. Expected", no image). Targets are written as
  turtle programs that draw what the source images showed (`houses_larger`, `circles_larger`), checked for a loop
  (`ProgramStructureRequirement.UsesLoop`).
- **Explore a program**: every explored program is a [find-line exercise](../../architecture/find-line-exercise.md) in
  plain turtle commands (written with the workbook's `pythonTurtle` helper, shown in the workbook's language), with its
  drawing and one highlighted line: one line per program that draws a visible, distinct part. The task says "Look at
  the program and its drawing".
- **Change and describe**: each "change the number … and describe" question is a recreation task that starts from the
  explored program; its target is the drawing after the change. The question asking to describe the change stands
  below it.
- **Fix the error** (4.1) is a recreation task that starts from the faulty program (`parameter_error`); its target is
  the intended drawing (each `Quadrat` turning 90° and using its length).

The programs come from `EmbroideryExplorations`; the TurtleStitch projects they were taken from stay in
`resources/workbookresources/embroidery/existingProjects/` for the stitching chapter.

## Stitching chapter and masterpiece

- Everything about stitches (stitch count and space, running, cross and zigzag stitch, tatami, "the green part") is a
  chapter of its own before the masterpiece. There the programs keep their stitch blocks and stay TurtleStitch
  downloads (`exploreProject`), since only TurtleStitch shows stitches.
- The masterpiece stays a TurtleStitch upload, stitches included, as a free drawing (`ProgrammingExercise.freeDrawing`):
  it has no target, so its line shows the program card and only the drawing (no "Output vs. Expected"), and it is solved
  as soon as the turtle draws anything.

## Preview edition

The preview edition replaces raster recreation targets with inspectable turtle geometry, then adds modulo/conditional
patterns, recursive Koch/snowflake/star exercises and an open-ended design task. Supplied examples and learner
exercises have distinct initial states; repeated targets keep independent saved programs. Original custom-block
illustrations and downloadable TurtleStitch projects remain teaching resources.

## Limits

Drawing comparison does not prove algorithm choice, command-limit compliance, physical stitch spacing or machine
suitability. The final workshop design still requires TurtleStitch export and supervisor review; previews do not
produce machine files.
