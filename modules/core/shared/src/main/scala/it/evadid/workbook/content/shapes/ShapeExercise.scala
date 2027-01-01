package it.evadid.workbook.content.shapes

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageArg, MessageText}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.content.ShapeOfTheDay
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}

/** Writes the exercises of the shape of the day ([[ShapeOfTheDay]]): each recreates a turtle pattern in any language
  * with any turtle command; the drawing of its Python solution is the target, which hints compare with, too.
  */
private[content] object ShapeExercise {
  private val key = LanguageMapContentId.inGroup("shapeOfTheDay")

  private val libraries: Set[BeDependency] = Set(KnownDependencies.turtle)

  /** The empty program an exercise starts from unless it gives its own. */
  private lazy val emptyStart: ProgrammingState = ProgrammingState.fromRaw("", Python, libraries).toSnapStructured

  /** The exercise of the pattern `solution` draws, a complete Python program. `name` makes its element id, which answers
    * are saved under; `titleName` its title's key, which patterns of one kind share. `measure` tells these apart in the
    * title, e.g. the corners of a star polygon ("Star polygon 15"). [[measured]] writes it into the program as well; here it
    * is given for programs without such a value, e.g. the word a pixel lettering draws. `start` is the program learners
    * begin with.
    *
    * The solution is the state [[ProgrammingState.fromRaw]] makes of a program without library classes, but unread:
    * reading a whole year of solutions would delay the workbook by seconds, and each is read when its drawing is needed.
    */
  def recreate(name: String, titleName: String, solution: String, measure: Option[String] = None,
      start: ProgrammingState = emptyStart): Choice = Choice(
    MessageText.Entry(key(titleName + "Title"), measure.map(MessageArg.Code(_)).toVector),
    ProgrammingExercise.recreateTurtleShape(ElementId(s"${ShapeOfTheDay.page}-$name"), start,
      ShapeTarget.SampleSolution(ProgrammingStateTextBased.single(Python, solution.trim, libraries)),
      editorConfig = ProgrammingEditorConfig(), instructionText = Some(key("recreateTask"))))

  /** The exercise of a `solution` with `measure` in it: written once, title and drawing cannot disagree. */
  def measured[N](name: String, titleName: String, measure: N)(solution: N => String): Choice =
    recreate(name, titleName, solution(measure), Some(shown(measure)))

  /** An exercise of two measures ("3/2"), for kinds named so and patterns alike in the first one. */
  def measured[N, K](name: String, titleName: String, first: N, second: K)(solution: (N, K) => String): Choice =
    recreate(name, titleName, solution(first, second), Some(s"${shown(first)}/${shown(second)}"))

  /** A measure as the title shows it: one that is no whole number in tenths, as a fraction learners read at a glance
    * (137.508 as "137 1/2", 1.4 as "1 4/10"), which no line break splits.
    */
  private def shown(measure: Any): String = measure match {
    case decimal: Double =>
      val tenths = math.round(decimal * 10)
      val fraction = tenths % 10 match {
        case 0 => ""
        case 5 => "\u00a01/2"
        case rest => s"\u00a0$rest/10"
      }
      s"${tenths / 10}$fraction"
    case other => other.toString
  }
}
