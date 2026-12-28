package it.evadid.workbook.interactions.programming

import it.evadid.core.util.io.JsonText
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeCallableReference, BeDefineFunction, BeDependency}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior, InteractionEditorLabel}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramEntry
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Checks that an answer keeps what [[AllowedChanges]] locks in the exercise's starting program `startingProgram`: each locked
  * function with the same parameters and body (compared as `BeExpression`, so in every language) and, for
  * [[AllowedChanges.NonModuleMethods]], what its dependencies define. With `keepGivenFunctions` the answer also keeps the
  * starting program's other functions ([[AllowedChanges.givenIn]]), by name and number of parameters, whatever their
  * body. New functions are always allowed. Its feedback names a label ([[ProtectedFunctionsGrader.passed]] or
  * [[ProtectedFunctionsGrader.failed]]); what changed is [[changed]] and what is missing [[missing]], which a view lists.
  */
final case class ProtectedFunctionsGrader(
    allowedChanges: AllowedChanges,
    startingProgram: ProgrammingState,
    testId: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    keepGivenFunctions: Boolean = false,
    entry: ProgramEntry = ProgramEntry.start
) extends ProgrammingTestGrader derives ReadWriter {
  require(testId.nonEmpty && testId == testId.trim, "A protection check needs a test ID.")
  require(allowedChanges.restricts || keepGivenFunctions, "Only restricted changes or kept functions need a protection check.")

  def persistedName: String = ProtectedFunctionsGrader.codec.persistedName

  // The starting program is identified by its persisted form, not by its in-memory trees; functions in a stable order.
  override protected def identityContent: ujson.Value = {
    import upickle.default.writeJs
    val identity = ujson.Obj("type" -> persistedName, "testId" -> testId, "importance" -> writeJs(importance),
      "allowedChanges" -> allowedChanges.ordinal, "functions" -> ujson.Arr.from(allowedChanges.named.toSeq.map(JsonText.write(_)).sorted),
      "startingProgram" -> writeJs(startingProgram))
    // Kept functions extend the identity only where they are checked, so earlier restricted checks keep theirs.
    if keepGivenFunctions then identity("keepGivenFunctions") = true
    identity
  }

  override val runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] = Future {
    val kept = changed(state).isEmpty && missing(state).isEmpty
    Assessment(if kept then Verdict.Correct else Verdict.Incorrect,
      if kept then ProtectedFunctionsGrader.passed else ProtectedFunctionsGrader.failed, None)
  }(using context.futureExecutionContext)

  /** The locked functions (`Main.draw`) and dependencies (by name) that `state` changed or removed, each once. */
  def changed(state: ProgrammingState): Seq[String] = {
    import ProtectedFunctionsGrader.signature
    val answer = ProtectedFunctionsGrader.parsed(state.toBeExpression.expression)
    val answerFunctions = AllowedChanges.definitions(answer)
    val functions = allowedChanges.lockedIn(startingProgram.toBeExpression.expression).filterNot { locked =>
      val expected = signature(locked)
      val reference = BeCallableReference.of(locked)
      answerFunctions.exists(function => BeCallableReference.of(function) == reference && signature(function) == expected)
    }.map(function => AllowedChanges.label(BeCallableReference.of(function)))
    val dependencies = if !allowedChanges.locksDependencies then Nil else
      startingProgram.availableDependencies.toSeq.filterNot(locked => state.availableDependencies.exists(dependency =>
        dependency.structureName == locked.structureName && ProtectedFunctionsGrader.signatures(dependency) ==
          ProtectedFunctionsGrader.signatures(locked))).map(_.structureName.universalInterpretation()).sorted
    (functions ++ dependencies).distinct
  }

  /** The functions of the starting program ([[AllowedChanges.givenIn]], `Main.square`) that `state` removed or whose
    * number of parameters it changed, each once; none unless `keepGivenFunctions`.
    */
  def missing(state: ProgrammingState): Seq[String] = if !keepGivenFunctions then Nil else {
    val answerFunctions = AllowedChanges.definitions(ProtectedFunctionsGrader.parsed(state.toBeExpression.expression))

    def named(function: BeDefineFunction) = {
      val reference = BeCallableReference.of(function)
      (reference.owner.map(_.universalInterpretation()), reference.name.universalInterpretation(), function.inputs.size)
    }

    allowedChanges.givenIn(startingProgram.toBeExpression.expression).filterNot(function =>
      answerFunctions.exists(named(_) == named(function))).map(function => AllowedChanges.label(BeCallableReference.of(function))).distinct
  }
}

object ProtectedFunctionsGrader {
  private def parsed(expression: BeExpression): BeExpression = {
    require(!expression.subtree.exists {
      case _: BeExpressionUnparsable | _: BeExpressionUnsupported => true
      case _ => false
    }, "Locked functions cannot be checked until the program can be parsed.")
    expression
  }

  /** `function`'s parameters and body, the body as its persisted `BeExpression` with calls reduced to their signatures
    * (data types hold functions, which case-class equality compares by identity).
    */
  private[programming] def signature(function: BeDefineFunction): (Seq[String], String) =
    (function.inputs.map(_.name.universalInterpretation()), JsonText.write[BeExpression](callsBySignature(function.body)))

  private def signatures(dependency: BeDependency): Set[(String, Seq[String], String)] =
    ProgrammingEditorConfig.functions(dependency).map(function => (AllowedChanges.label(BeCallableReference.of(function)), signature(function)))
      .map((label, compared) => (label, compared._1, compared._2)).toSet

  /** `expression` with every call's target reduced to its signature (name, kind, owning class name, number of
    * parameters, whose types are inferred from the called body): a call names its function, so a body compares equal
    * whatever the called functions contain and whether they are defined before or after it.
    */
  private[programming] def callsBySignature(expression: BeExpression): BeExpression =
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

  /** The grader's title. */
  val description: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("ProtectedFunctionsGraderDescription")
  /** Feedback on a program keeping every locked part. */
  val passed: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("ProtectedFunctionsGraderPassed")
  /** Feedback on a program changing locked parts, `{functions}` standing for their list. */
  val failed: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("ProtectedFunctionsGraderFailed")
  /** Feedback on a program removing given functions or changing their parameters, `{functions}` standing for their list. */
  val missingFunctions: LanguageMapContentId = InteractionEditorLabel.ProgrammingEditor("ProtectedFunctionsGraderMissing")

  lazy val codec: WorkbookInteractionGrader.Codec[ProtectedFunctionsGrader] =
    WorkbookInteractionGrader.codec("ProtectedFunctionsGrader")
}
