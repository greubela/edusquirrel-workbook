# Shape of the day

`homepage/shapeOfTheDay/` (`SiteRoute.ShapeOfTheDay`) hands out one turtle pattern to recreate per day. It shows
nothing of its own: `ShapeOfTheDayStartup` asks `ShapeOfTheDay.addressFor` for the day and replaces its address with the
Eva page of that day's exercise, `homepage/editor/eva/?workbook=shape-of-the-day&exercise=<element id>`
([`SingleExercise`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)).
From there on the exercise behaves like any single exercise of a workbook: task, target, hints and checks, its answer
kept under the hidden workbook `ShapeOfTheDay` like a workbook answer.
Both start pages link it: the static `homepage/index.html` with a card, and the catalogue (`homepage/workbook/`) with
an entry of `DigitalWorkbookCatalog.tools` (section "Werkzeuge und Sonstiges").

## Rules

All in [`ShapeOfTheDay`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/ShapeOfTheDay.scala):

- **Schedule.** `schedule: SortedMap[LocalDate, ElementId]` gives each day its exercise; the ids resolve in
  `exercises: Set[ProgrammingExercise]`. A day is a calendar date, not an `Instant`: today is the viewer's date
  (`LocalZone.today`, the browser's own zone, so no time zone database is bundled).
- **Day shown.** `?day=2027-01-05` (ISO) asks for a day. A missing or unreadable day, or one after today, gives today;
  a day without exercise gives the schedule's earliest day, the same for everyone and cheap to find (`dayShown`).
- **Not before its day.** The Eva page opens an exercise of the shape of the day only once a day up to today has it
  (`isDue`, asked by `SingleExercise.find` and `addressOf`). It keeps a mistyped address from showing a future pattern;
  it is no protection, as the ids are in the code.
- **Bar.** Each pattern is a section of its own, so Eva's bar reads "Muster des Tages · <pattern>"; its back link leads
  to the catalogue, as the page itself would only lead back to today's exercise.
- **Patterns.** Every pattern is recreated in any language with any turtle command; its target is the drawing of its
  Python sample solution, which hints compare with, too. All share one task text (`shapeOfTheDay/recreateTask`); titles
  are `shapeOfTheDay/<pattern>Title` (`resources/languageMaps/eva/shapeOfTheDay/`).
- **One exercise per opening.** The Eva page opens the workbook `ShapeOfTheDay` holding only the linked exercise
  (`workbookWith`): a target is the run of its solution, computed when its exercise is first built, and building all of
  them would slow the page down with every pattern. Answers are kept by element id, independent of the other sections.

Open work: [shape of the day](../../project/shape-of-the-day/open-work.md).

## Verification

`ShapeOfTheDaySpec` (every day resolves, every solution completes, the rule for the day shown), `SingleExerciseSpec`
(addresses, and no exercise before its day) and `SiteRouteSpec` (the route):

```sh
sbt 'coreJVM/testOnly *ShapeOfTheDaySpec *SingleExerciseSpec *SiteRouteSpec'
```
