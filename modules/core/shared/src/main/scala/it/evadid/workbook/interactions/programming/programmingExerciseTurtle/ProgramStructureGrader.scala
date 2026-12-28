package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.execution.turtle.TurtleProgramAnalysis
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeRepeatNr, BeWhile}
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.snapcode.SnapExpressionSupport
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgrammingTestGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.concurrent.Future
import upickle.default.ReadWriter
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.ProgrammingStateConverter
import upickle.implicits.key

/** Structural requirements are inspected in parsed programs, never by searching source text. */
enum ProgramStructureRequirement derives ReadWriter {
  @key("UsesLoop") case UsesLoop
  @key("NoLoops") case NoLoops
  @key("NoFunctions") case NoFunctions
  @key("OnlyCommands")
  case OnlyCommands(commands: Seq[String])
  @key("DefinesFunction")
  case DefinesFunction(name: String, parameters: Seq[String] = Seq.empty)
}

case class ProgramStructureGrader(
    requirement: ProgramStructureRequirement,
    testId: String,
    publicDescription: LanguageMapContentId,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    entry: ProgramEntry = ProgramEntry.start
) extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = ProgramStructureGrader.codec.persistedName

  require(testId.nonEmpty && testId == testId.trim, "A structure test needs a nonempty ID.")
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] = Future {
    val passed = satisfies(state.toBeExpression.expression, reach(state))
    Assessment(if passed then Verdict.Correct else Verdict.Incorrect)
  }(using context.futureExecutionContext)

  /** The code a run from [[entry]] reaches ([[BeProgram.usedCode]]): other code neither satisfies nor violates a
    * requirement.
    */
  private def nodesOf(expression: BeExpression, reached: BeProgram.Reach): Seq[BeExpression] = {
    val nodes = BeProgram.usedCode(expression, reached)
    require(!nodes.exists {
      case _: BeExpressionUnparsable | _: BeExpressionUnsupported => true
      case _ => false
    }, "Program structure cannot be checked until the program can be parsed.")
    nodes
  }

  private def containsLoop(nodes: Seq[BeExpression]): Boolean = nodes.exists {
    case _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeWhile => true
    case _ => false
  }

  /** The program's own functions: not its entry function (the program's start, Java's and Python's `main`, Snap's
    * green flag); `nodes` holds only the code the test's entry reaches, so no unused code (Snap's detached scripts).
    */
  private def functionSignatures(nodes: Seq[BeExpression], start: Option[BeDefineFunction]): Seq[(String, Seq[String])] = {
    nodes.collect {
      case function: BeDefineFunction if !start.contains(function) =>
        SnapExpressionSupport.pythonNameOf(function) -> function.inputs.map(_.name.universalInterpretation())
    }
  }

  private def satisfies(expression: BeExpression, reached: BeProgram.Reach): Boolean = {
    val nodes = nodesOf(expression, reached)
    val startFunction = expression match {
      case start: BeStartProgram => ProgrammingStateConverter.entryFunction(start)
      case _ => None
    }
    requirement match {
      case ProgramStructureRequirement.OnlyCommands(commands) =>
        val allowed = commands.map(name => TurtleIntrinsics.named(name).map(_.name)
          .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: $name"))).toSet
        TurtleProgramAnalysis.usedCommandSites(expression, reached).forall(site => allowed(site.name))
      case ProgramStructureRequirement.UsesLoop => containsLoop(nodes)
      case ProgramStructureRequirement.NoLoops => !containsLoop(nodes)
      case ProgramStructureRequirement.NoFunctions => functionSignatures(nodes, startFunction).isEmpty
      case ProgramStructureRequirement.DefinesFunction(name, parameters) =>
        functionSignatures(nodes, startFunction).exists((actual, inputs) => actual == name && parameters.forall(inputs.contains))
    }
  }
}

object ProgramStructureGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[ProgramStructureGrader] = WorkbookInteractionGrader.codec("ProgramStructureGrader")
}
