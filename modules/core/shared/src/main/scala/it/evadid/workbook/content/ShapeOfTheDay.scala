package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.shapes.*
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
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

  /** The patterns in the order of their days, from [[firstDay]] on: neighbouring days differ in kind (polygons, curves,
    * fractals, tilings), and patterns that look alike are weeks apart.
    */
  private lazy val patterns: Seq[ExerciseSelection.Choice] = Seq(JanuaryShapes.patterns, FebruaryShapes.patterns, MarchShapes.patterns,
    AprilShapes.patterns, MayShapes.patterns, JuneShapes.patterns, JulyShapes.patterns, AugustShapes.patterns,
    SeptemberShapes.patterns, OctoberShapes.patterns, NovemberShapes.patterns, DecemberShapes.patterns).flatten

  private val firstDay = LocalDate.of(2027, 1, 1)

  /** The exercise of each day, by its element id. */
  lazy val schedule: SortedMap[LocalDate, ElementId] = SortedMap.from(patterns.zipWithIndex.map((pattern, index) =>
    firstDay.plusDays(index) -> pattern.exercise.elementId))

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
    dayShown(requested, today).flatMap(schedule.get).map(SingleExercise.Address(SiteEditor.Eva, page, _, showsWorkbook = false))

  override def preloadsTurtle: Boolean = true

  override def createWorkbook: Workbook = workbook(title, List(WorkbookSection.titled(ElementId("shape-of-the-day-patterns"), title, List(
    ContentDisplay.text(ElementId("shape-of-the-day-intro"), key("intro")),
    ExerciseSelection(ElementId("shape-of-the-day-all-patterns"), key("allPatternsTitle"), 0, patterns)))), User.AndreGreubel)
}
