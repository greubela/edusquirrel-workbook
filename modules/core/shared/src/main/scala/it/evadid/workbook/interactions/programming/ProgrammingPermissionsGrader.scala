package it.evadid.workbook.interactions.programming

import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.types.BeDataValueLiteral
import it.evadid.vm.modules.{ListFunctionality, SetFunctionality, DictFunctionality}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.{KnownDependencies, UnknownDependencies}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior, InteractionEditorLabel}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Checks committed programs without interfering with text editing or rewriting a learner's answer. Its feedback names a
  * label ([[ProgrammingPermissionsGrader.passed]] or [[ProgrammingPermissionsGrader.failed]]); the elements it does not
  * permit are its [[violations]], which a view lists under the latter.
  */
final case class ProgrammingPermissionsGrader(
    config: ProgrammingEditorConfig,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    entry: ProgramEntry = ProgramEntry.start
) extends ProgrammingTestGrader derives ReadWriter {
  require(testId.nonEmpty && testId == testId.trim, "A permission check needs a test ID.")

  def persistedName: String = ProgrammingPermissionsGrader.codec.persistedName

  // Definition types may contain runtime predicates: identify the persisted rules, not their product internals.
  override protected def identityContent: ujson.Value = {
    import it.evadid.core.util.crypto.ContentIdentity
    import upickle.default.writeJs
    ujson.Obj("type" -> persistedName, "testId" -> testId, "importance" -> writeJs(importance),
      "dependencies" -> ujson.Arr.from(config.allowedDependencies.map(_.structureName.universalInterpretation()).sorted),
      "structures" -> ujson.Arr.from(config.allowedStructures.toSeq.map(_.toString).sorted),
      "commands" -> config.allowedCommands.fold[ujson.Value](ujson.Null)(commands =>
        ujson.Arr.from(commands.toSeq.map(writeJs(_)).sortBy(ContentIdentity.text))))
  }

  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] = Future {
    val permitted = violations(state).isEmpty
    Assessment(if permitted then Verdict.Correct else Verdict.Incorrect,
      if permitted then ProgrammingPermissionsGrader.passed else ProgrammingPermissionsGrader.failed, None)
  }(using context.futureExecutionContext)

  /** The program elements `state` uses that this exercise does not permit, each once. */
  def violations(state: ProgrammingState): Seq[ProgrammingPermissionsGrader.Violation] = {
    import ProgrammingPermissionsGrader.Violation
    val expression = state.toBeExpression.expression
    val nodes = expression.subtree
    val entry = expression match {
      case start: BeStartProgram => ProgrammingStateConverter.entryFunction(start)
      case _ => None
    }

    def forbidden(kind: ProgramStructure): Seq[Violation] =
      Option.unless(config.allowedStructures(kind))(Violation.Structure(kind)).toSeq

    // What a loop over a text iterates, which the loop's permission covers; any other list of characters is a list.
    val iterated = nodes.collect { case BeForEach(_, call: BeFunctionCall, _) if call.signature.intrinsic.contains(BeIntrinsic.TextCharacters) => call }

    val structures = nodes.flatMap {
      case _: BeIfElse => forbidden(ProgramStructure.Conditional)
      case _: BeRepeatNr => forbidden(ProgramStructure.Repeat)
      case _: BeWhile => forbidden(ProgramStructure.WhileLoop)
      case _: BeFor => forbidden(ProgramStructure.ForLoop)
      case _: BeForEach => forbidden(ProgramStructure.ForEachLoop)
      case _: BeDefineVariable | _: BeDefineAttribute | _: BeAssignVariable => forbidden(ProgramStructure.Variables)
      case function: BeDefineFunction if !entry.contains(function) && !BeProgram.isUnusedCode(function) =>
        forbidden(ProgramStructure.Functions)
      case _: BeDefineClass => forbidden(ProgramStructure.Classes)
      case _: BeReturn => forbidden(ProgramStructure.Return)
      case call: BeFunctionCall if iterated.exists(_ eq call) => Nil
      case call: BeFunctionCall if ListFunctionality.isListOperation(call.signature) ||
        SetFunctionality.isSetOperation(call.signature) || DictFunctionality.isDictOperation(call.signature) ||
        call.signature.intrinsic.exists(Set(BeIntrinsic.TextSplit, BeIntrinsic.TextCharacters)) =>
        forbidden(ProgramStructure.Collections)
      case call: BeFunctionCall if ProgrammingPermissionsGrader.isNegativeNumber(call) => Nil
      case call: BeFunctionCall if call.isOperator || call.signature.intrinsic.exists {
        case BeIntrinsic.Turtle | BeIntrinsic.TurtleDone | BeIntrinsic.Print | BeIntrinsic.PrintErr | BeIntrinsic.PrintInline | BeIntrinsic.PrintInlineErr |
             BeIntrinsic.FetchText => false
        case _ => true // Numeric/text built-ins are operators, independently of their source spelling.
      } => forbidden(ProgramStructure.Operators)
      case _: BeSourcePlaceholder => Seq(Violation.Unfinished)
      case _ => Nil
    }
    val dependencies = (state.availableDependencies ++ KnownDependencies.libraries).toSeq
    val calls = nodes.collect { case call: BeFunctionCall if !call.isOperator => call }
    val commands = calls.flatMap { call =>
      val reference = call.signature.reference
      val providers = dependencies.filter(dependency => ProgrammingEditorConfig.functions(dependency)
        .exists(definition => definition.signature.reference == reference)) ++ call.signature.intrinsic.flatMap {
        case BeIntrinsic.Turtle => Some(KnownDependencies.turtle)
        case BeIntrinsic.Print | BeIntrinsic.PrintErr | BeIntrinsic.PrintInline | BeIntrinsic.PrintInlineErr => Some(KnownDependencies.system)
        case BeIntrinsic.FetchText => Some(KnownDependencies.fetchText)
        case _ => None
      }.toSeq
      val disallowedProvider = providers.nonEmpty && !providers.exists(config.allowedDependencies.contains)
      val disallowedCommand = providers.nonEmpty && !config.allowedCommands.forall(_(reference))
      Option.when(disallowedProvider || disallowedCommand)(Violation.Command(reference.name.universalInterpretation())).toSeq
    }
    (structures ++ commands ++ (UnknownDependencies.calls(expression).map(_.path) ++ UnknownDependencies.attributes(expression).map(_.path))
      .map(path => Violation.UnknownDependency(path.mkString(".")))).distinct
  }
}

object ProgrammingPermissionsGrader {
  /** Whether `call` is a minus before a number literal (`-45`): a negative number, which Snap types into the slot, so no
    * operator. A minus before anything else (`-x`) is the negation operator.
    */
  def isNegativeNumber(call: BeFunctionCall): Boolean =
    call.operatorSymbol.contains("-") && call.signature.inputs.size == 1 && (call.parameterValueMap.values.toSeq match {
      case Seq(BeUseValue(BeDataValueLiteral(literal), _)) => literal.trim.toDoubleOption.isDefined
      case _ => false
    })

  /** A program element an exercise does not permit: a kind of structure, code that cannot be checked, a command (by
    * name) or a call into a library the program does not depend on (by its path).
    */
  enum Violation {
    case Structure(kind: ProgramStructure)
    case Unfinished
    case Command(name: String)
    case UnknownDependency(path: String)

    /** Its label, or the name it is shown by as written in code. */
    def label: Either[LanguageMapContentId, String] = this match {
      case Structure(kind) => Left(structureLabel(kind))
      case Unfinished => Left(InteractionEditorLabel.ProgrammingEditor("PermissionUnfinished"))
      case Command(name) => Right(name)
      case UnknownDependency(path) => Right(path)
    }
  }

  /** The label of a kind of structure, named literally so that the label check finds each. */
  private def structureLabel(kind: ProgramStructure): LanguageMapContentId = kind match {
    case ProgramStructure.Conditional => InteractionEditorLabel.ProgrammingEditor("PermissionStructureConditional")
    case ProgramStructure.Repeat => InteractionEditorLabel.ProgrammingEditor("PermissionStructureRepeat")
    case ProgramStructure.WhileLoop => InteractionEditorLabel.ProgrammingEditor("PermissionStructureWhileLoop")
    case ProgramStructure.ForLoop => InteractionEditorLabel.ProgrammingEditor("PermissionStructureForLoop")
    case ProgramStructure.ForEachLoop => InteractionEditorLabel.ProgrammingEditor("PermissionStructureForEachLoop")
    case ProgramStructure.Variables => InteractionEditorLabel.ProgrammingEditor("PermissionStructureVariables")
    case ProgramStructure.Functions => InteractionEditorLabel.ProgrammingEditor("PermissionStructureFunctions")
    case ProgramStructure.Classes => InteractionEditorLabel.ProgrammingEditor("PermissionStructureClasses")
    case ProgramStructure.Return => InteractionEditorLabel.ProgrammingEditor("PermissionStructureReturn")
    case ProgramStructure.Operators => InteractionEditorLabel.ProgrammingEditor("PermissionStructureOperators")
    case ProgramStructure.Collections => InteractionEditorLabel.ProgrammingEditor("PermissionStructureCollections")
  }

  /** The grader's title. */
  val description: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("PermissionsGraderDescription")
  /** Feedback on a program using only permitted elements. */
  val passed: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("PermissionsGraderPassed")
  /** Feedback on a program using others, `{elements}` standing for their list. */
  val failed: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("PermissionsGraderFailed")

  lazy val codec: WorkbookInteractionGrader.Codec[ProgrammingPermissionsGrader] =
    WorkbookInteractionGrader.codec("ProgrammingPermissionsGrader")
}
