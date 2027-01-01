# Shape of the day: open work

Current state: [shape of the day](../../architecture/workbooks/shape-of-the-day.md).

- **Exercise registry on the server.** Exercises and workbook definitions should come from the server's database
  instead of code: a registry of exercises by id and the schedule of days. Needs its own design (storage, editing by
  teachers, caching in the client); only `ShapeOfTheDay` and `WorkbookRegister` change for it.
- **Days after 2027.** The schedule gives each day of 2027 its pattern; from 1 January 2028 the page shows the earliest
  day's. Further patterns, or repeating the year (with a rule for 29 February), come with the registry.
- **Sample solutions read when needed.** A workbook reads every sample solution (`ShapeTarget.SampleSolution`) when it is
  built, which takes seconds for a year's patterns; the gallery still waits for it, and the single exercise avoids it with
  `WorkbookFactory.createWorkbookFor`. Reading a solution only when its target is drawn or compared with would help every
  workbook with sample solutions and make that method unnecessary. It changes `ShapeTarget`, the graders and their saved
  format, so it needs its own design.
