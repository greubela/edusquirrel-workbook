package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgrammingTestGrader}

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation

import it.evadid.vm.execution.{ProgramEngine, ProgramEntry, ProgramRunRequest}
import it.evadid.vm.BeProgram
import it.evadid.vm.execution.turtle.{TurtleCommandExecutionInfo, TurtleProgramAnalysis}
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.ReadWriter

import upickle.implicits.key

enum CommandUsageMeasure derives ReadWriter {
  @key("OccurrencesInCode") case OccurrencesInCode
  @key("CallsDuringExecution") case CallsDuringExecution
}

/** One independently stored grading result for one command and one measure. */
case class TurtleCommandUsageGrader(
    command: BeEntityName,
    maximum: Int,
    measure: CommandUsageMeasure,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    entry: ProgramEntry = ProgramEntry.start
) extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = TurtleCommandUsageGrader.codec.persistedName

  require(maximum >= 0, "A command usage maximum must not be negative.")
  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")
  private val canonicalCommand = TurtleIntrinsics.named(command.universalInterpretation()).map(_.name)
    .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: ${command.universalInterpretation()}"))

  override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity: FeedbackEntity = FeedbackEntity.TestEntity

  /** Calls during execution are counted in the run from [[entry]], an annotation of the answer ([[ProgramRunAnnotator]]). */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    if measure == CommandUsageMeasure.CallsDuringExecution then List(ProgramRunAnnotator()) else Nil

  override protected def handleGrading(state: ProgrammingState, contextInformation: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    given ExecutionContext = contextInformation.futureExecutionContext

    val count = measure match {
      case CommandUsageMeasure.OccurrencesInCode => Future {
        val program = state.toBeExpression
        // Code a run from the entry does not reach neither counts nor keeps the count from being taken.
        val reached = reach(state)
        val malformed = BeProgram.usedCode(program.expression, reached).exists {
          case _: BeExpressionUnparsable | _: BeExpressionUnsupported => true
          case _ => false
        }
        require(!malformed, "Command usage cannot be determined for an unsupported or unfinished program.")
        TurtleProgramAnalysis.usedCommandSites(program.expression, reached).count(_.name == canonicalCommand)
      }
      case CommandUsageMeasure.CallsDuringExecution => ProgramRunAnnotator.read(evidence, ProgramRunRequest(entry, engine = ProgramEngine.PyodideOrStatic)).map { run =>
        // A partial trace must never satisfy an execution limit.
        TurtleCommandExecutionInfo(run.completedTurtleCommands, Nil, ExecutionOutcome.Completed)
          .nrOfCommandExecutedIgnoreParameter(canonicalCommand)
      }
    }
    count.map { count =>
      val status = if count <= maximum then Verdict.Correct else Verdict.Incorrect
      Assessment(status, Some(WorkbookContent(description(count))), None)
    }
  }

  private def description(count: Int): LanguageMap[HumanLanguage] =
    LanguageMap.mapBasedLanguageMap(AppLanguage.humanLanguages.map { language =>
      val label = canonicalCommand.getNameIn(language, NamingStyle.SnakeCase)
      val source = measure == CommandUsageMeasure.OccurrencesInCode
      val message = language match {
        case German => s"$label: $count ${if source then "Vorkommen im Code" else "ausgeführte Aufrufe"}; höchstens $maximum erlaubt."
        case Danish => s"$label: $count ${if source then "forekomster i koden" else "udførte kald"}; højst $maximum tilladt."
        case French => s"$label : $count ${if source then "occurrences dans le code" else "appels exécutés"} ; maximum autorisé : $maximum."
        case Spanish => s"$label: $count ${if source then "apariciones en el código" else "llamadas ejecutadas"}; máximo permitido: $maximum."
        case Ukrainian => s"$label: $count ${if source then "входжень у коді" else "виконаних викликів"}; дозволено щонайбільше $maximum."
        case Russian => s"$label: $count ${if source then "вхождений в коде" else "выполненных вызовов"}; разрешено не более $maximum."
        case Turkish => s"$label: ${if source then "koddaki kullanım" else "çalıştırılan çağrı"} sayısı $count; izin verilen en fazla $maximum."
        case _ => s"$label: $count ${if source then "occurrences in code" else "executed calls"}; at most $maximum allowed."
      }
      language -> message
    }.toMap)
}

object TurtleCommandUsageGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[TurtleCommandUsageGrader] = WorkbookInteractionGrader.codec("TurtleCommandUsageGrader")
}
