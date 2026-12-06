package it.evadid.workbook.interactions.programming

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall}
import it.evadid.vm.modules.{ListFunctionality, SetFunctionality, DictFunctionality}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.{KnownDependencies, UnknownDependencies}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Checks committed programs without interfering with text editing or rewriting a learner's answer. */
final case class ProgrammingPermissionsGrader(
    config: ProgrammingEditorConfig,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST
) extends ProgrammingTestGrader derives ReadWriter {
  require(testId.nonEmpty && testId == testId.trim, "A permission check needs a test ID.")
  def persistedType: String = ProgrammingPermissionsGrader.codec.persistedType
  // Definition types may contain runtime predicates: identify the persisted rules, not their product internals.
  override protected def identityContent: ujson.Value = {
    import it.evadid.core.util.crypto.ContentIdentity
    import upickle.default.writeJs
    ujson.Obj("type" -> persistedType, "testId" -> testId, "importance" -> writeJs(importance),
      "dependencies" -> ujson.Arr.from(config.allowedDependencies.map(_.structureName.universalInterpretation()).sorted),
      "structures" -> ujson.Arr.from(config.allowedStructures.toSeq.map(_.toString).sorted),
      "commands" -> config.allowedCommands.fold[ujson.Value](ujson.Null)(commands =>
        ujson.Arr.from(commands.toSeq.map(writeJs(_)).sortBy(ContentIdentity.text))))
  }
  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
      : Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = Future {
    val problems = violations(state)
    GradingResult(this, state, if problems.isEmpty then GradingStatus.Correct else GradingStatus.Incorrect,
      LanguageMap.universalMap[it.evadid.core.datastructures.language.AppLanguage.HumanLanguage](
        if problems.isEmpty then "Only permitted program elements were used."
        else "These program elements are not permitted: " + problems.mkString(", ")), None)
  }(using context.futureExecutionContext)

  def violations(state: ProgrammingState): Seq[String] = {
    val expression = state.toBeExpression.expression
    val nodes = expression.subtree
    val entry = expression match {
      case start: BeStartProgram => ProgrammingStateConverter.entryFunction(start)
      case _ => None
    }
    def forbidden(kind: ProgramStructure): Seq[String] =
      Option.unless(config.allowedStructures(kind))(kind.toString).toSeq

    val structures = nodes.flatMap {
      case _: BeIfElse => forbidden(ProgramStructure.Conditional)
      case _: BeRepeatNr => forbidden(ProgramStructure.Repeat)
      case _: BeWhile => forbidden(ProgramStructure.WhileLoop)
      case _: BeFor => forbidden(ProgramStructure.ForLoop)
      case _: BeForEach => forbidden(ProgramStructure.ForEachLoop)
      case _: BeDefineVariable | _: BeAssignVariable => forbidden(ProgramStructure.Variables)
      case function: BeDefineFunction if !entry.contains(function) && !BeProgram.isUnusedCode(function) =>
        forbidden(ProgramStructure.Functions)
      case _: BeDefineClass => forbidden(ProgramStructure.Classes)
      case _: BeReturn => forbidden(ProgramStructure.Return)
      case call: BeFunctionCall if ListFunctionality.isListOperation(call.funcDef) ||
          SetFunctionality.isSetOperation(call.funcDef) || DictFunctionality.isDictOperation(call.funcDef) ||
          call.funcDef.intrinsic.contains(BeIntrinsic.TextSplit) =>
        forbidden(ProgramStructure.Collections)
      case call: BeFunctionCall if call.isOperator || call.funcDef.intrinsic.exists {
          case BeIntrinsic.Turtle | BeIntrinsic.Print | BeIntrinsic.PrintErr | BeIntrinsic.PrintInline | BeIntrinsic.PrintInlineErr | BeIntrinsic.FetchText => false
          case _ => true // Numeric/text built-ins are operators, independently of their source spelling.
        } => forbidden(ProgramStructure.Operators)
      case _: BeSourcePlaceholder => Seq("unsupported or unfinished code")
      case _ => Nil
    }
    val dependencies = (state.availableDependencies ++ KnownDependencies.libraries).toSeq
    val calls = nodes.collect { case call: BeFunctionCall if !call.isOperator => call }
    val commands = calls.flatMap { call =>
      val reference = BeCallableReference.of(call.funcDef)
      val providers = dependencies.filter(dependency => ProgrammingEditorConfig.functions(dependency)
        .exists(definition => BeCallableReference.of(definition) == reference)) ++ call.funcDef.intrinsic.flatMap {
        case BeIntrinsic.Turtle => Some(KnownDependencies.turtle)
        case BeIntrinsic.Print | BeIntrinsic.PrintErr | BeIntrinsic.PrintInline | BeIntrinsic.PrintInlineErr => Some(KnownDependencies.system)
        case BeIntrinsic.FetchText => Some(KnownDependencies.fetchText)
        case _ => None
      }.toSeq
      val disallowedProvider = providers.nonEmpty && !providers.exists(config.allowedDependencies.contains)
      val disallowedCommand = providers.nonEmpty && !config.allowedCommands.forall(_(reference))
      Option.when(disallowedProvider || disallowedCommand)(reference.name.universalInterpretation()).toSeq
    }
    (structures ++ commands ++ UnknownDependencies.calls(expression).map(_.path.mkString(".")) ++
      UnknownDependencies.attributes(expression).map(_.path.mkString("."))).distinct
  }
}

object ProgrammingPermissionsGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[ProgrammingPermissionsGrader] =
    WorkbookInteractionGrader.codec("ProgrammingPermissionsGrader")
}
