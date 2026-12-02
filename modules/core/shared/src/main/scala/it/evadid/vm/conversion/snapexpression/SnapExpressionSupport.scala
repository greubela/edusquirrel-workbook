package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.pipeline.snapcode.SnapToNeutral
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog
import it.evadid.vm.pipeline.snapcode.BeToSnap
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
    val arities = scala.collection.mutable.LinkedHashMap.empty[String, Int]
    def walk(node: BeExpression): Unit = node match
      case defn: BeDefineFunction =>
        val name = pythonNameOf(defn)
        if name.nonEmpty then arities += name -> defn.inputs.size
        walk(defn.body)
      case seq: it.evadid.vm.code.controlStructures.BeSequence =>
        seq.body.foreach(walk)
      case start: it.evadid.vm.code.others.BeStartProgram =>
        start.startSequence.foreach(_.body.foreach(walk))
      case ifElse: it.evadid.vm.code.controlStructures.BeIfElse =>
        ifElse.thenBody.body.foreach(walk)
        ifElse.elseBody.body.foreach(walk)
      case whileExpr: it.evadid.vm.code.controlStructures.BeWhile =>
        whileExpr.body.body.foreach(walk)
      case repeat: it.evadid.vm.code.controlStructures.BeRepeatNr =>
        walk(repeat.amount)
        repeat.body.body.foreach(walk)
      case forExpr: it.evadid.vm.code.controlStructures.BeFor =>
        forExpr.body.body.foreach(walk)
      case loop: it.evadid.vm.code.controlStructures.BeForEach =>
        walk(loop.collection)
        loop.body.body.foreach(walk)
      case _ => ()
    walk(expression)
    arities.toMap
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

  /** Primitive blocks outside the supported set, and custom blocks Python cannot express. */
  def unsupportedSnapSelectors(document: it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.Document,
      project: TurtleStitchProgramModel.Project): List[String] = {
    val semanticProject = it.evadid.vm.pipeline.snapcode.SnapToNeutral.withoutIntrinsicHelpers(project)
    val fromBlocks = semanticProject.allBlocks.toList.collect {
      case TurtleStitchProgramModel.PrimitiveBlock(Some("doStopThis"), _, inputs, _)
          if inputs != Vector(TurtleStitchProgramModel.Literal("this block")) =>
        "stop: only 'this block' has a function-return representation"
      case TurtleStitchProgramModel.PrimitiveBlock(Some(selector), _, _, _) if !AllowedSnapSelectors.contains(selector) => selector
    } ++ semanticProject.unreadBlocks.map(block => s"'$block' outside a script")
    val definitionProblems = SnapCustomBlockRules.allDefinitions(document).flatMap(_.pythonIncompatibility)
    val undefinedCalls =
      SnapCustomBlockRules.obsoleteCalls(document, Nil).map(call => s"'${call.spec}' has no matching block definition")
    (fromBlocks ++ definitionProblems ++ undefinedCalls).distinct
  }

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
