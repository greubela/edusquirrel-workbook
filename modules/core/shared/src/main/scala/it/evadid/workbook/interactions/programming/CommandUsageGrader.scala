package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.{LanguageMap, AppLanguage}
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.{BeCallableReference, BeIntrinsic}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure, TurtleCommandUsageGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEngine, ProgramEntry, ProgramRunRequest}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*

/** Counts resolved calls in authored code or in one completed run, using the shared interpreter. */
final case class CommandUsageGrader(
    command: BeCallableReference,
    maximum: Int,
    measure: CommandUsageMeasure,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    entry: ProgramEntry = ProgramEntry.start
) extends ProgrammingTestGrader derives ReadWriter {
  require(maximum >= 0, "A command usage maximum must not be negative.")
  require(testId.nonEmpty && testId == testId.trim, "A command limit needs a test ID.")

  def persistedName: String = CommandUsageGrader.codec.persistedName

  override protected def identityContent: ujson.Value =
    ujson.Obj("type" -> persistedName, "command" -> writeJs(command), "maximum" -> maximum,
      "measure" -> writeJs(measure), "testId" -> testId, "importance" -> writeJs(importance), "entry" -> writeJs(entry))

  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  /** Calls during execution are counted in the run from [[entry]], an annotation of the answer ([[ProgramRunAnnotator]]). */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    if measure == CommandUsageMeasure.CallsDuringExecution then List(ProgramRunAnnotator()) else Nil

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], context)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      context: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    given ExecutionContext = context.futureExecutionContext

    val count = measure match {
      case CommandUsageMeasure.OccurrencesInCode => Future {
        // Code a run from the entry does not reach neither counts nor keeps the count from being taken.
        val code = BeProgram.usedCode(state.toBeExpression.expression, reach(state))
        require(!code.exists(_.isInstanceOf[BeSourcePlaceholder]),
          "Command usage cannot be checked for unsupported or unfinished code.")
        code.count {
          case call: BeFunctionCall => BeCallableReference.of(call.funcDef) == command
          case _ => false
        }
      }
      case CommandUsageMeasure.CallsDuringExecution => ProgramRunAnnotator.read(evidence, ProgramRunRequest(entry, engine = ProgramEngine.PyodideOrStatic, observe = true)).map { run =>
        require(run.completed, run.outcome match {
          case ExecutionOutcome.Unrunnable(reason) => s"Command usage cannot be checked: ${reason.technical}"
          case other => s"Program execution did not complete: $other."
        })
        run.observations.executedCalls.getOrElse(command, 0)
      }
    }
    count.map { count =>
      val label = command.name.universalInterpretation()
      val description = s"$label: $count ${if measure == CommandUsageMeasure.OccurrencesInCode then "occurrences in code" else "executed calls"}; at most $maximum allowed."
      Assessment(if count <= maximum then Verdict.Correct else Verdict.Incorrect,
        LanguageMap.universalMap[AppLanguage.HumanLanguage](description), None)
    }
  }
}

object CommandUsageGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[CommandUsageGrader] = WorkbookInteractionGrader.codec("CommandUsageGrader")

  def forLimits(elementId: ElementId, limits: MaxCommandUsage): Seq[ProgrammingTestGrader] =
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
