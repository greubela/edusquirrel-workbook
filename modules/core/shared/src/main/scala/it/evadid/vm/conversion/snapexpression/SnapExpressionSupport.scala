package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.snapcode.SnapToNeutral
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.NamingStyle

/**
 * Turtle-subset Python ↔ Snap XML bridge for dual-mode editing.
 *
 * Python uses snake_case (`goto_x_y`); Snap selectors stay camelCase (`gotoXY`).
 * Successful apply writes Snap project XML. Layout is preserved when the caller
 * supplies matching previous script partitions.
 */
object SnapExpressionSupport {

  val AllowedSnapSelectors: Set[String] =
    SnapTurtleCatalog.AllowedSnapSelectors ++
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
      "reportListContainsItem" + "reportListIndex" + "doDeleteFromList" + "doInsertInList" +
      // Lists: new list, reshape (a list of n copies), item of, replace item, add and length of.
      "reportNewList" + "reportReshape" + "reportListItem" + "doReplaceInList" + "doAddToList" + "reportListAttribute" +
      // `for each item in list`.
      "doForEach"


  def isScriptStatement(expression: BeExpression): Boolean =
    expression match
      case _: BeDefineFunction => false
      case variable: BeDefineVariable => variable.initValue.nonEmpty
      // Snap scripts have no comment statements; ConversionResult reports that comments are dropped.
      case _: it.evadid.vm.code.errors.BeSingleLineComment => false
      // The green-flag hat is Snap execution metadata, not Python source.
      case call: BeFunctionCall => snapSelectorOf(call) != "receiveGo"
      case _ => true

  def scriptStatements(expressions: List[BeExpression]): List[BeExpression] =
    expressions.filter(isScriptStatement)

  def scriptStatementCount(expressions: List[BeExpression]): Int =
    scriptStatements(expressions).size

  def collectUserFunctionArities(expression: BeExpression): Map[String, Int] = {
    import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
    def all(nodes: Iterable[BeExpression], arities: Map[String, Int]): Map[String, Int] =
      nodes.foldLeft(arities)((done, node) => walk(node, done))
    def walk(node: BeExpression, arities: Map[String, Int]): Map[String, Int] = node match
      case defn: BeDefineFunction =>
        val name = pythonNameOf(defn)
        walk(defn.body, if name.nonEmpty then arities.updated(name, defn.inputs.size) else arities)
      case seq: BeSequence => all(seq.body, arities)
      case start: it.evadid.vm.code.others.BeStartProgram => all(start.startSequence.toList.flatMap(_.body), arities)
      case ifElse: BeIfElse => all(ifElse.thenBody.body ++ ifElse.elseBody.body, arities)
      case whileExpr: BeWhile => all(whileExpr.body.body, arities)
      case repeat: BeRepeatNr => all(repeat.body.body, walk(repeat.amount, arities))
      case forExpr: BeFor => all(forExpr.body.body, arities)
      case loop: BeForEach => all(loop.body.body, walk(loop.collection, arities))
      case _ => arities
    walk(expression, Map.empty)
  }

  /**
   * Everything in `xml` that Python cannot represent, named so the message is actionable.
   *
   * Besides unknown primitive selectors this covers custom blocks: reporters, predicates,
   * hats, sprite-local definitions and script/upvar/variadic slots have no Python form,
   * and a call without a matching definition is already an `Undefined!` block in Snap.
   */
  def unsupportedSnapSelectors(xml: String): List[String] =
    SourceParsing.parse(xml, SourceLanguage.Snap).unsupportedSelectors.toTry.get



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

  /** Python / SnakeCase name used in printed code and allow-list checks. */
  def pythonName(call: BeFunctionCall): String =
    if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.Print) then "print"
    else if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.PrintErr) then "print_to_err"
    else call.funcDef.functionTypeInfo.displayName
      .getNameIn(AppLanguage.English, NamingStyle.SnakeCase)
      .trim

  def pythonNameOf(defn: BeDefineFunction): String =
    defn.functionTypeInfo.displayName.getNameIn(AppLanguage.English, NamingStyle.SnakeCase).trim

  /** Snap `<block s>` selector for this call (maps Python snake_case → Snap id). */
  def snapSelectorOf(call: BeFunctionCall): String =
    SnapTurtleCatalog.snapSelectorByPythonName.getOrElse(pythonName(call), pythonName(call))

  /** Definition spec for a block this module creates from a Python `def`. */
  def customBlockSemanticSpecOf(defn: BeDefineFunction): String =
    SnapTurtleCatalog.customBlockSemanticSpec(
      pythonNameOf(defn),
      defn.inputs.map(SnapControlFlow.variableName)
    )

  /**
   * Python names that two `def`s would share once mapped onto Snap block specs.
   *
   * Snap resolves calls by spec, so two definitions with the same name would collapse
   * into one block and silently swallow the other's body.
   */
  def duplicateFunctionNames(expression: BeExpression): List[String] =
    BeToSnap
      .collectFunctionDefs(expression)
      .map(pythonNameOf)
      .groupBy(identity)
      .collect { case (name, occurrences) if occurrences.size > 1 => name }
      .toList
      .sorted

  /**
   * Accept only allow-listed top-level statements (comments / unsupported rejected).
   * @return Right(statements) in program order, or Left(error)
   */
  /** Whether `expression`, its static-only classes flattened ([[SnapStaticMembers]]), has a Snap form. */
  def validateSubset(original: BeExpression): Either[String, List[BeExpression]] =
    val expression = SnapStaticMembers.flattened(original)
    duplicateFunctionNames(expression) match
      case _ if usesSetsOrDictionaries(expression) =>
        Left("Snap has no sets or dictionaries; programs that use them cannot be converted to Snap.")
      case Nil =>
        SnapControlFlow.validateStatements(topLevelStatements(expression), collectUserFunctionArities(expression))
      case names =>
        Left(s"Two block definitions would share the name(s): ${names.mkString(", ")}")

  /** Whether `expression` makes, changes or declares a set or a dictionary, which Snap has no blocks or types for. */
  private def usesSetsOrDictionaries(expression: BeExpression): Boolean = {
    def isSetOrDictionary(dataType: it.evadid.vm.types.BeDataType) =
      dataType.isInstanceOf[it.evadid.vm.types.BeDataType.SetType] || dataType.isInstanceOf[it.evadid.vm.types.BeDataType.DictType]
    expression.subtree.exists {
      case call: BeFunctionCall => it.evadid.vm.modules.SetFunctionality.isSetOperation(call.funcDef) ||
        it.evadid.vm.modules.DictFunctionality.isDictOperation(call.funcDef)
      case variable: BeDefineVariable => isSetOrDictionary(variable.variableType)
      case function: BeDefineFunction => (function.inputs ++ function.outputs).exists(variable => isSetOrDictionary(variable.variableType))
      case loop: it.evadid.vm.code.controlStructures.BeForEach => isSetOrDictionary(loop.collection.staticInformationExpression.staticType)
      case _ => false
    }
  }

  def hasSupportedStatements(expression: BeExpression): Boolean =
    SnapControlFlow.hasSupportedStatements(expression, collectUserFunctionArities(expression))
}
