package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}
import it.evadid.workbook.session.user.User

import java.time.LocalDate
import scala.collection.immutable.SortedMap
import scala.util.Try

/** The shape of the day ([[SiteRoute.ShapeOfTheDay]]): a turtle pattern to recreate for each day of the [[schedule]].
  * The page only picks the day and goes on to the Eva page with that day's exercise ([[SingleExercise]]). Its exercises
  * live in this one workbook, which is there so that their addresses resolve like any workbook's: a short text and a
  * single optional selection of every pattern ([[ExerciseSelection]], "0 of n"). The catalogue does not list it, its
  * card leads to the day's exercise; its page ([[WorkbookRegister]]) shows every pattern, and an exercise's bar leads
  * back to it.
  *
  * Patterns and schedule are code for now (`docs/project/shape-of-the-day/`): once workbooks come from the server, it
  * keeps them and only this object changes.
  */
object ShapeOfTheDay extends WorkbookFactory {
  /** The own id of the workbook holding the exercises. */
  override val workbookId: WorkbookId = WorkbookId("ShapeOfTheDay")

  /** The workbook's page id ([[WorkbookRegister]]), also its name in an exercise's address ([[SingleExercise.Address]]). */
  final val page = "shape-of-the-day"

  /** The page's query parameter naming the day, an ISO date (`2027-01-05`). */
  val DayParameter = "day"

  private val key = LanguageMapContentId.inGroup("shapeOfTheDay")

  /** The workbook's title, also its page's ([[SiteRoute.title]]). */
  val title: LanguageMapContentId = key("title")

  private def python(code: String): ProgrammingState = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

  /** A pattern to recreate in any language with any turtle command; the drawing of the Python `solution` is the target,
    * which hints compare with, too. `name` makes its element id and, in camel case, its title's key.
    */
  private final case class Pattern(name: String, solution: String) {
    val elementId: ElementId = ElementId(s"$page-$name")

    lazy val exercise: ProgrammingExercise = ProgrammingExercise.recreateTurtleShape(elementId, python("").toSnapStructured,
      ShapeTarget.SampleSolution(python(solution)), editorConfig = ProgrammingEditorConfig(), instructionText = Some(key("recreateTask")))

    def title: LanguageMapContentId = {
      val words = name.split('-')
      key(words.head + words.tail.map(_.capitalize).mkString + "Title")
    }
  }

  private def polygon(name: String, corners: Int, length: Int): Pattern = Pattern(name,
    s"import turtle\n\n\ndef main() -> None:\n    for _ in range($corners):\n        turtle.forward($length)\n        turtle.left(${360 / corners})\n\n\nmain()\n")

  /** Placeholders for trying the page before the patterns start. */
  private val triangle = polygon("triangle", 3, 150)
  private val square = polygon("square", 4, 120)
  private val pentagon = polygon("pentagon", 5, 100)
  private val hexagon = polygon("hexagon", 6, 80)
  private val octagon = polygon("octagon", 8, 60)

  /** The start set of the pattern ideas, from a single loop to recursion. */
  private val pentagram = Pattern("pentagram",
    """|import turtle
       |
       |
       |def main() -> None:
       |    for _ in range(5):
       |        turtle.forward(200)
       |        turtle.right(144)
       |
       |
       |main()
       |""".stripMargin)
  private val hexagonRosette = Pattern("hexagon-rosette",
    """|import turtle
       |
       |
       |def polygon(corners: int, length: float) -> None:
       |    for _ in range(corners):
       |        turtle.forward(length)
       |        turtle.left(360 / corners)
       |
       |
       |def main() -> None:
       |    for _ in range(12):
       |        polygon(6, 60)
       |        turtle.left(30)
       |
       |
       |main()
       |""".stripMargin)
  private val squareSpiral = Pattern("square-spiral",
    """|import turtle
       |
       |
       |def main() -> None:
       |    length: float = 5
       |    for _ in range(60):
       |        turtle.forward(length)
       |        turtle.left(90)
       |        length = length + 5
       |
       |
       |main()
       |""".stripMargin)
  private val yinYang = Pattern("yin-yang",
    """|import turtle
       |
       |
       |def main() -> None:
       |    r: float = 120
       |    turtle.circle(r)
       |    turtle.circle(r / 2, 180)
       |    turtle.circle(-r / 2, 180)
       |    turtle.penup()
       |    turtle.setheading(0)
       |    turtle.goto(0, r / 2 - r / 8)
       |    turtle.pendown()
       |    turtle.circle(r / 8)
       |    turtle.penup()
       |    turtle.goto(0, 3 * r / 2 - r / 8)
       |    turtle.pendown()
       |    turtle.circle(r / 8)
       |
       |
       |main()
       |""".stripMargin)
  private val hexagonSpiral = Pattern("hexagon-spiral",
    """|import turtle
       |
       |
       |def polygon(corners: int, length: float) -> None:
       |    for _ in range(corners):
       |        turtle.forward(length)
       |        turtle.left(360 / corners)
       |
       |
       |def main() -> None:
       |    side: float = 200
       |    for _ in range(20):
       |        polygon(6, side)
       |        turtle.forward(side / 4)
       |        turtle.left(14)
       |        side = side * 0.9
       |
       |
       |main()
       |""".stripMargin)
  private val spirolateral = Pattern("spirolateral",
    """|import turtle
       |
       |
       |def spirolateral(segments: int, angle: float, unit: float) -> None:
       |    for length in range(1, segments + 1):
       |        turtle.forward(length * unit)
       |        turtle.right(angle)
       |
       |
       |def main() -> None:
       |    for _ in range(4):
       |        spirolateral(9, 90, 14)
       |
       |
       |main()
       |""".stripMargin)
  private val crossStitch = Pattern("cross-stitch",
    """|import turtle
       |
       |
       |def cross(x: float, y: float, size: float) -> None:
       |    turtle.penup()
       |    turtle.goto(x + 2, y + 2)
       |    turtle.pendown()
       |    turtle.goto(x + size - 2, y + size - 2)
       |    turtle.penup()
       |    turtle.goto(x + 2, y + size - 2)
       |    turtle.pendown()
       |    turtle.goto(x + size - 2, y + 2)
       |
       |
       |def main() -> None:
       |    pattern: list[str] = [
       |        "....#....",
       |        "...###...",
       |        "#########",
       |        ".#######.",
       |        "..#####..",
       |        ".###.###.",
       |        "##.....##",
       |    ]
       |    size: float = 20
       |    for row in range(len(pattern)):
       |        line: str = pattern[row]
       |        for col in range(len(line)):
       |            if line[col] == "#":
       |                cross(col * size, -row * size, size)
       |
       |
       |main()
       |""".stripMargin)
  private val mysticRose = Pattern("mystic-rose",
    """|import turtle
       |
       |
       |def main() -> None:
       |    points: int = 15
       |    side: float = 60
       |    xs: list[float] = []
       |    ys: list[float] = []
       |    turtle.penup()
       |    for _ in range(points):
       |        xs.append(turtle.xcor())
       |        ys.append(turtle.ycor())
       |        turtle.forward(side)
       |        turtle.left(360 / points)
       |    for a in range(points):
       |        for b in range(a + 1, points):
       |            turtle.penup()
       |            turtle.goto(xs[a], ys[a])
       |            turtle.pendown()
       |            turtle.goto(xs[b], ys[b])
       |
       |
       |main()
       |""".stripMargin)
  private val sunflower = Pattern("sunflower",
    """|import math
       |import turtle
       |
       |
       |def main() -> None:
       |    for i in range(1, 400):
       |        turtle.penup()
       |        turtle.home()
       |        turtle.setheading(i * 137.508)
       |        turtle.forward(7 * math.sqrt(i))
       |        turtle.pendown()
       |        turtle.circle(2 + i / 120)
       |
       |
       |main()
       |""".stripMargin)
  private val truchetTiles = Pattern("truchet-tiles",
    """|import turtle
       |
       |
       |def quarter(x: float, y: float, radius: float, heading: float) -> None:
       |    turtle.penup()
       |    turtle.goto(x, y)
       |    turtle.setheading(heading)
       |    turtle.pendown()
       |    turtle.circle(radius, 90)
       |
       |
       |def main() -> None:
       |    size: float = 40
       |    r: float = size / 2
       |    seed: int = 2026
       |    for row in range(8):
       |        for col in range(8):
       |            x: float = col * size
       |            y: float = row * size
       |            seed = (seed * 75 + 74) % 65537
       |            if seed < 32768:
       |                quarter(x + r, y, r, 90)
       |                quarter(x + r, y + size, r, 270)
       |            else:
       |                quarter(x + size, y + r, r, 180)
       |                quarter(x, y + r, r, 0)
       |
       |
       |main()
       |""".stripMargin)
  private val cubeIllusion = Pattern("cube-illusion",
    """|import turtle
       |
       |
       |def cube(x: float, y: float, size: float) -> None:
       |    turtle.penup()
       |    turtle.goto(x, y)
       |    turtle.setheading(270)
       |    turtle.forward(size)
       |    turtle.setheading(30)
       |    turtle.pendown()
       |    for _ in range(6):
       |        turtle.forward(size)
       |        turtle.left(60)
       |    for heading in [30, 150, 270]:
       |        turtle.penup()
       |        turtle.goto(x, y)
       |        turtle.setheading(heading)
       |        turtle.pendown()
       |        turtle.forward(size)
       |    for step in range(1, 5):
       |        turtle.penup()
       |        turtle.goto(x, y)
       |        turtle.setheading(150)
       |        turtle.forward(size * step / 5)
       |        turtle.setheading(270)
       |        turtle.pendown()
       |        turtle.forward(size)
       |
       |
       |def main() -> None:
       |    size: float = 30
       |    for row in range(5):
       |        for col in range(6):
       |            x: float = col * size * 1.73205
       |            if row % 2 == 1:
       |                x = x + size * 0.86603
       |            cube(x, row * size * 1.5, size)
       |
       |
       |main()
       |""".stripMargin)
  private val asanoha = Pattern("asanoha",
    """|import turtle
       |
       |
       |def line(x1: float, y1: float, x2: float, y2: float) -> None:
       |    turtle.penup()
       |    turtle.goto(x1, y1)
       |    turtle.pendown()
       |    turtle.goto(x2, y2)
       |
       |
       |def leaf(ax: float, ay: float, bx: float, by: float, cx: float, cy: float) -> None:
       |    mx: float = (ax + bx + cx) / 3
       |    my: float = (ay + by + cy) / 3
       |    line(ax, ay, bx, by)
       |    line(bx, by, cx, cy)
       |    line(cx, cy, ax, ay)
       |    line(mx, my, ax, ay)
       |    line(mx, my, bx, by)
       |    line(mx, my, cx, cy)
       |
       |
       |def main() -> None:
       |    side: float = 50
       |    height: float = side * 0.86603
       |    for row in range(6):
       |        for col in range(6):
       |            x: float = col * side
       |            if row % 2 == 1:
       |                x = x + side / 2
       |            y: float = row * height
       |            leaf(x, y, x + side, y, x + side / 2, y + height)
       |            leaf(x + side, y, x + 3 * side / 2, y + height, x + side / 2, y + height)
       |
       |
       |main()
       |""".stripMargin)
  private val opArtWaves = Pattern("op-art-waves",
    """|import turtle
       |
       |
       |def wave(y: float, radius: float, count: int) -> None:
       |    turtle.penup()
       |    turtle.goto(0, y)
       |    turtle.setheading(270)
       |    turtle.pendown()
       |    for _ in range(count):
       |        turtle.circle(radius, 180)
       |        turtle.circle(-radius, 180)
       |
       |
       |def main() -> None:
       |    y: float = 0
       |    gap: float = 14
       |    for row in range(24):
       |        wave(y, 12, 6)
       |        if row < 12:
       |            gap = gap - 1
       |        else:
       |            gap = gap + 1
       |        y = y + gap
       |
       |
       |main()
       |""".stripMargin)
  private val maurerRose = Pattern("maurer-rose",
    """|import math
       |import turtle
       |
       |
       |def sine(degrees: float) -> float:
       |    x: float = (degrees % 360) * math.pi / 180
       |    if x > math.pi:
       |        x = x - 2 * math.pi
       |    term: float = x
       |    total: float = x
       |    for k in range(1, 12):
       |        term = -term * x * x / ((2 * k) * (2 * k + 1))
       |        total = total + term
       |    return total
       |
       |
       |def main() -> None:
       |    n: int = 2
       |    d: int = 39
       |    turtle.penup()
       |    for k in range(361):
       |        angle: float = k * d
       |        r: float = 150 * sine(n * angle)
       |        turtle.goto(r * sine(angle + 90), r * sine(angle))
       |        turtle.pendown()
       |
       |
       |main()
       |""".stripMargin)
  private val spirograph = Pattern("spirograph",
    """|import math
       |import turtle
       |
       |
       |def sine(degrees: float) -> float:
       |    x: float = (degrees % 360) * math.pi / 180
       |    if x > math.pi:
       |        x = x - 2 * math.pi
       |    term: float = x
       |    total: float = x
       |    for k in range(1, 12):
       |        term = -term * x * x / ((2 * k) * (2 * k + 1))
       |        total = total + term
       |    return total
       |
       |
       |def main() -> None:
       |    big: float = 120
       |    small: float = 45
       |    pen: float = 55
       |    turtle.penup()
       |    for step in range(0, 3 * 360 + 1, 3):
       |        rolled: float = (big - small) / small * step
       |        x: float = (big - small) * sine(step + 90) + pen * sine(rolled + 90)
       |        y: float = (big - small) * sine(step) - pen * sine(rolled)
       |        turtle.goto(x, y)
       |        turtle.pendown()
       |
       |
       |main()
       |""".stripMargin)
  private val pursuitCurve = Pattern("pursuit-curve",
    """|import turtle
       |
       |
       |def main() -> None:
       |    corners: int = 3
       |    side: float = 300
       |    for _ in range(40):
       |        for _ in range(corners):
       |            turtle.forward(side)
       |            turtle.left(360 / corners)
       |        turtle.forward(side * 0.08)
       |        turtle.left(4)
       |        side = side * 0.935
       |
       |
       |main()
       |""".stripMargin)
  private val kochSnowflake = Pattern("koch-snowflake",
    """|import turtle
       |
       |
       |def koch(length: float, depth: int) -> None:
       |    if depth == 0:
       |        turtle.forward(length)
       |    else:
       |        koch(length / 3, depth - 1)
       |        turtle.left(60)
       |        koch(length / 3, depth - 1)
       |        turtle.right(120)
       |        koch(length / 3, depth - 1)
       |        turtle.left(60)
       |        koch(length / 3, depth - 1)
       |
       |
       |def main() -> None:
       |    for _ in range(3):
       |        koch(300, 4)
       |        turtle.right(120)
       |
       |
       |main()
       |""".stripMargin)
  private val fractalTree = Pattern("fractal-tree",
    """|import turtle
       |
       |
       |def tree(length: float, depth: int) -> None:
       |    if depth == 0:
       |        return
       |    turtle.forward(length)
       |    turtle.left(25)
       |    tree(length * 0.72, depth - 1)
       |    turtle.right(50)
       |    tree(length * 0.72, depth - 1)
       |    turtle.left(25)
       |    turtle.penup()
       |    turtle.backward(length)
       |    turtle.pendown()
       |
       |
       |def main() -> None:
       |    turtle.left(90)
       |    tree(90, 9)
       |
       |
       |main()
       |""".stripMargin)
  private val dragonCurve = Pattern("dragon-curve",
    """|import turtle
       |
       |
       |def dragon(length: float, depth: int, turn: int) -> None:
       |    if depth == 0:
       |        turtle.forward(length)
       |    else:
       |        turtle.left(45 * turn)
       |        dragon(length / 1.41421, depth - 1, 1)
       |        turtle.right(90 * turn)
       |        dragon(length / 1.41421, depth - 1, -1)
       |        turtle.left(45 * turn)
       |
       |
       |def main() -> None:
       |    dragon(300, 10, 1)
       |
       |
       |main()
       |""".stripMargin)
  private val hilbertCurve = Pattern("hilbert-curve",
    """|import turtle
       |
       |
       |def hilbert(depth: int, angle: float, step: float) -> None:
       |    if depth == 0:
       |        return
       |    turtle.right(angle)
       |    hilbert(depth - 1, -angle, step)
       |    turtle.forward(step)
       |    turtle.left(angle)
       |    hilbert(depth - 1, angle, step)
       |    turtle.forward(step)
       |    hilbert(depth - 1, angle, step)
       |    turtle.left(angle)
       |    turtle.forward(step)
       |    hilbert(depth - 1, -angle, step)
       |    turtle.right(angle)
       |
       |
       |def main() -> None:
       |    hilbert(5, 90, 9)
       |
       |
       |main()
       |""".stripMargin)

  private val patternsByDay: SortedMap[LocalDate, Pattern] = SortedMap(
    LocalDate.of(2026, 12, 27) -> triangle,
    LocalDate.of(2026, 12, 28) -> square,
    LocalDate.of(2026, 12, 29) -> pentagon,
    LocalDate.of(2026, 12, 30) -> hexagon,
    LocalDate.of(2026, 12, 31) -> octagon,
    LocalDate.of(2027, 1, 1) -> pentagram,
    LocalDate.of(2027, 1, 2) -> hexagonRosette,
    LocalDate.of(2027, 1, 3) -> squareSpiral,
    LocalDate.of(2027, 1, 4) -> yinYang,
    LocalDate.of(2027, 1, 5) -> hexagonSpiral,
    LocalDate.of(2027, 1, 6) -> spirolateral,
    LocalDate.of(2027, 1, 7) -> crossStitch,
    LocalDate.of(2027, 1, 8) -> mysticRose,
    LocalDate.of(2027, 1, 9) -> sunflower,
    LocalDate.of(2027, 1, 10) -> truchetTiles,
    LocalDate.of(2027, 1, 11) -> cubeIllusion,
    LocalDate.of(2027, 1, 12) -> asanoha,
    LocalDate.of(2027, 1, 13) -> opArtWaves,
    LocalDate.of(2027, 1, 14) -> maurerRose,
    LocalDate.of(2027, 1, 15) -> spirograph,
    LocalDate.of(2027, 1, 16) -> pursuitCurve,
    LocalDate.of(2027, 1, 17) -> kochSnowflake,
    LocalDate.of(2027, 1, 18) -> fractalTree,
    LocalDate.of(2027, 1, 19) -> dragonCurve,
    LocalDate.of(2027, 1, 20) -> hilbertCurve)

  private val patterns: Seq[Pattern] = patternsByDay.values.toSeq.distinct

  /** The exercise of each day, by its element id. */
  val schedule: SortedMap[LocalDate, ElementId] = patternsByDay.map((day, pattern) => day -> pattern.elementId)

  /** The day the page shows for `requested` (its [[DayParameter]], if any): that day unless it is missing, unreadable
    * or after `today`, then `today`; a day without exercise gives way to the schedule's earliest day, the same for
    * everyone. None while even that day is after `today`.
    */
  def dayShown(requested: Option[String], today: LocalDate): Option[LocalDate] = {
    val asked = requested.flatMap(text => Try(LocalDate.parse(text.trim)).toOption).filterNot(_.isAfter(today)).getOrElse(today)
    Some(asked).filter(schedule.contains).orElse(schedule.keys.headOption).filterNot(_.isAfter(today))
  }

  /** The Eva page's address of the exercise shown for `requested` ([[dayShown]]). */
  def addressFor(requested: Option[String], today: LocalDate): Option[SingleExercise.Address] =
    dayShown(requested, today).flatMap(schedule.get).map(SingleExercise.Address(SiteEditor.Eva, page, _))

  override def preloadsTurtle: Boolean = true

  override def createWorkbook: Workbook = workbook(title, List(WorkbookSection.titled(ElementId("shape-of-the-day-patterns"),
    title, List(
      ContentDisplay.text(ElementId("shape-of-the-day-intro"), key("intro")),
      ExerciseSelection(ElementId("shape-of-the-day-all-patterns"), key("allPatternsTitle"), 0,
        patterns.map(pattern => ExerciseSelection.Choice(pattern.title, pattern.exercise)))))), User.AndreGreubel)
}
