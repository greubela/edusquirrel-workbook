# Robot workbook

Technical design: [robot workbook](../../architecture/workbooks/robot.md).

- **Audience and order.** Lower secondary beginners; the chapters follow Robot Karol Online's built-in quests:
  commands in order, counting loops, conditional loops. Snap is the default language.
- **A task.** Each quest is a box with the task text and one programming exercise. Beside the editor stand the start
  and target of the first world; the line shows the world the answer leaves there, with a bar below to step through the
  run. Each world, the first too, is a test with its own replay from the start.
- **The world.** Isometric: grey floor tiles, red bricks stacked as cubes, yellow marks on top of a field's stack, grey
  cubes, the robot as a blue block with a light arrow on top pointing where it looks. A test's replay whose last world
  matches the target gets the green frame of a correct result; the line has none.
- **Texts.** The workbook's own short task texts (language map `robotWorkbook`), naming the commands in the reader's
  language; the overview credits Robot Karol Online and its licence.
