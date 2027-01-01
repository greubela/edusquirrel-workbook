# Embroidery workbook: tasks and stitching

The workbook `embroidery` teaches turtle programming towards an embroidered design. A photo of an embroidered bag
beside its TurtleStitch program, after the workshop goal in the introduction, shows what the result can look like.
Its construction and drawing comparison are in the [embroidery architecture](../../architecture/workbooks/embroidery.md).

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
- The masterpiece is designed in the workbook's editor (`ProgrammingExercise.free`) without a target pattern; the
  learner downloads the drawing for the embroidery machine as a DST file and checks scale, colour and
  stitch spacing with a supervisor.

## Conditionals and recursion

Before the stitching chapter, chapter 5 adds modulo and conditional patterns and chapter 6 recursion: a function that
calls itself (6.1, a spiral to predict, as the Koch curve's picture and program belong to the next exercises), the Koch
curve and its snowflake (6.2, 6.3) and a branching star (6.4). The targets of the workbook's own patterns are turtle
geometry (`EmbroideryTargets`). Supplied examples and learner exercises have distinct initial states.

The Koch curve and the snowflake are the exercises of the Monks workbook, built once for both
([shared exercises](../../architecture/workbook-catalog-and-language-cache.md#exercises-shared-between-workbooks)): a
table of segments per depth, then one program with `koch(laenge, tiefe)`, whose tests call it with other lengths and
depths. One program per depth would only repeat the same program with another number.

## Limits

Drawing comparison does not prove algorithm choice, command-limit compliance, physical stitch spacing or machine
suitability. A drawing downloads as an embroidery file with filled lines
([download](../turtle-drawings.md#download)); choosing stitches needs TurtleStitch, and a supervisor reviews the final workshop
design before it is sewn.
