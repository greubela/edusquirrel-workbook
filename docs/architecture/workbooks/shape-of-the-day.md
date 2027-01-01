# Shape of the day

`homepage/shapeOfTheDay/` (`SiteRoute.ShapeOfTheDay`) hands out one turtle pattern to recreate per day. It shows
nothing of its own: `ShapeOfTheDayStartup` asks `ShapeOfTheDay.addressFor` for the day and replaces its address with the
Eva page of that day's exercise, `homepage/editor/eva/?workbook=shape-of-the-day&exercise=<element id>&showsWorkbook=false`
([`SingleExercise`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)).
From there on the exercise behaves like any single exercise of a workbook: task, target, hints and checks, its answer
kept under the workbook `ShapeOfTheDay` like a workbook answer.
The catalogue (`homepage/workbook/`) links that address with an entry of `DigitalWorkbookCatalog` (kind `Demo`);
the address that always opens the day's exercise is the point, the workbook only lets it resolve.

## Rules

All in [`ShapeOfTheDay`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/ShapeOfTheDay.scala):

- **Schedule.** `schedule: SortedMap[LocalDate, ElementId]` gives each day its exercise; the ids resolve in
  the workbook ("One workbook" below). A day is a calendar date, not an `Instant`: today is the viewer's date
  (`LocalZone.today`, the browser's own zone, so no time zone database is bundled).
- **Order of the days.** `content/shapes/` holds the patterns, one file per month (`JanuaryShapes`, …) in the order of
  their days; moving a pattern in its list moves its day and all following ones. Neighbouring days differ in kind
  (polygons and stars, curves and spirals, fractals, tilings and pixel pictures), and patterns that look alike are weeks
  apart; five drawings occur twice, half a year apart.
- **Day shown.** `?day=2027-01-05` (ISO) asks for a day. A missing or unreadable day, or one after today, gives today;
  a day without exercise gives the schedule's earliest day, the same for everyone and cheap to find (`dayShown`).
- **Bar.** The bar reads "Muster des Tages · <pattern>": an exercise of a selection is named by its card
  (`SingleExercise.Found.title`). The address hides the bar's link to the
  workbook, which offers the days to come as well; a single exercise shows that link unless its address says so.
- **Patterns.** Every pattern is recreated in any language with any turtle command; its target is the drawing of its
  Python sample solution (each a complete program of its own, `ShapeExercise`), which hints compare with, too.
  All share one task text (`shapeOfTheDay/recreateTask`); titles
  are `shapeOfTheDay/<titleName>Title` (`resources/languageMaps/eva/shapeOfTheDay/`). Patterns of one kind share a
  template and differ in their measure ("Star polygon 15" has 15 corners, "Hilbert curve 4" depth 4; a second one,
  "Star polygon 11/3", only where the first is not enough or the kind is named by two). `ShapeExercise.measured` writes it
  into title and program from one value.
- **One workbook.** `ShapeOfTheDay` is the factory of one workbook holding every pattern: a short text and one optional
  selection ("0 of n", [exercise selection](../exercise-selection.md)). It is not in the catalogue, but in
  `WorkbookRegister` like every workbook with a page, so that the exercises' addresses resolve like any workbook's
  (`homepage/workbook/shape-of-the-day/` shows the gallery). Every pattern can be opened there or by its address on any
  day: the ids are in the code anyway, and hiding later days would need a workbook that changes with the date.
  The solutions are kept as text, as reading a year's takes seconds: each is read and run when its card is in sight
  ([deferred previews](../deferred-previews.md)) or its exercise opens, not when the workbook is built.

Open work: [shape of the day](../../project/shape-of-the-day/open-work.md).

## Verification

`ShapeOfTheDaySpec` (the workbook holds every day's exercise, a solution of every program structure completes, the rule for the day shown),
`SingleExerciseSpec` (addresses, and the bar's title of a card) and `SiteRouteSpec` (the route):

```sh
sbt 'coreJVM/testOnly *ShapeOfTheDaySpec *SingleExerciseSpec *SiteRouteSpec'
```
