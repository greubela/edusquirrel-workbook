package it.evadid.vm.conversion.expressionsnap

import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.snapxml.SnapXmlText

import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasScript
import it.evadid.workbook.interactions.programming.state.snap.SnapModuleBlocks
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary

import it.evadid.vm.conversion.snapexpression.SnapControlFlow
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.snapexpression.SnapInputCodec
import it.evadid.vm.conversion.snapexpression.SnapStaticMembers

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.{ListFunctionality, TextFunctionality}
import it.evadid.workbook.interactions.programming.state.snap.SnapLibraryBlocks
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.SnapInputKind
import it.evadid.vm.conversion.expressionsnap.SnapCustomBlockMerge.{CustomBlockPlan, CustomBlockPlans}

/**
 * BeExpression → Snap/TurtleStitch project XML: the Snap printer of the one BeExpression → Snap converter
 * ([[ExpressionToSnap]]). Live Snap edits persist `getProjectXML()` instead of going through this path.
 *
 * Each function becomes a custom block ([[SnapCustomBlockMerge]]); calls take their `s` from the definition that is
 * emitted, which is the only way Snap resolves them (see [[SnapCustomBlockRules]]).
 */
object SnapProjectXml {

  lazy val mini: String = toXml(BeProgram.miniProgram().fullProgram)

  lazy val empty: String = toXml(BeStartProgram(None))

  private def lowered(program: BeExpression): BeExpression = program match {
    case start: BeStartProgram => it.evadid.vm.conversion.printing.EntryFunction.lowered(start)
    case other => other
  }
  /** The program's own variables, before the entry function's become project variables too. */
  private def ownVariables(program: BeExpression): Set[String] = (program match {
    case start: BeStartProgram => SnapControlFlow.declaredVariables(it.evadid.vm.conversion.printing.EntryFunction.split(start)._1,
      includeFunctions = false)
    case other => SnapControlFlow.declaredVariables(other, includeFunctions = false)
  }).map(_._1).toSet
  /** A custom block's own variables: script variables and counters, not its inputs or the project's variables. */
  private def blockLocals(definition: BeDefineFunction, sceneVariables: Seq[String]): Seq[String] = {
    val bound = sceneVariables ++ definition.inputs.map(SnapControlFlow.variableName)
    SnapControlFlow.declaredVariables(definition.body, includeFunctions = false).map(_._1).filterNot(bound.contains)
  }

  /** The meta information `program`'s structure implies in Snap, which keeps every variable as a project variable and
    * has no types: each project variable's place (the program's, a local of `main`, a static member `Main.count`) and
    * type, and each custom block's parameter, result and own variable types, by Snap name.
    */
  def metaInformation(program: BeExpression, dependencies: Set[it.evadid.vm.code.defining.BeDependency])
      : it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation = {
    import it.evadid.workbook.interactions.programming.state.{FunctionConfig, SnapStateMetaInformation, VariableConfig, VariablePosition}
    def kept(dataType: BeDataType) = if SnapMetaHeader.keeps(dataType) then dataType else BeDataType.AnyType
    val expression = lowered(SnapStaticMembers.flattened(program))
    val own = ownVariables(SnapStaticMembers.flattened(program))
    val types = SnapMetaHeader.programVariables(expression).toMap
    val sceneVariables = SnapControlFlow.declaredVariables(expression, includeFunctions = false).map(_._1)
    val variables = sceneVariables.map { name =>
      val owner = Option(name.lastIndexOf('.')).filter(_ > 0).map(at => BeEntityName.fromCodeString(name.take(at)))
      val position = owner.map(VariablePosition.StaticOf(_)).getOrElse(
        if own(name) then VariablePosition.Program else VariablePosition.LocalOf(BeEntityName.fromCodeString("main")))
      name -> VariableConfig(BeEntityName.fromCodeString(name), types.get(name).fold(BeDataType.AnyType)(kept), position)
    }.toMap
    val functions = collectFunctionDefs(expression).map { definition =>
      val parameters = definition.inputs.map(input => SnapControlFlow.variableName(input) -> input.variableType).filter((_, t) => SnapMetaHeader.keeps(t))
      val locals = blockLocals(definition, sceneVariables).toSet
      SnapExpressionSupport.pythonNameOf(definition) -> FunctionConfig(parameters.toMap,
        definition.outputs.map(_.variableType).filter(SnapMetaHeader.keeps),
        SnapMetaHeader.variableTypes(definition.body.body).filter((name, t) => locals(name) && SnapMetaHeader.keeps(t)).toMap)
    }.toMap
    SnapStateMetaInformation(dependencies, variables, functions,
      it.evadid.vm.editing.BeProgramStructure.memberVisibilities(program).filter(_._2 != it.evadid.vm.code.defining.BeVisibility.Public) ++
        it.evadid.vm.editing.BeProgramStructure.classVisibilities(program).filter(_._2 != it.evadid.vm.code.defining.BeVisibility.Package))
  }

  /** Snap starts a program with its green flag and keeps a program's variables in the project: the entry function
    * ([[it.evadid.vm.conversion.printing.EntryFunction]]) runs in the green flag script, and its variables become
    * project variables. The reader builds the entry function again from the green flag. Static members of a class of
    * static members only are `Owner.member` variables and blocks ([[SnapStaticMembers]]). The scene header holds the
    * program's meta information ([[metaInformation]], [[SnapMetaHeader]]).
    */
  def toXml(
      original: BeExpression,
      projectName: String = "fromBeExpression",
      canvasLayout: SnapCanvasLayout = SnapCanvasLayout.empty,
      newBlockCategory: SnapVocabulary.BlockCategory = SnapCustomBlockMerge.DefaultNewBlockCategory
  ): String = {
    val program = SnapStaticMembers.flattened(original)
    val expression = lowered(program)
    // A block's variable of another name is its own script variable, which hides a project variable of the entry
    // function's of that name.
    val programVariables = ownVariables(program)
    val functionDefs = collectFunctionDefs(expression)
    val plans = SnapCustomBlockMerge.planFor(functionDefs, newBlockCategory)
    given RenderContext = RenderContext(plans)
    val scripts = scriptsFromExpression(expression, canvasLayout)
    val xmlScripts = if scripts.nonEmpty then scripts.map(renderScript).mkString else ""
    val moduleBlocks = SnapModuleBlocks.requiredBy(expression)
    val sceneVariables = SnapControlFlow.declaredVariables(expression, includeFunctions = false)
    val globalVariables = renderGlobalVariables(sceneVariables, SnapMetaHeader.programVariables(expression).toMap) + SnapModuleBlocks.variableXml(moduleBlocks)
    val blockDefinitions = renderBlockDefinitions(functionDefs, plans, programVariables) + moduleBlocks.map(_.definitionXml).mkString +
      SnapLibraryBlocks.requiredBy(expression).map(_.definitionXml).mkString
    val palette = renderPalette(plans)
    // The scene's code-mapping headers keep what Snap's variables and blocks cannot: places and types.
    val meta = SnapXmlText.escape(SnapMetaHeader.write(metaInformation(original, Set.empty)))
    val headers = s"<${SnapMetaHeader.Key}>$meta</${SnapMetaHeader.Key}>"

    s"""<project name="$projectName" app="TurtleStitch 2.11, http://www.turtlestitch.org" version="2"><notes></notes><scenes select="1"><scene name="$projectName"><notes></notes>$palette<hidden></hidden><headers>$headers</headers><code></code><blocks>$blockDefinitions</blocks><primitives></primitives><stage name="Stage" width="480" height="360" costume="0" color="255,255,255,1" tempo="60" threadsafe="false" penlog="false" volume="100" pan="0" lines="round" ternary="false" hyperops="true" codify="false" inheritance="true" sublistIDs="false" id="6"><costumes><list struct="atomic" id="7"></list></costumes><sounds><list struct="atomic" id="8"></list></sounds><variables></variables><blocks></blocks><scripts></scripts><sprites select="1"><sprite name="Sprite" idx="1" x="0" y="0" heading="90" scale="0.1" volume="100" pan="0" rotation="1" draggable="true" hidden="true" costume="0" color="0,0,0,1" pen="tip" id="13"><costumes><list struct="atomic" id="14"></list></costumes><sounds><list struct="atomic" id="15"></list></sounds><blocks></blocks><variables></variables><scripts>$xmlScripts</scripts></sprite></sprites></stage><variables>$globalVariables</variables></scene></scenes><creator>anonymous</creator><origCreator></origCreator><origName></origName></project>"""
  }

  /**
   * Rendering state: which definitions will exist, and — while rendering a definition
   * body — how that definition names its slots.
   */
  private final case class RenderContext(
      plans: CustomBlockPlans,
      parameterSlots: Map[String, String] = Map.empty
  ) {
    def forDefinition(plan: CustomBlockPlan): RenderContext = copy(parameterSlots = plan.parameterSlots)

    /** Python parameter names must be written as the slot names of their definition. */
    def slotName(variableName: String): String = parameterSlots.getOrElse(variableName, variableName)
  }

  private case class ScriptOut(x: Int, y: Int, statements: List[BeExpression])

  private def scriptsFromExpression(expression: BeExpression, layout: SnapCanvasLayout): List[ScriptOut] = {
    val body = expression match {
      case BeStartProgram(Some(sequence)) => sequence.body
      case BeStartProgram(None) => Nil
      case seq: BeSequence => seq.body
      case other => List(other)
    }

    val detached = body.collect { case function: BeDefineFunction if BeProgram.isUnusedCode(function) => function.body.body.toList }
      .filter(_.nonEmpty).toList
    val statements = SnapExpressionSupport.scriptStatements(body.toList)
    if detached.nonEmpty then scriptsWithDetached(statements, detached, layout.scripts.toList)
    // The green flag always marks the main program, even when it has no statements yet.
    else if statements.isEmpty then List(ScriptOut(156, 66, List(createReceiveGoCall())))
    else if layout.isEmpty || !layoutMatches(layout, statements.size) then
      List(ScriptOut(156, 66, createReceiveGoCall() :: statements))
    else
      splitByLayout(statements, layout.scripts.toList)
  }

  /**
   * The green-flag script plus one script per `unusedCode` function. A saved layout places them when its
   * green-flag call count and its detached scripts' call counts match; otherwise the detached scripts are
   * stacked below the main one.
   */
  private def scriptsWithDetached(
      statements: List[BeExpression],
      detached: List[List[BeExpression]],
      knownLayout: List[SnapCanvasScript]
  ): List[ScriptOut] =
    if knownLayout.filter(_.hasReceiveGo).map(_.callCount).sum == statements.size &&
        knownLayout.filterNot(_.hasReceiveGo).map(_.callCount) == detached.map(_.size) && knownLayout.nonEmpty then {
      val (scripts, _, _) = knownLayout.foldLeft((List.empty[ScriptOut], statements, detached)) {
        case ((scripts, startup, loose), script) =>
          if script.hasReceiveGo then
            val (chunk, rest) = startup.splitAt(script.callCount)
            (scripts :+ ScriptOut(script.x, script.y, createReceiveGoCall() :: chunk), rest, loose)
          else (scripts :+ ScriptOut(script.x, script.y, loose.head), startup, loose.tail)
      }
      scripts
    } else {
      val main = ScriptOut(156, 66, createReceiveGoCall() :: statements)
      val firstTop = math.max(240, main.y + estimatedHeight(main.statements) + StackedScriptGap)
      val tops = detached.scanLeft(firstTop)((top, body) => top + estimatedHeight(body) + StackedScriptGap)
      main :: detached.zip(tops).map((body, y) => ScriptOut(156, y, body))
    }

  private val StackedScriptGap = 30

  /** Rough script height for stacking detached scripts without a saved layout: Snap command blocks are
    * about 25 pixels tall, and C-shaped blocks add their body and a bottom arm.
    */
  private def estimatedHeight(statements: List[BeExpression]): Int = statements.map {
    case ifElse: BeIfElse => 50 + estimatedHeight(ifElse.thenBody.body.toList) + estimatedHeight(ifElse.elseBody.body.toList)
    case whileExpr: BeWhile => 40 + estimatedHeight(whileExpr.body.body.toList)
    case repeat: BeRepeatNr => 40 + estimatedHeight(repeat.body.body.toList)
    case forExpr: BeFor => 40 + estimatedHeight(forExpr.body.body.toList)
    case loop: it.evadid.vm.code.controlStructures.BeForEach => 40 + estimatedHeight(loop.body.body.toList)
    case _ => 25
  }.sum

  private def layoutMatches(layout: SnapCanvasLayout, totalStatements: Int): Boolean =
    layout.scripts.map(_.callCount).sum == totalStatements && layout.scripts.forall(_.callCount > 0)

  private def splitByLayout(statements: List[BeExpression], scripts: List[SnapCanvasScript]): List[ScriptOut] = {
    val (rendered, _) = scripts.foldLeft((List.empty[ScriptOut], statements)) { case ((done, remaining), script) =>
      val (chunk, rest) = remaining.splitAt(script.callCount)
      val scriptStatements =
        if script.hasReceiveGo then createReceiveGoCall() :: chunk
        else chunk
      (done :+ ScriptOut(script.x, script.y, scriptStatements), rest)
    }
    rendered
  }

  private def createReceiveGoCall(): BeFunctionCall = {
    val define = BeDefineFunction(
      inputs = Nil,
      outputs = None,
      body = BeExpression.pass,
      functionTypeInfo = BeDefineFunction.functionInfo(
        BeEntityName.fromUniversalNameInParts("receiveGo")
      )
    )
    BeFunctionCall.fromDefinition(define, Map.empty)
  }

  /**
   * Every `def` in the program, nested ones hoisted.
   *
   * Snap has no nested definitions, so a `def` inside a loop or another `def` still
   * has to become a top-level `<block-definition>`; otherwise its calls would load
   * as `Undefined!`.
   */
  def collectFunctionDefs(expression: BeExpression): List[BeDefineFunction] = {
    val found = List.newBuilder[BeDefineFunction]
    def walk(node: BeExpression): Unit = node match
      case defn: BeDefineFunction =>
        if !BeProgram.isUnusedCode(defn) then found += defn
        walk(defn.body)
      case seq: BeSequence => seq.body.foreach(walk)
      case BeStartProgram(Some(seq)) => seq.body.foreach(walk)
      case ifElse: BeIfElse =>
        ifElse.thenBody.body.foreach(walk)
        ifElse.elseBody.body.foreach(walk)
      case whileExpr: BeWhile => whileExpr.body.body.foreach(walk)
      case repeat: BeRepeatNr =>
        walk(repeat.amount)
        repeat.body.body.foreach(walk)
      case forExpr: BeFor => forExpr.body.body.foreach(walk)
      case loop: it.evadid.vm.code.controlStructures.BeForEach => loop.body.body.foreach(walk)
      case _ => ()
    walk(expression)
    found.result()
  }

  /** `<palette>` must list every category the definitions use, or `loadCustomBlocks` downgrades them to `other` and
    * they vanish from their palette tab.
    */
  private def renderPalette(plans: CustomBlockPlans): String = {
    val names = plans.categories.map(_.xml).distinct.filterNot(SnapCustomBlockRules.BuiltInCategories.contains)
    if names.isEmpty then ""
    else
      val categories = names.map { name =>
        val color = DefaultPaletteColor
        s"""<category name="${SnapXmlText.escape(name)}" color="${SnapXmlText.escape(color)}"/>"""
      }
      categories.mkString("<palette>", "", "</palette>")
  }

  /** Snap's `variables` palette color, used for categories we invent. */
  private val DefaultPaletteColor = "243,118,29,1"

  private def renderBlockDefinitions(
      functionDefs: List[BeDefineFunction],
      plans: CustomBlockPlans,
      sceneVariables: Set[String]
  )(using context: RenderContext): String =
    functionDefs
      .flatMap(defn => plans.get(SnapExpressionSupport.pythonNameOf(defn)).map(defn -> _))
      .map { (defn, plan) =>
        val bound = sceneVariables ++ defn.inputs.map(SnapControlFlow.variableName)
        val locals = SnapControlFlow.declaredVariables(defn.body, includeFunctions = false).map(_._1).filterNot(bound)
        val declarations = if locals.isEmpty then "" else {
          val names = locals.map { name =>
            if plan.slotNames.contains(name) then
              throw ProgrammingConversionException.unsupported(
                s"Snap cannot preserve the local variable '$name' in '${plan.pythonName}'.")
            s"<l>${SnapXmlText.escape(name)}</l>"
          }
          s"""<block s="doDeclareVariables"><list>${names.mkString}</list></block>"""
        }
        plan.toXml(declarations + renderScriptBody(defn.body)(using context.forDefinition(plan)))
      }
      .mkString

  private def renderScript(script: ScriptOut)(using RenderContext): String = {
    val blocks = script.statements.map(renderStatement).mkString
    s"""<script x="${script.x}" y="${script.y}">$blocks</script>"""
  }

  private def renderStatement(expression: BeExpression)(using RenderContext): String = expression match {
    case call: BeFunctionCall => renderCall(call)
    case assign: BeAssignVariable => renderAssignment(assign)
    case variable: BeDefineVariable => variable.initValue.map(value => renderAssignment(BeAssignVariable(variable, value))).getOrElse("")
    case ifElse: BeIfElse => renderIfElse(ifElse)
    case whileExpr: BeWhile => renderDoUntil(whileExpr)
    case repeat: BeRepeatNr => renderRepeat(repeat)
    case forExpr: BeFor => renderDoFor(forExpr)
    case loop: it.evadid.vm.code.controlStructures.BeForEach =>
      s"""<block s="doForEach"><l>${variableXmlName(loop.variable)}</l>${renderArgument(loop.list)}<script>${renderScriptBody(loop.body)}</script></block>"""
    case BeReturn(None) => """<block s="doStopThis"><l><option>this block</option></l></block>"""
    case BeReturn(Some(value)) => s"""<block s="doReport">${renderReported(value)}</block>"""
    case _ => ""
  }

  /** A reported truth value is a predicate input; any other value an ordinary reporter input. */
  private def renderReported(value: BeExpression)(using RenderContext): String = value match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(value)
    case call: BeFunctionCall if call.isOperator && value.staticInformationExpression.staticType == BeDataType.Boolean =>
      renderCondition(value)
    case _ => renderArgument(value)
  }

  private def renderAssignment(assign: BeAssignVariable)(using RenderContext): String = {
    val name = variableXmlName(assign.target)
    SnapControlFlow.changeVarAmount(assign) match {
      case Some(amount) =>
        s"""<block s="doChangeVar"><l>$name</l>${renderArgument(amount)}</block>"""
      case None =>
        s"""<block s="doSetVar"><l>$name</l>${renderArgument(assign.value)}</block>"""
    }
  }

  /** Project variables with their first literal value, else the default value of their type. */
  private def renderGlobalVariables(variables: List[(String, Option[String])], types: Map[String, BeDataType]): String =
    variables
      // Snap lists project variables by name; a fixed order keeps exports stable.
      .sortBy(_._1)
      .map { (name, literal) =>
        val valueXml = literal match
          // Snap keeps a truth value as one, not as the text True or False.
          case Some(value @ ("True" | "False")) => s"<bool>${value.toLowerCase}</bool>"
          case Some(value) => SnapInputCodec.renderLiteral(SnapInputKind.String, value)
          case None => types.get(name) match
            case Some(BeDataType.Boolean) => "<bool>false</bool>"
            case Some(BeDataType.String) => "<l></l>"
            case _ => "<l>0</l>"
        s"""<variable name="${SnapXmlText.escape(name)}">$valueXml</variable>"""
      }
      .mkString

  private def renderRepeat(repeat: BeRepeatNr)(using RenderContext): String = {
    val body = renderScriptBody(repeat.body)
    s"""<block s="doRepeat">${renderArgument(repeat.amount)}<script>$body</script></block>"""
  }

  /** Snap's `for` counts either way. A one-way loop (Python `range`, Java `for`) with computed bounds
    * runs only when its bounds point its way, so it is guarded by that comparison.
    */
  private def renderDoFor(forExpr: BeFor)(using RenderContext): String = {
    val name = variableXmlName(forExpr.variable)
    val body = renderScriptBody(forExpr.body)
    val loop = s"""<block s="doFor"><l>$name</l>${renderArgument(forExpr.start)}${renderArgument(forExpr.end)}<script>$body</script></block>"""
    def literal(value: BeExpression) = value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.toDoubleOption
      case _ => None
    }
    val comparison = forExpr.direction match {
      case BeFor.Direction.Up => Some("<=")
      case BeFor.Direction.Down => Some(">=")
      case BeFor.Direction.Either => None
    }
    (comparison, literal(forExpr.start).zip(literal(forExpr.end))) match {
      case (None, _) => loop
      case (Some(operator), Some((start, end))) =>
        if (operator == "<=" && start <= end) || (operator == ">=" && start >= end) then loop else ""
      case (Some(operator), None) =>
        val guard = SnapControlFlow.operatorCall(operator, List(forExpr.start, forExpr.end))
        s"""<block s="doIf">${renderCondition(guard)}<script>$loop</script><list></list></block>"""
    }
  }

  private def renderIfElse(ifElse: BeIfElse)(using RenderContext): String = {
    val condition = renderCondition(ifElse.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None)))
    val thenBody = renderScriptBody(ifElse.thenBody)
    if ifElse.elseBody.body.isEmpty then
      s"""<block s="doIf">$condition<script>$thenBody</script><list></list></block>"""
    else
      val elseBody = renderScriptBody(ifElse.elseBody)
      s"""<block s="doIfElse">$condition<script>$thenBody</script><script>$elseBody</script></block>"""
  }

  private def renderDoUntil(whileExpr: BeWhile)(using RenderContext): String = {
    val snapCondition = SnapControlFlow.invertCondition(
      whileExpr.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None))
    )
    val condition = renderCondition(snapCondition)
    val body = renderScriptBody(whileExpr.body)
    s"""<block s="doUntil">$condition<script>$body</script></block>"""
  }

  private def renderScriptBody(sequence: BeSequence)(using RenderContext): String =
    SnapExpressionSupport.scriptStatements(sequence.body.toList).map(renderStatement).mkString

  private def renderCall(call: BeFunctionCall)(using context: RenderContext): String = {
    if call.isOperator then renderOperator(call)
    else if ListFunctionality.isListOperation(call.funcDef) then renderList(call)
    else if TextFunctionality.isTextOperation(call.funcDef) then renderText(call)
    else SnapModuleBlocks.of(call.funcDef) match
      case Some(block) =>
        val inputXml = call.arguments.map(renderArgument(_, SnapInputKind.Numeric)).mkString
        s"""<custom-block s="${SnapXmlText.escape(block.blockSpec)}">$inputXml</custom-block>"""
      case None => renderOrdinaryCall(call)
  }

  private def renderOrdinaryCall(call: BeFunctionCall)(using context: RenderContext): String = {
    val selector = SnapExpressionSupport.snapSelectorOf(call)
    val arguments = call.arguments
    val kinds = SnapTurtleCatalog.inputKindsForSelector(selector)
    if SnapExpressionSupport.isPrimitiveSelector(selector) &&
        (TurtleCommand.isTurtleMethod(call.funcDef) ||
          context.plans.get(SnapExpressionSupport.pythonName(call)).isEmpty) then
      s"<block s=\"$selector\">${renderInputs(arguments, kinds)}</block>"
    else
      val pythonName = SnapExpressionSupport.pythonName(call)
      val plan = context.plans.get(pythonName)
      val arity = plan.map(_.slotNames.size).getOrElse(arguments.size)
      val aligned = arguments.take(arity) ++ List.fill((arity - arguments.size).max(0))(
        BeUseValue(BeDataValueLiteral(""), None)
      )
      val inputXml = renderInputs(aligned, kinds)
      val spec = plan
        .map(_.callSpec)
        .getOrElse(SnapCustomBlockRules.blockSpecOfNewDefinition(
          SnapTurtleCatalog.customBlockSemanticSpec(pythonName, arguments.indices.toList.map(index => s"arg$index"))
        ))
      s"""<custom-block s="${SnapXmlText.escape(spec)}">$inputXml</custom-block>"""
  }

  /** Snap's list blocks. Snap counts positions from 1, so an index `i` shows as `i + 1` (and `n - 1` as `n`). */
  private def renderList(call: BeFunctionCall)(using RenderContext): String = {
    def list = renderArgument(call.target.receiver.get)
    def position(index: BeExpression) = renderArgument(SnapControlFlow.listPosition(index), SnapInputKind.Numeric)
    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.ListOf, items) => s"""<block s="reportNewList"><list>${items.map(renderArgument(_)).mkString}</list></block>"""
      case (BeIntrinsic.ListFilled, Seq(length, value)) =>
        s"""<block s="reportReshape">${renderArgument(value)}<list>${renderArgument(length, SnapInputKind.Numeric)}</list></block>"""
      case (BeIntrinsic.ListGet, Seq(index)) => s"""<block s="reportListItem">${position(index)}$list</block>"""
      case (BeIntrinsic.ListSet, Seq(index, value)) => s"""<block s="doReplaceInList">${position(index)}$list${renderArgument(value)}</block>"""
      case (BeIntrinsic.ListAppend, Seq(value)) => s"""<block s="doAddToList">${renderArgument(value)}$list</block>"""
      case (BeIntrinsic.ListLength, Nil) => s"""<block s="reportListAttribute"><l><option>length</option></l>$list</block>"""
      case (BeIntrinsic.ListContains, Seq(value)) => s"""<block s="reportListContainsItem">$list${renderArgument(value)}</block>"""
      case (BeIntrinsic.ListIndexOf, Seq(value)) =>
        s"""<block s="reportDifference"><block s="reportListIndex">${renderArgument(value)}$list</block><l>1</l></block>"""
      case (BeIntrinsic.ListRemoveAt, Seq(index)) => s"""<block s="doDeleteFromList">${position(index)}$list</block>"""
      case (BeIntrinsic.ListInsert, Seq(index, value)) => s"""<block s="doInsertInList">${renderArgument(value)}${position(index)}$list</block>"""
      case (other, _) => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Snap's text reporters; a letter's position counts from 1. Trimming and searching are blocks the project defines. */
  private def renderText(call: BeFunctionCall)(using RenderContext): String = {
    def text = renderArgument(call.target.receiver.get)
    def attribute(option: String) = s"""<block s="reportTextAttribute"><l><option>$option</option></l>$text</block>"""
    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.TextLength, Nil) => attribute("length")
      case (BeIntrinsic.TextSplit, Seq(separator)) => s"""<block s="reportTextSplit">$text${renderArgument(separator)}</block>"""
      case (BeIntrinsic.TextUpperCase, Nil) => attribute("upper case")
      case (BeIntrinsic.TextLowerCase, Nil) => attribute("lower case")
      case (BeIntrinsic.TextLetter, Seq(index)) =>
        s"""<block s="reportLetter">${renderArgument(SnapControlFlow.listPosition(index), SnapInputKind.Numeric)}$text</block>"""
      case _ => renderLibraryBlock(call)
    }
  }

  /** A call of a block the project defines for a built-in ([[SnapLibraryBlocks]]). */
  private def renderLibraryBlock(call: BeFunctionCall)(using RenderContext): String = {
    val (block, inputs) = SnapLibraryBlocks.of(call).getOrElse(throw IllegalArgumentException(s"${call.funcDef.intrinsic} has no Snap block"))
    s"""<custom-block s="${SnapXmlText.escape(block.blockSpec)}">${inputs.map(renderArgument(_)).mkString}</custom-block>"""
  }

  /** Arguments in their slots' kinds; slots the catalog does not know take text. */
  private def renderInputs(arguments: List[BeExpression], kinds: Seq[SnapInputKind])(using RenderContext): String =
    arguments.zipWithIndex.map { (argument, index) =>
      renderArgument(argument, kinds.lift(index).getOrElse(SnapInputKind.String))
    }.mkString

  private def renderArgument(argument: BeExpression, kind: SnapInputKind = SnapInputKind.String)(using
      RenderContext
  ): String = argument match {
    // A truth value outside a boolean slot is Snap's true/false reporter, not the text "True".
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) if kind != SnapInputKind.Bool => renderCondition(argument)
    case BeUseValue(BeDataValueLiteral(value), _) => SnapInputCodec.renderLiteral(kind, value)
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case sequence: BeSequence => s"<script>${renderScriptBody(sequence)}</script>"
    case call: BeFunctionCall if SnapControlFlow.isToText(call) => renderJoin(call.arguments)
    case call: BeFunctionCall if SnapControlFlow.isMathReporter(call) => renderMath(call)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => "<l></l>"
  }

  private def renderCondition(expression: BeExpression)(using RenderContext): String = expression match {
    case BeUseValue(BeDataValueLiteral("True"), _) => """<block s="reportTrue"></block>"""
    case BeUseValue(BeDataValueLiteral("False"), _) => """<block s="reportFalse"></block>"""
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => """<block s="reportTrue"></block>"""
  }

  /** `sqrt of value`, `pick random` over [0, 1) for `random()`, or `int(x)` as `sign of x × floor of (abs of x)`,
    * which truncates towards zero like `int`.
    */
  private def renderMath(call: BeFunctionCall)(using RenderContext): String =
    if SnapControlFlow.isTruncation(call) then {
      def monadic(name: String, inner: String) = s"""<block s="reportMonadic"><l><option>$name</option></l>$inner</block>"""
      val value = renderConditionValue(call.arguments.head)
      s"""<block s="reportVariadicProduct"><list>${monadic("sign", value)}${monadic("floor", monadic("abs", value))}</list></block>"""
    }
    else call.funcDef.intrinsic.get match {
      case BeIntrinsic.Random => s"""<block s="reportRandom"><l>0</l><l>${SnapControlFlow.RandomUpperBound}</l></block>"""
      case BeIntrinsic.RandomInteger => s"""<block s="reportRandom">${call.arguments.map(renderConditionValue).mkString}</block>"""
      case BeIntrinsic.Absolute => s"""<block s="reportMonadic"><l><option>abs</option></l>${call.arguments.map(renderConditionValue).mkString}</block>"""
      case BeIntrinsic.Maximum => s"""<block s="reportVariadicMax"><list>${call.arguments.map(renderConditionValue).mkString}</list></block>"""
      case BeIntrinsic.Minimum => s"""<block s="reportVariadicMin"><list>${call.arguments.map(renderConditionValue).mkString}</list></block>"""
      case BeIntrinsic.RoundHalfUp => s"""<block s="reportRound">${call.arguments.map(renderConditionValue).mkString}</block>"""
      case BeIntrinsic.Pi => renderLibraryBlock(call)
      case _ => s"""<block s="reportMonadic"><l><option>sqrt</option></l>${call.arguments.map(renderConditionValue).mkString}</block>"""
    }

  /** Snap's `join`, which converts its items to text; `str(value)` items are their value. */
  private def renderJoin(items: List[BeExpression])(using RenderContext): String =
    s"""<block s="reportJoinWords"><list>${items.map {
      case call: BeFunctionCall if SnapControlFlow.isToText(call) => call.arguments.map(renderConditionValue).mkString
      case item => renderConditionValue(item)
    }.mkString}</list></block>"""

  private def checkLiteralRemainder(symbol: String, args: List[BeExpression]): Unit = {
    def number(value: BeExpression): Option[Double] = value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.toDoubleOption
      case call: BeFunctionCall if call.isOperator && SnapControlFlow.operatorSymbol(call) == "-" && call.arguments.size == 1 =>
        number(call.arguments.head).map(-_)
      case _ => None
    }
    for left <- args.headOption.flatMap(number); right <- args.lift(1).flatMap(number) do {
      val rest = left % right
      val signed = symbol == "fmod"
      val expected = if signed then rest else if rest == 0 then math.copySign(0.0, right)
        else if (rest < 0) == (right < 0) then rest else rest + right
      def snapModulo(a: Double, b: Double) = ((a % b) + b) % b
      val actual = if signed then math.signum(left) * snapModulo(left.abs, right.abs) else snapModulo(left, right)
      if right == 0 || java.lang.Double.compare(expected, actual) != 0 then
        throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(s"Snap cannot represent the remainder of $left and $right exactly.")
    }
  }

  private def renderOperator(call: BeFunctionCall)(using RenderContext): String = {
    val op = SnapControlFlow.operatorSymbol(call)
    val args = call.arguments
    if op == "%" || op == "fmod" then checkLiteralRemainder(op, args)
    op match {
      case "+" if SnapControlFlow.isTextJoin(call) => renderJoin(args)
      case "-" if args.size == 1 =>
        // Snap's difference reporter is binary; unary minus needs an explicit zero.
        s"""<block s="reportDifference"><l>0</l>${renderConditionValue(args.head)}</block>"""
      case "not" =>
        val inner = args.headOption.map(renderCondition).getOrElse("""<block s="reportTrue"></block>""")
        s"""<block s="reportNot">$inner</block>"""
      case "quotient" =>
        s"""<block s="reportQuotient">${args.map(renderConditionValue).mkString}</block>"""
      case "fmod" =>
        val List(left, right) = args: @unchecked
        def monadic(name: String, arg: BeExpression) =
          s"""<block s="reportMonadic"><l><option>$name</option></l>${renderConditionValue(arg)}</block>"""
        val magnitude = s"""<block s="reportModulus">${monadic("abs", left)}${monadic("abs", right)}</block>"""
        s"""<block s="reportVariadicProduct"><list>${monadic("sign", left)}$magnitude</list></block>"""
      case sym if SnapControlFlow.OperatorToSnapReporter.contains(sym) =>
        val reporter = SnapControlFlow.OperatorToSnapReporter(sym)
        val items = args.map(renderConditionValue).mkString
        reporter.kind match
          case SnapControlFlow.SnapReporterKind.Variadic =>
            s"""<block s="${reporter.selector}"><list>$items</list></block>"""
          case SnapControlFlow.SnapReporterKind.Unary =>
            s"""<block s="${reporter.selector}">${args.headOption.map(renderCondition).getOrElse("")}</block>"""
          case SnapControlFlow.SnapReporterKind.Binary | SnapControlFlow.SnapReporterKind.Literal =>
            s"""<block s="${reporter.selector}">$items</block>"""
      case _ =>
        val selector = SnapExpressionSupport.snapSelectorOf(call)
        val inputXml = args.map(arg => renderArgument(arg)).mkString
        s"<block s=\"$selector\">$inputXml</block>"
    }
  }

  private def renderConditionValue(expression: BeExpression)(using RenderContext): String = expression match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(expression)
    case BeUseValue(BeDataValueLiteral(value), _) => s"<l>${SnapXmlText.escape(StringLiteral.content(value))}</l>"
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall if SnapControlFlow.isToText(call) => renderJoin(call.arguments)
    case call: BeFunctionCall if SnapControlFlow.isMathReporter(call) => renderMath(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => "<l>0</l>"
  }

  private def renderVariableReporter(variable: BeDefineVariable)(using RenderContext): String =
    s"""<block var="${variableXmlName(variable)}"/>"""

  private def variableXmlName(variable: BeDefineVariable)(using context: RenderContext): String =
    SnapXmlText.escape(context.slotName(SnapControlFlow.variableName(variable)))
}
