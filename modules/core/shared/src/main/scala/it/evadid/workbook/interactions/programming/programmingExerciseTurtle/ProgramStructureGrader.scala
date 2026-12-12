package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.simulation.turtle.TurtleProgramAnalysis
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeRepeatNr, BeWhile}
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeDataType, BeScope}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgrammingTestGrader}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Structural requirements are inspected in parsed programs, never by searching source text. */
enum ProgramStructureRequirement derives ReadWriter {
  @upickle.implicits.key("UsesLoop") case UsesLoop
  @upickle.implicits.key("NoLoops") case NoLoops
  @upickle.implicits.key("NoFunctions") case NoFunctions
  @upickle.implicits.key("OnlyCommands")
  case OnlyCommands(commands: Seq[String])
  @upickle.implicits.key("DefinesFunction")
  case DefinesFunction(name: String, parameters: Seq[String] = Seq.empty)
  /** The function `name` (e.g. the program's `main`) is defined as in `reference`, usually the exercise's starting
    * program: its parameters and body are the same `BeExpression`, whatever language either is written in.
    */
  @upickle.implicits.key("FunctionUnchanged")
  case FunctionUnchanged(name: String, reference: ProgrammingState)
}

case class ProgramStructureGrader(
    requirement: ProgramStructureRequirement,
    testId: String,
    publicDescription: LanguageMapContentId,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST
) extends ProgrammingTestGrader derives ReadWriter {
  def persistedType: String = ProgramStructureGrader.codec.persistedType
  require(testId.nonEmpty && testId == testId.trim, "A structure test needs a nonempty ID.")
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
      : Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = Future {
    val passed = satisfies(state.toBeExpression.expression)
    GradingResult(this, state, if passed then GradingStatus.Correct else GradingStatus.Incorrect)
  }(using context.futureExecutionContext)

  private def nodesOf(expression: BeExpression): Seq[BeExpression] = {
    val nodes = expression.subtree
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

  /** The program's own functions: neither its entry function (the program's start, Java's and Python's `main`, Snap's
    * green flag) nor Snap's detached scripts.
    */
  private def functionSignatures(nodes: Seq[BeExpression], entry: Option[BeDefineFunction]): Seq[(String, Seq[String])] = {
    nodes.collect {
      case function: BeDefineFunction if !BeProgram.isUnusedCode(function) && !entry.contains(function) =>
        SnapExpressionSupport.pythonNameOf(function) -> function.inputs.map(_.name.universalInterpretation())
    }
  }

  /** The definitions of the function `name` in `expression`, its entry function included, as parameters and body. The
    * body is compared as its persisted `BeExpression` (data types hold functions, which case-class equality compares by
    * identity).
    */
  private def definitionsNamed(expression: BeExpression, name: String): Seq[(Seq[String], String)] =
    nodesOf(expression).collect {
      case function: BeDefineFunction if !BeProgram.isUnusedCode(function) &&
          (function.universalName == name || SnapExpressionSupport.pythonNameOf(function) == name) =>
        (function.inputs.map(_.name.universalInterpretation()),
          upickle.default.write[BeExpression](ProgramStructureGrader.callsBySignature(function.body)))
    }

  private def satisfies(expression: BeExpression): Boolean = {
    val nodes = nodesOf(expression)
    val entry = expression match {
      case start: it.evadid.vm.code.others.BeStartProgram => it.evadid.vm.conversion.ProgrammingStateConverter.entryFunction(start)
      case _ => None
    }
    requirement match {
      case ProgramStructureRequirement.OnlyCommands(commands) =>
        val allowed = commands.map(name => TurtleIntrinsics.named(name).map(_.name)
          .getOrElse(throw IllegalArgumentException(s"Unknown turtle command: $name"))).toSet
        TurtleProgramAnalysis.commandSites(expression).forall(site => allowed(site.name))
      case ProgramStructureRequirement.UsesLoop => containsLoop(nodes)
      case ProgramStructureRequirement.NoLoops => !containsLoop(nodes)
      case ProgramStructureRequirement.NoFunctions => functionSignatures(nodes, entry).isEmpty
      case ProgramStructureRequirement.DefinesFunction(name, parameters) =>
        functionSignatures(nodes, entry).exists((actual, inputs) => actual == name && parameters.forall(inputs.contains))
      case ProgramStructureRequirement.FunctionUnchanged(name, reference) =>
        val expected = definitionsNamed(reference.toBeExpression.expression, name)
        require(expected.nonEmpty, s"The reference program does not define $name.")
        definitionsNamed(expression, name) == expected
    }
  }
}

object ProgramStructureGrader {
  /** `expression` with every call's target reduced to its signature (name, kind, owning class name, number of
    * parameters, whose types are inferred from the called body): a call names its function, so a body compares equal
    * whatever the called functions contain and whether they are defined before or after it.
    */
  private[programmingExerciseTurtle] def callsBySignature(expression: BeExpression): BeExpression =
    BeExpression.rewritten(expression) { case call: BeFunctionCall =>
      val definition = call.funcDef
      val parameters = definition.inputs.zipWithIndex.map((parameter, index) =>
        parameter.copy(name = BeEntityName.fromUniversalNameInParts(s"arg$index"), variableType = BeDataType.AnyType, initValue = None))
      val signature = definition.copy(inputs = parameters, outputs = None, body = BeExpression.pass,
        functionTypeInfo = definition.functionTypeInfo.copy(isMethodInClass = definition.functionTypeInfo.isMethodInClass
          .map(owner => owner.copy(attributes = Nil, methods = Nil, staticAttributes = Nil))))
      val target = call.target match {
        case BeCallTarget.Function(_) => BeCallTarget.Function(signature)
        case BeCallTarget.StaticMethod(_) => BeCallTarget.StaticMethod(signature)
        case BeCallTarget.Constructor(_) => BeCallTarget.Constructor(signature)
        case BeCallTarget.InstanceMethod(instance, _) => BeCallTarget.InstanceMethod(callsBySignature(instance), signature)
      }
      BeFunctionCall(target, definition.inputs.zip(parameters).flatMap((parameter, positional) =>
        call.parameterValueMap.get(parameter).map(value => positional -> callsBySignature(value))).toMap)
    }

  lazy val codec: WorkbookInteractionGrader.Codec[ProgramStructureGrader] = WorkbookInteractionGrader.codec("ProgramStructureGrader")
}
