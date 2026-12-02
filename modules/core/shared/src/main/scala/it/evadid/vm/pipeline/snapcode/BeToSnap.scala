package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.{Node, SnapElement}
import it.evadid.workbook.interactions.programming.state.snap.SnapNodes.{element, emptyElement, text}

import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasScript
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
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.SnapInputKind
import it.evadid.vm.pipeline.snapcode.SnapCustomBlockMerge.{CustomBlockPlan, CustomBlockPlans}

/**
 * The one writer of Snap: a `BeExpression` as a Snap/TurtleStitch project ([[document]], used by
 * [[it.evadid.vm.pipeline.ControllerPipelines.snapWriting]]). Live Snap edits persist `getProjectXML()` instead of going
 * through this path.
 *
 * Each function becomes a custom block ([[SnapCustomBlockMerge]]); calls take their `s` from the definition that is
 * emitted, which is the only way Snap resolves them (see [[SnapCustomBlockRules]]).
 */
object BeToSnap {
  /** `program` as a Snap document, with the meta information its structure implies ([[metaInformation]]).
    * @throws ProgrammingConversionException for programs without a Snap form
    */
  def document(program: it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage = it.evadid.core.datastructures.language.AppLanguage.English)
      : (SnapScalaModel.Document, it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation) = {
    it.evadid.vm.conversion.ConversionResult.converted(SnapExpressionSupport.validateSubset(program.expression))
    val spelling = SnapSpelling.of(program.expression, humanLanguage)
    (SnapScalaModel.Document(Vector(project(BeProgram(program.expression).fullProgram, spelling = spelling))),
      metaInformation(program.expression, program.availableDependencies, spelling))
  }


  /** The project of the mini program and of the empty program. */
  lazy val mini: SnapScalaModel.Document = SnapScalaModel.Document(Vector(project(BeProgram.miniProgram().fullProgram)))

  lazy val empty: SnapScalaModel.Document = SnapScalaModel.Document(Vector(project(BeStartProgram(None))))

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
  def metaInformation(program: BeExpression, dependencies: Set[it.evadid.vm.code.defining.BeDependency], spelling: SnapSpelling = SnapSpelling.universal)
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
      spelling.variable(name) -> VariableConfig(BeEntityName.fromCodeString(spelling.variable(name)), types.get(name).fold(BeDataType.AnyType)(kept), position)
    }.toMap
    val functions = collectFunctionDefs(expression).map { definition =>
      val parameters = definition.inputs.map(input => spelling.variable(SnapControlFlow.variableName(input)) -> input.variableType).filter((_, t) => SnapMetaHeader.keeps(t))
      val locals = blockLocals(definition, sceneVariables).toSet
      spelling.function(SnapExpressionSupport.pythonNameOf(definition)) -> FunctionConfig(parameters.toMap,
        definition.outputs.map(_.variableType).filter(SnapMetaHeader.keeps),
        SnapMetaHeader.variableTypes(definition.body.body).filter((name, t) => locals(name) && SnapMetaHeader.keeps(t))
          .map((name, t) => spelling.variable(name) -> t).toMap)
    }.toMap
    SnapStateMetaInformation(dependencies, variables, functions)
  }

  /** Snap starts a program with its green flag and keeps a program's variables in the project: the entry function
    * ([[it.evadid.vm.conversion.printing.EntryFunction]]) runs in the green flag script, and its variables become
    * project variables. The reader builds the entry function again from the green flag. Static members of a class of
    * static members only are `Owner.member` variables and blocks ([[SnapStaticMembers]]). The scene header holds the
    * program's meta information ([[metaInformation]], [[SnapMetaHeader]]).
    */
  def project(
      original: BeExpression,
      projectName: String = "fromBeExpression",
      canvasLayout: SnapCanvasLayout = SnapCanvasLayout.empty,
      newBlockCategory: SnapVocabulary.BlockCategory = SnapCustomBlockMerge.DefaultNewBlockCategory,
      spelling: SnapSpelling = SnapSpelling.universal
  ): SnapElement = {
    val program = SnapStaticMembers.flattened(original)
    val expression = lowered(program)
    // A block's variable of another name is its own script variable, which hides a project variable of the entry
    // function's of that name.
    val programVariables = ownVariables(program)
    val functionDefs = collectFunctionDefs(expression)
    val plans = SnapCustomBlockMerge.planFor(functionDefs, newBlockCategory, spelling)
    given RenderContext = RenderContext(plans, spelling = spelling)
    val scripts = scriptsFromExpression(expression, canvasLayout).map(renderScript)
    val sceneVariables = SnapControlFlow.declaredVariables(expression, includeFunctions = false)
    val globalVariables = renderGlobalVariables(sceneVariables, SnapMetaHeader.programVariables(expression).toMap, spelling)
    val blockDefinitions = renderBlockDefinitions(functionDefs, plans, programVariables) ++ SnapIntrinsicBlocks.definitions(expression)
    // The scene's code-mapping headers keep what Snap's variables and blocks cannot: places and types.
    val headers = element(SnapMetaHeader.Key)(text(SnapMetaHeader.write(metaInformation(original, Set.empty, spelling)))*)
    def list(id: String) = element("list", "struct" -> "atomic", "id" -> id)()
    val sprite = element("sprite", "name" -> "Sprite", "idx" -> "1", "x" -> "0", "y" -> "0", "heading" -> "90", "scale" -> "0.1",
      "volume" -> "100", "pan" -> "0", "rotation" -> "1", "draggable" -> "true", "hidden" -> "true", "costume" -> "0",
      "color" -> "0,0,0,1", "pen" -> "tip", "id" -> "13")(element("costumes")(list("14")), element("sounds")(list("15")),
      element("blocks")(), element("variables")(), element("scripts")(scripts*))
    val stage = element("stage", "name" -> "Stage", "width" -> "480", "height" -> "360", "costume" -> "0", "color" -> "255,255,255,1",
      "tempo" -> "60", "threadsafe" -> "false", "penlog" -> "false", "volume" -> "100", "pan" -> "0", "lines" -> "round",
      "ternary" -> "false", "hyperops" -> "true", "codify" -> "false", "inheritance" -> "true", "sublistIDs" -> "false", "id" -> "6")(
      element("costumes")(list("7")), element("sounds")(list("8")), element("variables")(), element("blocks")(), element("scripts")(),
      element("sprites", "select" -> "1")(sprite))
    val scene = element("scene", "name" -> projectName)((Vector(element("notes")()) ++ renderPalette(plans) ++ Vector(
      element("hidden")(), element("headers")(headers), element("code")(), element("blocks")(blockDefinitions*), element("primitives")(),
      stage, element("variables")(globalVariables*)))*)
    element("project", "name" -> projectName, "app" -> "TurtleStitch 2.11, http://www.turtlestitch.org", "version" -> "2")(
      element("notes")(), element("scenes", "select" -> "1")(scene), element("creator")(text("anonymous")*), element("origCreator")(),
      element("origName")())
  }

  /**
   * Rendering state: which definitions will exist, and — while rendering a definition
   * body — how that definition names its slots.
   */
  private final case class RenderContext(
      plans: CustomBlockPlans,
      parameterSlots: Map[String, String] = Map.empty,
      spelling: SnapSpelling = SnapSpelling.universal
  ) {
    def forDefinition(plan: CustomBlockPlan): RenderContext = copy(parameterSlots = plan.parameterSlots)

    /** A variable as the project shows it: a parameter as its definition's slot, any other one as `spelling` spells it. */
    def slotName(variableName: String): String = parameterSlots.getOrElse(variableName, spelling.variable(variableName))
  }

  private type Nodes = Vector[Node]

  private def block(selector: String)(inputs: Node*): SnapElement = element("block", "s" -> selector)(inputs*)
  private def literal(value: String): SnapElement = element("l")(text(value)*)
  private def option(value: String): SnapElement = element("l")(element("option")(text(value)*))
  private def script(body: Nodes): SnapElement = element("script")(body*)
  private def list(items: Nodes): SnapElement = element("list")(items*)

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
    case loop: BeForEach => 40 + estimatedHeight(loop.body.body.toList)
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
   * Every `def` in the program, nested ones hoisted, in source order.
   *
   * Snap has no nested definitions, so a `def` inside a loop or another `def` still
   * has to become a top-level `<block-definition>`; otherwise its calls would load
   * as `Undefined!`.
   */
  def collectFunctionDefs(expression: BeExpression): List[BeDefineFunction] = expression match
    case defn: BeDefineFunction => (if BeProgram.isUnusedCode(defn) then Nil else List(defn)) ++ collectFunctionDefs(defn.body)
    case seq: BeSequence => seq.body.toList.flatMap(collectFunctionDefs)
    case BeStartProgram(Some(seq)) => seq.body.toList.flatMap(collectFunctionDefs)
    case ifElse: BeIfElse => (ifElse.thenBody.body ++ ifElse.elseBody.body).toList.flatMap(collectFunctionDefs)
    case whileExpr: BeWhile => whileExpr.body.body.toList.flatMap(collectFunctionDefs)
    case repeat: BeRepeatNr => collectFunctionDefs(repeat.amount) ++ repeat.body.body.toList.flatMap(collectFunctionDefs)
    case forExpr: BeFor => forExpr.body.body.toList.flatMap(collectFunctionDefs)
    case loop: BeForEach => loop.body.body.toList.flatMap(collectFunctionDefs)
    case _ => Nil

  /** `<palette>` must list every category the definitions use, or `loadCustomBlocks` downgrades them to `other` and
    * they vanish from their palette tab.
    */
  private def renderPalette(plans: CustomBlockPlans): Nodes = {
    val names = plans.categories.map(_.xml).distinct.filterNot(SnapCustomBlockRules.BuiltInCategories.contains)
    Option.when(names.nonEmpty)(element("palette")(names.map(name => emptyElement("category", "name" -> name, "color" -> DefaultPaletteColor))*))
      .toVector
  }

  /** Snap's `variables` palette color, used for categories we invent. */
  private val DefaultPaletteColor = "243,118,29,1"

  private def renderBlockDefinitions(
      functionDefs: List[BeDefineFunction],
      plans: CustomBlockPlans,
      sceneVariables: Set[String]
  )(using context: RenderContext): Nodes =
    functionDefs
      .flatMap(defn => plans.get(SnapExpressionSupport.pythonNameOf(defn)).map(defn -> _))
      .map { (defn, plan) =>
        val bound = sceneVariables ++ defn.inputs.map(SnapControlFlow.variableName)
        val locals = SnapControlFlow.declaredVariables(defn.body, includeFunctions = false).map(_._1).filterNot(bound)
        val declarations = Option.when(locals.nonEmpty)(block("doDeclareVariables")(list(locals.map(context.spelling.variable).map { name =>
          if plan.slotNames.contains(name) then
            throw ProgrammingConversionException.unsupported(
              s"Snap cannot preserve the local variable '$name' in '${plan.pythonName}'.")
          literal(name)
        }.toVector))).toVector
        plan.definition(declarations ++ renderScriptBody(defn.body)(using context.forDefinition(plan)))
      }
      .toVector

  private def renderScript(script: ScriptOut)(using RenderContext): SnapElement =
    element("script", "x" -> script.x.toString, "y" -> script.y.toString)(script.statements.toVector.flatMap(renderStatement)*)

  private def renderStatement(expression: BeExpression)(using RenderContext): Nodes = expression match {
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ListRemoveAt) =>
      Vector(block("doDeleteFromList")(renderArgument(SnapControlFlow.listPosition(call.arguments.head)), renderArgument(call.target.receiver.get)))
    case call: BeFunctionCall => Vector(renderCall(call))
    case assign: BeAssignVariable => Vector(renderAssignment(assign))
    case variable: BeDefineVariable => variable.initValue.map(value => renderAssignment(BeAssignVariable(variable, value))).toVector
    case ifElse: BeIfElse => Vector(renderIfElse(ifElse))
    case whileExpr: BeWhile => Vector(renderDoUntil(whileExpr))
    case repeat: BeRepeatNr => Vector(renderRepeat(repeat))
    case forExpr: BeFor => renderDoFor(forExpr)
    case loop: BeForEach => Vector(block("doForEach")(literal(variableName(loop.variable)), renderArgument(loop.collection),
      script(renderScriptBody(loop.body))))
    case BeReturn(None) => Vector(block("doStopThis")(option("this block")))
    case BeReturn(Some(value)) => Vector(block("doReport")(renderReported(value)))
    case _ => Vector.empty
  }

  /** A reported truth value is a predicate input; any other value an ordinary reporter input. */
  private def renderReported(value: BeExpression)(using RenderContext): SnapElement = value match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(value)
    case call: BeFunctionCall if call.isOperator && value.staticInformationExpression.staticType == BeDataType.Boolean =>
      renderCondition(value)
    case _ => renderArgument(value)
  }

  private def renderAssignment(assign: BeAssignVariable)(using RenderContext): SnapElement = {
    val name = literal(variableName(assign.target))
    SnapControlFlow.changeVarAmount(assign) match {
      case Some(amount) => block("doChangeVar")(name, renderArgument(amount))
      case None => block("doSetVar")(name, renderArgument(assign.value))
    }
  }

  /** Project variables with their first literal value, else the default value of their type. */
  private def renderGlobalVariables(variables: List[(String, Option[String])], types: Map[String, BeDataType], spelling: SnapSpelling): Nodes =
    variables
      // Snap lists project variables by name; a fixed order keeps exports stable.
      .sortBy(_._1)
      .map { (name, initial) =>
        val value = initial match
          // Snap keeps a truth value as one, not as the text True or False.
          case Some(value @ ("True" | "False")) => element("bool")(text(value.toLowerCase)*)
          case Some(value) => SnapInputCodec.literal(SnapInputKind.String, value)
          case None => types.get(name) match
            case Some(BeDataType.Boolean) => element("bool")(text("false")*)
            case Some(BeDataType.String) => literal("")
            case _ => literal("0")
        element("variable", "name" -> spelling.variable(name))(value)
      }
      .toVector

  private def renderRepeat(repeat: BeRepeatNr)(using RenderContext): SnapElement =
    block("doRepeat")(renderArgument(repeat.amount), script(renderScriptBody(repeat.body)))

  /** Snap's `for` counts either way. A one-way loop (Python `range`, Java `for`) with computed bounds
    * runs only when its bounds point its way, so it is guarded by that comparison.
    */
  private def renderDoFor(forExpr: BeFor)(using RenderContext): Nodes = {
    val loop = block("doFor")(literal(variableName(forExpr.variable)), renderArgument(forExpr.start), renderArgument(forExpr.end),
      script(renderScriptBody(forExpr.body)))
    def number(value: BeExpression) = value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.toDoubleOption
      case _ => None
    }
    val comparison = forExpr.direction match {
      case BeFor.Direction.Up => Some("<=")
      case BeFor.Direction.Down => Some(">=")
      case BeFor.Direction.Either => None
    }
    (comparison, number(forExpr.start).zip(number(forExpr.end))) match {
      case (None, _) => Vector(loop)
      case (Some(operator), Some((start, end))) =>
        if (operator == "<=" && start <= end) || (operator == ">=" && start >= end) then Vector(loop) else Vector.empty
      case (Some(operator), None) =>
        val guard = SnapControlFlow.operatorCall(operator, List(forExpr.start, forExpr.end))
        Vector(block("doIf")(renderCondition(guard), script(Vector(loop)), list(Vector.empty)))
    }
  }

  private def renderIfElse(ifElse: BeIfElse)(using RenderContext): SnapElement = {
    val condition = renderCondition(ifElse.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None)))
    val thenBody = script(renderScriptBody(ifElse.thenBody))
    if ifElse.elseBody.body.isEmpty then block("doIf")(condition, thenBody, list(Vector.empty))
    else block("doIfElse")(condition, thenBody, script(renderScriptBody(ifElse.elseBody)))
  }

  private def renderDoUntil(whileExpr: BeWhile)(using RenderContext): SnapElement = {
    val snapCondition = SnapControlFlow.invertCondition(
      whileExpr.condition.body.headOption.getOrElse(BeUseValue(BeDataValueLiteral("True"), None))
    )
    block("doUntil")(renderCondition(snapCondition), script(renderScriptBody(whileExpr.body)))
  }

  private def renderScriptBody(sequence: BeSequence)(using RenderContext): Nodes =
    SnapExpressionSupport.scriptStatements(sequence.body.toList).toVector.flatMap(renderStatement)

  private def renderCall(call: BeFunctionCall)(using context: RenderContext): SnapElement = {
    if call.isOperator then renderOperator(call)
    else if it.evadid.vm.pipeline.intrinsics.TextIntrinsics.intrinsics.exists(call.funcDef.intrinsic.contains) then renderText(call)
    else if ListFunctionality.isListOperation(call.funcDef) then renderList(call)
    else renderOrdinaryCall(call)
  }

  private def renderOrdinaryCall(call: BeFunctionCall)(using context: RenderContext): SnapElement = {
    val selector = SnapExpressionSupport.snapSelectorOf(call)
    val arguments = call.arguments
    val kinds = SnapTurtleCatalog.inputKindsForSelector(selector)
    if SnapExpressionSupport.isPrimitiveSelector(selector) &&
        (TurtleCommand.isTurtleMethod(call.funcDef) ||
          context.plans.get(SnapExpressionSupport.pythonName(call)).isEmpty) then
      block(selector)(renderInputs(arguments, kinds)*)
    else
      val pythonName = SnapExpressionSupport.pythonName(call)
      val plan = context.plans.get(pythonName)
      val arity = plan.map(_.slotNames.size).getOrElse(arguments.size)
      val aligned = arguments.take(arity) ++ List.fill((arity - arguments.size).max(0))(
        BeUseValue(BeDataValueLiteral(""), None)
      )
      val spec = plan
        .map(_.callSpec)
        .getOrElse(SnapCustomBlockRules.blockSpecOfNewDefinition(
          SnapTurtleCatalog.customBlockSemanticSpec(pythonName, arguments.indices.toList.map(index => s"arg$index"))
        ))
      element("custom-block", "s" -> spec)(renderInputs(aligned, kinds)*)
  }

  private def renderText(call: BeFunctionCall)(using RenderContext): SnapElement = {
    val receiver = renderArgument(call.arguments.head)
    def attribute(name: String) = block("reportTextAttribute")(option(name), receiver)
    call.funcDef.intrinsic.get match {
      case BeIntrinsic.TextLength => attribute("length")
      case BeIntrinsic.TextUpper => attribute("upper case")
      case BeIntrinsic.TextLower => attribute("lower case")
      case BeIntrinsic.TextLetter => block("reportLetter")(renderArgument(SnapControlFlow.listPosition(call.arguments(1)), SnapInputKind.Numeric), receiver)
      case BeIntrinsic.TextSplit => SnapIntrinsicBlocks.call(BeIntrinsic.TextSplit, Seq(receiver, renderArgument(call.arguments(1))))
      case intrinsic => SnapIntrinsicBlocks.call(intrinsic, call.arguments.map(renderArgument(_)))
    }
  }

  /** Snap's list blocks. Snap counts positions from 1, so an index `i` shows as `i + 1` (and `n - 1` as `n`). */
  private def renderList(call: BeFunctionCall)(using RenderContext): SnapElement = {
    def items = renderArgument(call.target.receiver.get)
    def position(index: BeExpression) = renderArgument(SnapControlFlow.listPosition(index), SnapInputKind.Numeric)
    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.ListOf, values) => block("reportNewList")(list(values.map(renderArgument(_)).toVector))
      case (BeIntrinsic.ListFilled, Seq(length, value)) =>
        block("reportReshape")(renderArgument(value), list(Vector(renderArgument(length, SnapInputKind.Numeric))))
      case (BeIntrinsic.ListGet, Seq(index)) => block("reportListItem")(position(index), items)
      case (BeIntrinsic.ListSet, Seq(index, value)) => block("doReplaceInList")(position(index), items, renderArgument(value))
      case (BeIntrinsic.ListAppend, Seq(value)) => block("doAddToList")(renderArgument(value), items)
      case (BeIntrinsic.ListContains, Seq(item)) => block("reportListContainsItem")(items, renderArgument(item))
      case (BeIntrinsic.ListIndexOf, Seq(item)) => block("reportDifference")(block("reportListIndex")(renderArgument(item), items), literal("1"))
      case (BeIntrinsic.ListRemoveAt, Seq(index)) => SnapIntrinsicBlocks.call(BeIntrinsic.ListRemoveAt, Seq(items, renderArgument(index)))
      case (BeIntrinsic.ListInsert, Seq(index, item)) => block("doInsertInList")(renderArgument(item), position(index), items)
      case (BeIntrinsic.ListLength, Nil) => block("reportListAttribute")(option("length"), items)
      case (other, _) => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Arguments in their slots' kinds; slots the catalog does not know take text. */
  private def renderInputs(arguments: List[BeExpression], kinds: Seq[SnapInputKind])(using RenderContext): Nodes =
    arguments.zipWithIndex.map { (argument, index) =>
      renderArgument(argument, kinds.lift(index).getOrElse(SnapInputKind.String))
    }.toVector

  private def renderArgument(argument: BeExpression, kind: SnapInputKind = SnapInputKind.String)(using RenderContext): SnapElement =
    argument match {
      // A truth value outside a boolean slot is Snap's true/false reporter, not the text "True".
      case BeUseValue(BeDataValueLiteral("True" | "False"), _) if kind != SnapInputKind.Bool => renderCondition(argument)
      case BeUseValue(BeDataValueLiteral(value), _) => SnapInputCodec.literal(kind, value)
      case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
      case sequence: BeSequence => script(renderScriptBody(sequence))
      case call: BeFunctionCall if SnapControlFlow.isNumberWidening(call) => renderArgument(call.arguments.head, kind)
      case call: BeFunctionCall if SnapControlFlow.isToText(call) => renderJoin(call.arguments)
      case call: BeFunctionCall if SnapControlFlow.isMathReporter(call) => renderMath(call)
      case call: BeFunctionCall if call.isOperator => renderOperator(call)
      case call: BeFunctionCall => renderCall(call)
      case _ => literal("")
    }

  private def renderCondition(expression: BeExpression)(using RenderContext): SnapElement = expression match {
    case BeUseValue(BeDataValueLiteral("True"), _) => block("reportTrue")()
    case BeUseValue(BeDataValueLiteral("False"), _) => block("reportFalse")()
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => block("reportTrue")()
  }

  private def monadic(name: String, inner: Node): SnapElement = block("reportMonadic")(option(name), inner)

  /** `sqrt of value`, `pick random` over [0, 1) for `random()`, or `int(x)` as `sign of x × floor of (abs of x)`,
    * which truncates towards zero like `int`.
    */
  private def renderMath(call: BeFunctionCall)(using RenderContext): SnapElement =
    if SnapControlFlow.isTruncation(call) then {
      val value = renderConditionValue(call.arguments.head)
      block("reportVariadicProduct")(list(Vector(monadic("sign", value), monadic("floor", monadic("abs", value)))))
    }
    else if call.funcDef.intrinsic.contains(BeIntrinsic.Pi) then SnapIntrinsicBlocks.call(BeIntrinsic.Pi, Nil)
    else if call.funcDef.intrinsic.contains(BeIntrinsic.RoundHalfUp) then block("reportRound")(call.arguments.map(renderConditionValue)*)
    else if call.funcDef.intrinsic.contains(BeIntrinsic.RandomInteger) then block("reportRandom")(call.arguments.map(renderConditionValue)*)
    else if call.funcDef.intrinsic.contains(BeIntrinsic.Random) then
      block("reportRandom")(literal("0"), literal(SnapControlFlow.RandomUpperBound.toString))
    else block("reportMonadic")((option("sqrt") +: call.arguments.map(renderConditionValue))*)

  /** Snap's `join`, which converts its items to text; `str(value)` items are their value. */
  private def renderJoin(items: List[BeExpression])(using RenderContext): SnapElement =
    block("reportJoinWords")(list(items.toVector.flatMap {
      case call: BeFunctionCall if SnapControlFlow.isToText(call) => call.arguments.map(renderConditionValue)
      case item => Seq(renderConditionValue(item))
    }))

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

  private def renderOperator(call: BeFunctionCall)(using RenderContext): SnapElement = {
    val op = SnapControlFlow.operatorSymbol(call)
    val args = call.arguments
    if op == "%" || op == "fmod" then checkLiteralRemainder(op, args)
    op match {
      case "+" if SnapControlFlow.isTextJoin(call) => renderJoin(args)
      // Snap's difference reporter is binary; unary minus needs an explicit zero.
      case "-" if args.size == 1 => block("reportDifference")(literal("0"), renderConditionValue(args.head))
      case "not" => block("reportNot")(args.headOption.map(renderCondition).getOrElse(block("reportTrue")()))
      case "quotient" => block("reportQuotient")(args.map(renderConditionValue)*)
      case "fmod" =>
        val List(left, right) = args: @unchecked
        def absolute(arg: BeExpression) = monadic("abs", renderConditionValue(arg))
        block("reportVariadicProduct")(list(Vector(monadic("sign", renderConditionValue(left)),
          block("reportModulus")(absolute(left), absolute(right)))))
      case sym if SnapControlFlow.OperatorToSnapReporter.contains(sym) =>
        val reporter = SnapControlFlow.OperatorToSnapReporter(sym)
        val items = args.map(renderConditionValue).toVector
        reporter.kind match
          case SnapControlFlow.SnapReporterKind.Variadic => block(reporter.selector)(list(items))
          case SnapControlFlow.SnapReporterKind.Unary => block(reporter.selector)(args.headOption.map(renderCondition).toSeq*)
          case SnapControlFlow.SnapReporterKind.Binary | SnapControlFlow.SnapReporterKind.Literal => block(reporter.selector)(items*)
      case _ => block(SnapExpressionSupport.snapSelectorOf(call))(args.map(renderArgument(_))*)
    }
  }

  private def renderConditionValue(expression: BeExpression)(using RenderContext): SnapElement = expression match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(expression)
    case BeUseValue(BeDataValueLiteral(value), _) => literal(StringLiteral.content(value))
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall if SnapControlFlow.isToText(call) => renderJoin(call.arguments)
    case call: BeFunctionCall if SnapControlFlow.isMathReporter(call) => renderMath(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => literal("0")
  }

  private def renderVariableReporter(variable: BeDefineVariable)(using RenderContext): SnapElement =
    emptyElement("block", "var" -> variableName(variable))

  private def variableName(variable: BeDefineVariable)(using context: RenderContext): String =
    context.slotName(SnapControlFlow.variableName(variable))
}
