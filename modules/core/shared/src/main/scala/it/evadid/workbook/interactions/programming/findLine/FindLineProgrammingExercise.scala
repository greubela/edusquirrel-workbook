package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.workbook.abstractions.InteractionFormat.FindLineInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation, WorkbookElement, WorkbookInteractionElement}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

import scala.concurrent.Future

/** A comprehension task: `program`'s drawing is shown with its line `lineIndex` (0-based, in drawing order,
  * [[TurtleGraphic.renderLines]]) highlighted, and the student clicks the statement of the read-only program that draws
  * it, in any of `languages` (Snap, Python or Java; the first is shown unless the workbook's language is one of them). The
  * answer is the chosen statement ([[FindLineAnswer]]); [[FindLineGrader]] checks it on request. The task text stands
  * before it in the workbook.
  */
final case class FindLineProgrammingExercise(override val elementId: ElementId, program: ProgrammingState, lineIndex: Int,
    languages: Seq[ProgrammingLanguage] = FindLineProgrammingExercise.supportedLanguages)
  extends WorkbookInteractionElement[FindLineInteractionFormat.type] {
  require(languages.nonEmpty && languages.forall(FindLineProgrammingExercise.supportedLanguages.contains),
    "Statements are chosen in Snap, Python or Java")
  require(lineIndex >= 0, "The highlighted line is one the program draws")

  override val associatedFactory = FindLineProgrammingExercise.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue: FindLineAnswer = FindLineAnswer.empty
  override val gradingElements: Seq[FindLineGrader] = Seq(FindLineGrader(program, lineIndex))

  /** The drawing shown, whose line `lineIndex` is highlighted: what a run of `program` draws. */
  def drawing(execution: ExecutionContextInformation): Future[TurtleGraphic] =
    execution.programs.run(program, WrittenStatements.run).map(run => TurtleGraphic(run.completedTurtleCommands))(using execution.futureExecutionContext)

  override def validateState(state: FindLineAnswer): Unit =
    require(state.chosen.forall(chosen => languages.contains(chosen.language) && chosen.place >= 1),
      "Stored choice does not belong to this exercise")
}

object FindLineProgrammingExercise {
  /** The languages whose statements can be clicked: Snap's blocks, Python's and Java's lines. */
  val supportedLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java)

  val factory: SimpleWorkbookElementFactory[FindLineProgrammingExercise] = new SimpleWorkbookElementFactory[FindLineProgrammingExercise] {
    override protected val constructorFieldOrder = List("elementId", "program", "lineIndex", "languages")

    override def finishSerialization(base: WorkbookElementSerializable, e: FindLineProgrammingExercise): WorkbookElementSerializable =
      base.withElementAddedAs("program", e.program)
        .withElementAddedAs("lineIndex", e.lineIndex)
        .withElementAddedAs("languages", e.languages)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, FindLineProgrammingExercise] =
      for {
        program <- e.getElementAs[ProgrammingState]("program")
        lineIndex <- e.getElementAs[Int]("lineIndex")
        languages <- e.getElementAs[Seq[ProgrammingLanguage]]("languages")
      } yield FindLineProgrammingExercise(e.elementId, program, lineIndex, languages)
  }
}
