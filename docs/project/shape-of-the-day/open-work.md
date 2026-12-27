# Shape of the day: open work

Current state: [shape of the day](../../architecture/workbooks/shape-of-the-day.md).

- **Exercise registry on the server.** Exercises and workbook definitions should come from the server's database
  instead of code: a registry of exercises by id and the schedule of days. Needs its own design (storage, editing by
  teachers, caching in the client); only `ShapeOfTheDay` and `SingleExercise.find` change for it.
- **Patterns after 20 January 2027.** The schedule holds the start set of 20 patterns of the idea collection
  (pentagram to Hilbert curve) for 1–20 January 2027. Further days come with the registry; consecutive days should
  come from different pattern families, as variants of one family look alike.
- **Placeholders.** The polygons of 27–31 December 2026 only serve to try the page; remove them once the start set has
  begun. The earliest day then moves to 1 January 2027 without other changes.
- **Element ids.** Switch the schedule's values to `ElementId` once that type is in `main`.
