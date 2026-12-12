package it.evadid.workbook.interactions.programming.findLine

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.ReadWriter

import java.time.Instant
import scala.concurrent.Future

/** Checks on request whether the chosen statement is the one whose call drew `program`'s line `lineIndex`, in the
  * language it was chosen in ([[WrittenStatements.drawing]]): the innermost drawing command (e.g. `forward(100)` or its
  * block), not a loop or a call of a function around it. No choice, or a choice in a language the program cannot be written in, is
  * incorrect.
  */
final case class FindLineGrader(program: ProgrammingState, lineIndex: Int)
    extends WorkbookInteractionGrader[FindLineAnswer, Unit] derives ReadWriter {
  def persistedType: String = FindLineGrader.codec.persistedType
  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity
  // A program holds runtime definitions (its libraries): identified by its saved JSON instead.
  override protected def identityContent: ujson.Value =
    ujson.Obj("type" -> persistedType, "program" -> upickle.default.writeJs(program), "lineIndex" -> lineIndex)

  /** Whether `answer` chose the statement that drew the line. */
  def isCorrect(answer: FindLineAnswer): Boolean = answer.chosen.exists { chosen =>
    WrittenStatements.of(program, chosen.language).toOption.flatMap(_.drawing(lineIndex)).contains(chosen.place)
  }

  override protected def handleGrading(answer: FindLineAnswer, context: ExecutionContextInformation): Future[GradingResult[FindLineAnswer, Unit]] =
    Future {
      GradingResult(this, answer, if isCorrect(answer) then GradingStatus.Correct else GradingStatus.Incorrect, None, None, Instant.now())
    }(using context.futureExecutionContext)
}

object FindLineGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[FindLineGrader] = WorkbookInteractionGrader.codec("FindLineGrader")
}
