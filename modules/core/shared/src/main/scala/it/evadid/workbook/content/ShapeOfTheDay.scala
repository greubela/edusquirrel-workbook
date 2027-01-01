package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.content.shapes.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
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

  private val libraries: Set[BeDependency] = Set(KnownDependencies.turtle)

  /** The solution `code` as [[ProgrammingState.fromRaw]] makes it of a program without library classes, but unread:
    * reading a whole year of solutions would delay the workbook by seconds, and each is read when its drawing is needed.
    */
  private def solution(code: String): ProgrammingState = ProgrammingStateTextBased.single(Python, code.trim, libraries)

  /** The empty program every exercise starts from. */
  private lazy val start: ProgrammingState = ProgrammingState.fromRaw("", Python, libraries).toSnapStructured

  /** The patterns in the order of their days, from [[firstDay]] on: neighbouring days differ in kind (polygons, curves,
    * fractals, tilings), and patterns that look alike are weeks apart.
    */
  private val patterns: Seq[ShapePattern] = Seq(JanuaryShapes.patterns, FebruaryShapes.patterns, MarchShapes.patterns,
    AprilShapes.patterns, MayShapes.patterns, JuneShapes.patterns, JulyShapes.patterns, AugustShapes.patterns,
    SeptemberShapes.patterns, OctoberShapes.patterns, NovemberShapes.patterns, DecemberShapes.patterns).flatten

  private val firstDay = LocalDate.of(2027, 1, 1)

  private def elementIdOf(pattern: ShapePattern): ElementId = ElementId(s"$page-${pattern.name}")

  /** The card of a pattern to recreate in any language with any turtle command; the drawing of its Python solution is
    * the target, which hints compare with, too.
    */
  private def choice(pattern: ShapePattern): ExerciseSelection.Choice = ExerciseSelection.Choice(key(pattern.titleName + "Title"),
    ProgrammingExercise.recreateTurtleShape(elementIdOf(pattern), start,
      ShapeTarget.SampleSolution(solution(pattern.solution)), editorConfig = ProgrammingEditorConfig(), instructionText = Some(key("recreateTask"))))

  /** The exercise of each day, by its element id. */
  val schedule: SortedMap[LocalDate, ElementId] = SortedMap.from(patterns.zipWithIndex.map((pattern, index) =>
    firstDay.plusDays(index) -> elementIdOf(pattern)))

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

  override def createWorkbook: Workbook = workbookOf(patterns)

  /** Only the day's pattern, none for an unknown id: building the exercises of a whole year would delay the page by
    * seconds.
    */
  override def createWorkbookFor(exerciseId: ElementId): Workbook = workbookOf(patterns.filter(elementIdOf(_) == exerciseId))

  private def workbookOf(offered: Seq[ShapePattern]): Workbook = workbook(title, List(WorkbookSection.titled(ElementId("shape-of-the-day-patterns"),
    title, ContentDisplay.text(ElementId("shape-of-the-day-intro"), key("intro")) ::
      Option.when(offered.nonEmpty)(ExerciseSelection(ElementId("shape-of-the-day-all-patterns"), key("allPatternsTitle"), 0, offered.map(choice))).toList)),
    User.AndreGreubel)
}
