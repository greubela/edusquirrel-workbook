package it.evadid.workbook.interactions.programming.findLine

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import upickle.default.ReadWriter

import scala.concurrent.Future

/** Checks on request whether the chosen statement is the one whose call drew `program`'s line `lineIndex`, in the
  * language it was chosen in ([[WrittenStatements.drawnBy]]): the innermost drawing command (e.g. `forward(100)` or its
  * block), not a loop or a call of a function around it. No choice, or a choice in a language the program cannot be written in, is
  * incorrect.
  */
final case class FindLineGrader(program: ProgrammingState, lineIndex: Int)
  extends WorkbookInteractionGrader[FindLineAnswer, Unit] derives ReadWriter {
  def persistedName: String = FindLineGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  // A program holds runtime definitions (its libraries): identified by its saved JSON instead.
  override protected def identityContent: ujson.Value =
    ujson.Obj("type" -> persistedName, "program" -> upickle.default.writeJs(program), "lineIndex" -> lineIndex)

  /** Whether `answer` chose the statement that drew the line, by a run of the program as written in its language. */
  def isCorrect(answer: FindLineAnswer, context: ExecutionContextInformation): Future[Boolean] = answer.chosen
    .flatMap(chosen => WrittenStatements.of(program, chosen.language).toOption.map(chosen -> _))
    .fold(Future.successful(false)) { (chosen, written) =>
      WrittenStatements.drawnBy(written, context).map(_.lift(lineIndex).flatten.contains(chosen.place))(using context.futureExecutionContext)
    }

  override protected def handleGrading(answer: FindLineAnswer, context: ExecutionContextInformation): Future[Assessment[Unit]] =
    isCorrect(answer, context).map(correct => Assessment(if correct then Verdict.Correct else Verdict.Incorrect, None, None))(using context.futureExecutionContext)
}

object FindLineGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[FindLineGrader] = WorkbookInteractionGrader.codec("FindLineGrader")
}
