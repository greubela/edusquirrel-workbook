# Shape of the day: open work

Current state: [shape of the day](../../architecture/workbooks/shape-of-the-day.md).

- **Exercise registry on the server.** Exercises and workbook definitions should come from the server's database
  instead of code: a registry of exercises by id and the schedule of days. Needs its own design (storage, editing by
  teachers, caching in the client); only `ShapeOfTheDay` and `WorkbookRegister` change for it.
- **Line width on cards.** Cards of an exercise selection draw every line 1px wide (3px before), since dense drawings
  were black areas. Simple drawings such as the pentagram look thin now; a width that suits both may be worth another
  look.
- **Days after 2027.** The schedule gives each day of 2027 its pattern; from 1 January 2028 the page shows the earliest
  day's. Further patterns, or repeating the year (with a rule for 29 February), come with the registry.
