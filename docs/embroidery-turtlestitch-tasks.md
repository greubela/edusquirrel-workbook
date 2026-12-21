# Embroidery workbooks without TurtleStitch tasks before the end (design)

Status: **design, waiting for approval.** Decisions are marked **(E?)** and listed at the end.

Andre (21.12.2026): every "recreate shape" task uses the programming exercise with a turtle target
(`ProgrammingExercise.recreateTurtleShape`: program card and "Output vs. Expected", no image); every "explore program"
task becomes a find-line exercise ([find-line](find-line-exercise.md)); stitch blocks (running, cross, zigzag, tatami
stitch) leave the tasks, as stitching only comes in the last part of the workbook.

## Today

Both editions still have TurtleStitch tasks: download a project (`ProgrammingExercise.exploreProject`, read-only, XML in
`resources/workbookresources/embroidery/existingProjects/`) or upload one against a raster target
(`TurtleStitchRecreateShapeInteractionLegacy`, PNG in `desiredShapes/`).

| Workbook | Place | Task | Stitch blocks | Questions after it |
| --- | --- | --- | --- | --- |
| embroidery | 4.1 | explore `parameter_error` (10 squares via counting loop and block `Quadrat`; turns 80°, ignores its parameter) | tatami | how it counts; describe the error; **fix it** (checklist); **what the green part does**; why counting helps |
| embroidery | 4.2 | upload `houses_larger`, `circles_larger` | – | – |
| embroidery | 7 | upload the masterpiece (target `empty`) | any | – |
| preview | 1.1 | explore `simple_forward` (forward 100) | – | guess, check; **stitches and space**; **run again** |
| preview | 1.2 | explore `reset_forward` | running | what differs; **change running stitch**; **replace with cross stitch** |
| preview | 1.3 | explore `updown_forward` (pen up/down, go to) | running, zigzag | pen up/down; **change the go-to numbers** |
| preview | 2.1 | explore `simple_repeat` (repeat 2: forward 100, turn 120) | tatami | describe; **change to 3**, **to 6**; what repeat does |
| preview | 2.2 | explore `complex_repeat` (2 squares side by side) | tatami | **change outer/inner numbers** |
| preview | 4.1 | as embroidery 4.1 | tatami | as embroidery 4.1 |

Bold questions need a stitch or an edited, rerun program.

## Design

- **Explore → find-line.** Each explored program becomes a `FindLineProgrammingExercise` in plain turtle commands
  (written with the workbook's `pythonTurtle` helper, shown in the workbook's language), with its drawing and one
  highlighted line (E4). "Download and run it in TurtleStitch" (`analyzeProgramTask`) becomes "Look at the program and
  its drawing". Questions about stitches are removed (E2).
- **Change-and-describe questions (E1).** A find-line program is read-only. The questions that change a number and
  describe the result get one free programming exercise after the find-line task, starting from the same program, whose
  drawing shows the change at once (no grading). The questions stay below it.
- **Fix the error (E3).** Embroidery 4.1 and preview 4.1: "Fix the error" becomes a recreate-shape exercise that starts
  from the faulty program; its target is the intended drawing (10 squares, each `Quadrat` using its length).
- **Recreate shapes.** `houses_larger` and `circles_larger` become `recreateTurtleShape` exercises with targets written
  as turtle programs that draw what the images show (4 houses growing; nested circles growing), checked for a loop
  (`ProgramStructureRequirement.UsesLoop`) and a defined block (`DefinesFunction`).
- **Masterpiece (E5).** The final upload stays a TurtleStitch upload, stitches included: it is the stitching part.
  It has no target, so the line shows the program card and only the uploaded drawing (no "Output vs. Expected").
  The element loses its image field.
- **Clean-up.** `exploreProject` with its read-only rendering, the XML projects and PNG targets that nothing uses any
  more, and the language keys of removed questions go.

Answers saved for the replaced tasks are dropped (no legacy data; the new exercises have new ids).

## Open decisions

- **(E1)** Change-and-describe questions: a free exercise with the program after the find-line task (recommended), or
  drop these questions.
- **(E2)** Stitch questions (preview 1.1 "stitches and space", 1.2 running/cross stitch, 4.1 "green part"): drop
  (recommended), or move them to the final part.
- **(E3)** "Fix the error": recreate-shape exercise from the faulty program (recommended), or drop it.
- **(E4)** Highlighted lines: I pick one line per program that draws a visible, distinct part (for example the turn
  in a repeat), and list them in the pull request.
- **(E5)** Masterpiece: TurtleStitch upload with only the drawing (recommended), or also a free programming exercise
  in Eva.
