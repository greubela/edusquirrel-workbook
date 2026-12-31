# Robot workbook

Technical design: [robot workbook](../../architecture/workbooks/robot.md).

- **Audience and order.** Lower secondary beginners; the chapters follow Robot Karol Online's built-in quests:
  commands in order, counting loops, conditional loops. Snap is the default language.
- **A task.** Each quest is a box with the task text and one programming exercise. Beside the editor stand the start
  and target of the first world; the line replays the answer's run in that world step by step. Each further world is a
  test with its own replay.
- **The world.** Isometric: grey floor tiles, red bricks stacked as cubes, yellow marks on top of a field's stack, grey
  cubes, the robot as a blue block with a light arrow on top pointing where it looks. A replay whose last world matches
  the target gets the green frame of a correct result.
- **Texts.** The workbook's own short task texts (language map `robotWorkbook`), naming the commands in the reader's
  language; the overview credits Robot Karol Online and its licence.
