package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.{LanguageMap, AppLanguage}
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.code.defining.{BeCallableReference, BeIntrinsic}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, TurtleCommandUsageGrader}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import scala.concurrent.Future
import upickle.default.*

/** Counts resolved calls in authored code or in one completed run, using the shared interpreter. */
final case class CommandUsageGrader(
    command: BeCallableReference,
    maximum: Int,
    measure: CommandUsageMeasure,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST
) extends ProgrammingTestGrader derives ReadWriter {
  require(maximum >= 0, "A command usage maximum must not be negative.")
  require(testId.nonEmpty && testId == testId.trim, "A command limit needs a test ID.")
  def persistedType: String = CommandUsageGrader.codec.persistedType
  override protected def identityContent: ujson.Value =
    ujson.Obj("type" -> persistedType, "command" -> writeJs(command), "maximum" -> maximum,
      "measure" -> writeJs(measure), "testId" -> testId, "importance" -> writeJs(importance))
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
      : Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = Future {
    val program = state.toBeExpression
    require(!program.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]),
      "Command usage cannot be checked for unsupported or unfinished code.")
    val count = measure match {
      case CommandUsageMeasure.OccurrencesInCode => program.expression.subtree.count {
        case call: BeFunctionCall => BeCallableReference.of(call.funcDef) == command
        case _ => false
      }
      case CommandUsageMeasure.CallsDuringExecution =>
        val execution = program.programExecution
        require(execution.completed, s"Program execution did not complete: ${execution.status}.")
        execution.executedCalls.getOrElse(command, 0)
    }
    val label = command.name.universalInterpretation()
    val description = s"$label: $count ${if measure == CommandUsageMeasure.OccurrencesInCode then "occurrences in code" else "executed calls"}; at most $maximum allowed."
    GradingResult(this, state, if count <= maximum then GradingStatus.Correct else GradingStatus.Incorrect,
      LanguageMap.universalMap[AppLanguage.HumanLanguage](description), None)
  }(using context.futureExecutionContext)
}

object CommandUsageGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[CommandUsageGrader] = WorkbookInteractionGrader.codec("CommandUsageGrader")

  def forLimits(elementId: String, limits: MaxCommandUsage): Seq[ProgrammingTestGrader] =
    Seq(CommandUsageMeasure.OccurrencesInCode -> limits.occurrencesInCode,
      CommandUsageMeasure.CallsDuringExecution -> limits.callsDuringExecution).flatMap { (measure, entries) =>
      entries.toSeq.sortBy((reference, _) => ContentIdentity.text(writeJs(reference))).map { (reference, maximum) =>
        val name = reference.name.universalInterpretation()
        // Keep the deployed turtle graders and their reference keys for existing recreate-shape histories.
        if reference.intrinsic.contains(BeIntrinsic.Turtle) then
          TurtleCommandUsageGrader(reference.name, maximum, measure, s"$elementId-command-$name-$measure")
        else CommandUsageGrader(reference, maximum, measure,
          s"$elementId-command-${ContentIdentity.key(writeJs(reference))}-$measure")
      }
    }
}
