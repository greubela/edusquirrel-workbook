package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.FunctionNames
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.state.snap.SnapCanvasLayout
import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, SystemIntrinsics}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.BeProgram
import it.evadid.vm.code.controlStructures.{BeForEach, BeSequence}
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.modules.{DictFunctionality, RobotFunctionality, SetFunctionality}
import it.evadid.vm.types.BeDataType

/**
  * Turtle-subset Python ↔ Snap XML bridge for dual-mode editing.
  *
  * Python uses snake_case (`goto_x_y`); Snap selectors stay camelCase (`gotoXY`).
  * Successful apply writes Snap project XML. Layout is preserved when the caller
  * supplies matching previous script partitions.
  */
object SnapExpressionSupport {

  val AllowedSnapSelectors: Set[String] =
    SnapBlockCatalog.AllowedSnapSelectors ++
      SnapControlFlow.ControlSelectors ++
      SnapControlFlow.VariableSelectors ++
      SnapControlFlow.ConditionSelectors ++
      SnapControlFlow.ArithmeticSelectors +
      // `report` ends a reporter or predicate definition with its value.
      "doReport" + "doStopThis" +
      // `say/think … for … secs` print like `say/think`; `join` joins text.
      "doSayFor" + "doThinkFor" + "reportJoinWords" +
      // `sqrt of` and `pick random 0 to 0.99…` (see SnapControlFlow.RandomUpperBound); other options stop the conversion.
      "reportMonadic" + "reportRandom" + "reportRound" + "reportTextAttribute" + "reportLetter" + "reportTextSplit" +
      "reportUnicode" + "reportUnicodeAsLetter" + "reportListContainsItem" + "reportListIndex" + "doDeleteFromList" + "doInsertInList" +
      // Lists: new list, reshape (a list of n copies), item of, replace item, add and length of.
      "reportNewList" + "reportReshape" + "reportListItem" + "doReplaceInList" + "doAddToList" + "reportListAttribute" +
      // `for each item in list`.
      "doForEach"


  /** Whether Snap shows `expression` as blocks where it stands. A declaration without a value is a `script variables`
    * block where it stands when it is in `declaredInPlace` ([[declaredInPlace]]); else Snap's project variables declare it.
    */
  def isScriptStatement(expression: BeExpression, declaredInPlace: Seq[BeDefineVariable]): Boolean =
    expression match
      case _: BeDefineFunction => false
      case variable: BeDefineVariable => variable.initValue.nonEmpty || declaredInPlace.exists(_ eq variable)
      // Snap shows comments on blocks ([[holdsComments]]), not as statements of their own.
      case _: BeSingleLineComment => false
      // The green-flag hat is Snap execution metadata, not Python source.
      case call: BeFunctionCall => snapSelectorOf(call) != "receiveGo"
      case _ => true

  /** The declarations without a value in `program` that Snap shows where they stand, as `script variables`: those of
    * functions' locals (the entry function's included), compared by identity. The program's variables are project
    * variables, which hold a value from the start.
    */
  def declaredInPlace(program: BeExpression): Seq[BeDefineVariable] =
    program.subtree.collect { case function: BeDefineFunction if !BeProgram.isUnusedCode(function) => function }.toSeq
      .flatMap(_.body.subtree.collect { case sequence: BeSequence => sequence.body.collect {
        case variable: BeDefineVariable if variable.initValue.isEmpty => variable
      }
      }.flatten)
      .foldLeft(Vector.empty[BeDefineVariable])((found, variable) => if found.exists(_ eq variable) then found else found :+ variable)

  /** Whether Snap shows the comments before `statement`: on its first block, or on its block definition (the entry
    * function's on the green flag). Uncalled code is a script of its own and the entry function's call has no block.
    */
  def holdsComments(statement: BeExpression, declaredInPlace: Seq[BeDefineVariable]): Boolean = statement match
    case function: BeDefineFunction => !BeProgram.isUnusedCode(function)
    case other => isScriptStatement(other, declaredInPlace)

  /** The arity of each user function by its Python name, of overloads the largest: a call passes as many arguments as
    * its overload has parameters.
    */
  def collectUserFunctionArities(expression: BeExpression): Map[String, Int] =
    SnapControlFlow.definedFunctions(expression).map(defn => FunctionNames.defined(defn) -> defn.signature.inputs.size).filter(_._1.nonEmpty)
      .groupMapReduce(_._1)(_._2)(math.max)

  /**
    * Everything in `xml` that Python cannot represent, named so the message is actionable.
    *
    * Besides unknown primitive selectors this covers custom blocks: reporters, predicates,
    * hats, sprite-local definitions and script/upvar/variadic slots have no Python form,
    * and a call without a matching definition is already an `Undefined!` block in Snap.
    */
  def unsupportedSnapSelectors(xml: String): List[String] =
    SourceParsing.snap(xml).unsupportedSelectors.toTry.get


  def isPythonCompatibleXml(xml: String): Boolean =
    unsupportedSnapSelectors(xml).isEmpty

  def isPrimitiveSelector(selector: String): Boolean =
    AllowedSnapSelectors.contains(selector)

  def layoutMatches(layout: SnapCanvasLayout, totalStatements: Int): Boolean =
    !layout.isEmpty &&
      layout.scripts.map(_.callCount).sum == totalStatements &&
      layout.scripts.forall(_.callCount > 0)

  def topLevelStatements(expression: BeExpression): List[BeExpression] =
    SnapControlFlow.topLevelStatements(expression)

  /** Snap `<block s>` selector for this call: its palette block ([[paletteBlock]]), else its function's name. */
  def snapSelectorOf(call: BeFunctionCall): String = paletteBlock(call).getOrElse(FunctionNames.called(call))

  /** The palette block ([[SnapBlockCatalog]]) a call is: a built-in's ([[spelledBlock]]); a turtle operation's that
    * binding left unbound, as its arguments do not fit (`forward(1, 2)`), so that the block reports them; else the block
    * of its selector (`receiveGo`, `doWait`), as Snap's reading calls a block the table gives no meaning.
    */
  def paletteBlock(call: BeFunctionCall): Option[String] = spelledBlock(call)
    .orElse(TurtleOperations.named(FunctionNames.called(call)).flatMap(_.snap).map(_.selector))
    .orElse(Some(call.signature.name.getNameIn(English, NamingStyle.CamelCase)).filter(SnapBlockCatalog.primitiveBySnapSelector.contains))

  /** The block the intrinsic table spells for a built-in `call` (`turn`, `bubble`, `reportURL`); none for the
    * program's own functions.
    */
  def spelledBlock(call: BeFunctionCall): Option[String] = {
    val intrinsic = call.signature.intrinsic.collect {
      case output if SystemIntrinsics.sharedName.contains(output) => Seq(FunctionNames.called(call))
      case BeIntrinsic.Turtle => Seq("turtle", call.signature.universalName)
      case BeIntrinsic.Robot => Seq(RobotFunctionality.moduleName, call.signature.universalName)
      case _ => Seq(call.signature.universalName)
    }
    intrinsic.flatMap(IntrinsicSpellings.spelling(AppLanguage.SnapLanguage, _, call.arguments.size)).map(_.mkString("."))
  }

  /**
    * Python names that two `def`s of as many parameters would share once mapped onto Snap block specs.
    *
    * Snap resolves calls by spec, so two definitions with the same name and inputs would collapse
    * into one block and silently swallow the other's body; overloads differ in their inputs.
    */
  def duplicateFunctionNames(expression: BeExpression): List[String] =
    BeToSnap
      .collectFunctionDefs(expression)
      .groupBy(defn => FunctionNames.defined(defn) -> defn.signature.inputs.size)
      .collect { case ((name, _), occurrences) if occurrences.size > 1 => name }
      .toList
      .distinct
      .sorted

  /**
    * Accept only allow-listed top-level statements (comments / unsupported rejected).
    *
    * @return Right(statements) in program order, or Left(error)
    */

  /** Whether `expression`, its static-only classes flattened ([[SnapStaticMembers]]), has a Snap form. */
  def validateSubset(original: BeExpression): Either[UnsupportedReason, List[BeExpression]] =
    val expression = SnapStaticMembers.flattened(original)
    duplicateFunctionNames(expression) match
      case _ if usesSetsOrDictionaries(expression) =>
        Left(UnsupportedReason.SnapCollections)
      case Nil =>
        SnapControlFlow.validateStatements(topLevelStatements(expression), collectUserFunctionArities(expression))
      case names =>
        Left(UnsupportedReason.SnapBlockNames(names.mkString(", ")))

  /** Whether `expression` makes, changes or declares a set or a dictionary, which Snap has no blocks or types for. */
  private def usesSetsOrDictionaries(expression: BeExpression): Boolean = {
    def isSetOrDictionary(dataType: BeDataType) =
      dataType.isInstanceOf[BeDataType.SetType] || dataType.isInstanceOf[BeDataType.DictType]

    expression.subtree.exists {
      case call: BeFunctionCall => SetFunctionality.isSetOperation(call.signature) ||
        DictFunctionality.isDictOperation(call.signature)
      case variable: BeDefineVariable => isSetOrDictionary(variable.variableType)
      case function: BeDefineFunction => (function.signature.inputs ++ function.signature.output).exists(variable => isSetOrDictionary(variable.variableType))
      case loop: BeForEach => isSetOrDictionary(loop.collection.staticInformationExpression.staticType)
      case _ => false
    }
  }

  def hasSupportedStatements(expression: BeExpression): Boolean =
    SnapControlFlow.hasSupportedStatements(expression, collectUserFunctionArities(expression))
}
