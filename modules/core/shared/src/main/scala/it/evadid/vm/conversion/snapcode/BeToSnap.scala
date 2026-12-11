package it.evadid.vm.conversion.snapcode

import it.evadid.vm.modules.TurtleFunctionality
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

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.{BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.SnapInputKind

/**
 * The one writer of Snap: a `BeExpression` as a Snap/TurtleStitch project ([[document]], used by
 * [[SnapWriter.document]]). Live Snap edits persist `getProjectXML()` instead of going
 * through this path.
 *
 * Each function becomes a custom block ([[SnapRendering.planFor]]); calls take their `s` from the definition that is
 * emitted, which is the only way Snap resolves them (see [[SnapCustomBlockRules]]).
 */
object BeToSnap {
  import SnapRendering.*
  import SnapReporters.*

  /** `program` as a Snap document, with the meta information its structure implies ([[metaInformation]]).
    * @throws ProgrammingConversionException for programs without a Snap form
    */
  def document(program: it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage = it.evadid.core.datastructures.language.AppLanguage.English)
      : (SnapScalaModel.Document, it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation) = {
    SnapExpressionSupport.validateSubset(program.expression).left.foreach(message => throw ProgrammingConversionException.unsupported(message))
    val spelling = SnapSpelling.of(program.expression, humanLanguage)
    (SnapScalaModel.Document(Vector(project(BeProgram(program.expression).fullProgram, spelling = spelling,
      dependencies = program.availableDependencies, humanLanguage = humanLanguage))),
      metaInformation(program.expression, program.availableDependencies, spelling))
  }


  /** The project of the mini program, which draws with the turtle library its header names, and of the empty program. */
  lazy val mini: SnapScalaModel.Document = SnapScalaModel.Document(Vector(project(BeProgram.miniProgram().fullProgram,
    dependencies = Set(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle))))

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
    val definitions = collectFunctionDefs(expression)
    val overloaded = definitions.groupBy(SnapExpressionSupport.pythonNameOf).collect {
      case (name, group) if group.map(_.inputs.size).distinct.size > 1 => name
    }.toSet
    val functions = definitions.map { definition =>
      val parameters = definition.inputs.map(input => spelling.variable(SnapControlFlow.variableName(input)) -> input.variableType).filter((_, t) => SnapMetaHeader.keeps(t))
      val locals = blockLocals(definition, sceneVariables).toSet
      val name = SnapExpressionSupport.pythonNameOf(definition)
      SnapMetaHeader.functionKey(spelling.function(name), definition.inputs.size, overloaded(name)) -> FunctionConfig(parameters.toMap,
        definition.outputs.map(_.variableType).filter(SnapMetaHeader.keeps),
        SnapMetaHeader.variableTypes(definition.body.body).filter((name, t) => locals(name) && SnapMetaHeader.keeps(t))
          .map((name, t) => spelling.variable(name) -> t).toMap)
    }.toMap
    // Snap shows no visibility: what is not the default (package-private classes, public members) is kept.
    val visibilities = it.evadid.vm.code.defining.BeVisibility.ofMembers(program).filter(_._2 != it.evadid.vm.code.defining.BeVisibility.Public) ++
      it.evadid.vm.code.defining.BeVisibility.ofClasses(program).filter(_._2 != it.evadid.vm.code.defining.BeVisibility.Package)
    SnapStateMetaInformation(dependencies, variables, functions, visibilities)
  }

  /** Snap starts a program with its green flag and keeps a program's variables in the project: the entry function
    * ([[it.evadid.vm.conversion.printing.EntryFunction]]) runs in the green flag script, and its variables become
    * project variables. The reader builds the entry function again from the green flag. Static members of a class of
    * static members only are `Owner.member` variables and blocks ([[SnapStaticMembers]]). The scene header holds the
    * program's meta information with `dependencies` ([[metaInformation]], [[SnapMetaHeader]]).
    */
  def project(
      original: BeExpression,
      projectName: String = "fromBeExpression",
      canvasLayout: SnapCanvasLayout = SnapCanvasLayout.empty,
      newBlockCategory: SnapVocabulary.BlockCategory = SnapRendering.DefaultNewBlockCategory,
      spelling: SnapSpelling = SnapSpelling.universal,
      dependencies: Set[it.evadid.vm.code.defining.BeDependency] = Set.empty,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage = it.evadid.core.datastructures.language.AppLanguage.English
  ): SnapElement = {
    val program = SnapStaticMembers.flattened(original)
    val (entryComments, withoutEntryComments) = this.entryComments(program)
    val expression = lowered(withoutEntryComments)
    // A block's variable of another name is its own script variable, which hides a project variable of the entry
    // function's of that name.
    val programVariables = ownVariables(program)
    val functionDefs = collectFunctionDefs(expression)
    val plans = planFor(functionDefs, newBlockCategory, spelling)
    val declaredInPlace = SnapExpressionSupport.declaredInPlace(program)
    given RenderContext = RenderContext(plans, spelling = spelling, humanLanguage = humanLanguage, declaredInPlace = declaredInPlace)
    val scripts = scriptsFromExpression(expression, canvasLayout, entryComments.map(commentText)).map(renderScript)
    val sceneVariables = SnapControlFlow.declaredVariables(expression, includeFunctions = false)
    // The entry function's locals declared without a value are its script variables, not project variables.
    val entryScriptVariables = (program match {
      case start: BeStartProgram => it.evadid.vm.conversion.printing.EntryFunction.of(start).toSeq.flatMap { entry =>
        val inEntry = entry.subtree
        declaredInPlace.filter(variable => inEntry.exists(_ eq variable))
      }
      case _ => Nil
    }).map(SnapControlFlow.variableName).filterNot(programVariables).toSet
    val globalVariables = renderGlobalVariables(sceneVariables.filterNot((name, _) => entryScriptVariables(name)),
      SnapMetaHeader.programVariables(expression).toMap, spelling)
    val blockDefinitions = renderBlockDefinitions(functionDefs, plans, programVariables, definitionComments(expression)) ++
      SnapIntrinsicBlocks.definitions(expression)
    // The scene's code-mapping headers keep what Snap's variables and blocks cannot: libraries, places and types.
    val headers = element(SnapMetaHeader.Key)(text(SnapMetaHeader.write(metaInformation(original, dependencies, spelling)))*)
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

  /** A statement with the comments before it, which Snap shows on the statement's first block. */
  private case class Commented(comments: Vector[String], statement: BeExpression)

  private case class ScriptOut(x: Int, y: Int, statements: List[Commented])

  private def commentText(comment: BeSingleLineComment)(using context: RenderContext): String =
    comment.commentStr.getInLanguage(context.humanLanguage)

  /** `body`'s statements, each with the comments before it ([[SnapWritingPatterns.CommentsWithoutBlock]] removed those
    * with no statement after them that shows them).
    */
  private def commented(body: List[BeExpression])(using RenderContext): List[Commented] =
    body.foldLeft((List.empty[Commented], Vector.empty[String])) {
      case ((done, pending), comment: BeSingleLineComment) => (done, pending :+ commentText(comment))
      case ((done, pending), statement) => (Commented(pending, statement) :: done, Vector.empty)
    }._1.reverse

  /** The comments before each function definition in `expression`, which Snap shows on its block definition. */
  private def definitionComments(expression: BeExpression)(using RenderContext): Map[BeDefineFunction, Vector[String]] =
    expression.subtree.collect { case sequence: BeSequence => commented(sequence.body.toList) }.flatten
      .collect { case Commented(comments, function: BeDefineFunction) if comments.nonEmpty => function -> comments }.toMap

  /** The comments before the entry function, which Snap shows on the green flag's hat as its script stands for that
    * function, and `program` without them (lowering it removes the function they precede).
    */
  private def entryComments(program: BeExpression): (Vector[BeSingleLineComment], BeExpression) = program match {
    case start: BeStartProgram => (it.evadid.vm.conversion.printing.EntryFunction.of(start), start.startSequence) match {
      case (Some(main), Some(sequence)) =>
        val (before, rest) = sequence.body.splitAt(sequence.body.indexWhere(_ eq main))
        val comments = before.reverse.takeWhile(_.isInstanceOf[BeSingleLineComment]).reverse.collect { case comment: BeSingleLineComment => comment }
        (comments.toVector, BeStartProgram(Some(sequence.copy(body = before.dropRight(comments.size) ++ rest))))
      case _ => (Vector.empty, program)
    }
    case other => (Vector.empty, other)
  }

  private def scriptsFromExpression(expression: BeExpression, layout: SnapCanvasLayout, entryComments: Vector[String])
      (using context: RenderContext): List[ScriptOut] = {
    val body = expression match {
      case BeStartProgram(Some(sequence)) => sequence.body
      case BeStartProgram(None) => Nil
      case seq: BeSequence => seq.body
      case other => List(other)
    }
    val all = commented(body.toList)
    val detached = all.collect { case Commented(_, function: BeDefineFunction) if BeProgram.isUnusedCode(function) => commented(function.body.body.toList) }
      .filter(_.nonEmpty)
    val statements = all.filter(line => SnapExpressionSupport.isScriptStatement(line.statement, context.declaredInPlace))
    val start = Commented(entryComments, createReceiveGoCall())
    if detached.nonEmpty then scriptsWithDetached(start, statements, detached, layout.scripts.toList)
    // The green flag always marks the main program, even when it has no statements yet.
    else if statements.isEmpty then List(ScriptOut(156, 66, List(start)))
    else if layout.isEmpty || !layoutMatches(layout, statements.size) then
      List(ScriptOut(156, 66, start :: statements))
    else
      splitByLayout(start, statements, layout.scripts.toList)
  }

  /**
   * The green-flag script plus one script per `unusedCode` function. A saved layout places them when its
   * green-flag call count and its detached scripts' call counts match; otherwise the detached scripts are
   * stacked below the main one.
   */
  private def scriptsWithDetached(
      start: Commented,
      statements: List[Commented],
      detached: List[List[Commented]],
      knownLayout: List[SnapCanvasScript]
  ): List[ScriptOut] =
    if knownLayout.filter(_.hasReceiveGo).map(_.callCount).sum == statements.size &&
        knownLayout.filterNot(_.hasReceiveGo).map(_.callCount) == detached.map(_.size) && knownLayout.nonEmpty then {
      val (scripts, _, _) = knownLayout.foldLeft((List.empty[ScriptOut], statements, detached)) {
        case ((scripts, startup, loose), script) =>
          if script.hasReceiveGo then
            val (chunk, rest) = startup.splitAt(script.callCount)
            (scripts :+ ScriptOut(script.x, script.y, start :: chunk), rest, loose)
          else (scripts :+ ScriptOut(script.x, script.y, loose.head), startup, loose.tail)
      }
      scripts
    } else {
      val main = ScriptOut(156, 66, start :: statements)
      val firstTop = math.max(240, main.y + estimatedHeight(main.statements.map(_.statement)) + StackedScriptGap)
      val tops = detached.scanLeft(firstTop)((top, body) => top + estimatedHeight(body.map(_.statement)) + StackedScriptGap)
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

  private def splitByLayout(start: Commented, statements: List[Commented], scripts: List[SnapCanvasScript]): List[ScriptOut] = {
    val (rendered, _) = scripts.foldLeft((List.empty[ScriptOut], statements)) { case ((done, remaining), script) =>
      val (chunk, rest) = remaining.splitAt(script.callCount)
      val scriptStatements =
        if script.hasReceiveGo then start :: chunk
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
  def collectFunctionDefs(expression: BeExpression): List[BeDefineFunction] =
    SnapControlFlow.definedFunctions(expression).filterNot(BeProgram.isUnusedCode)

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
      sceneVariables: Set[String],
      comments: Map[BeDefineFunction, Vector[String]]
  )(using context: RenderContext): Nodes =
    functionDefs
      .flatMap(defn => plans.get(SnapExpressionSupport.pythonNameOf(defn), defn.inputs.size).map(defn -> _))
      .map { (defn, plan) =>
        val bound = sceneVariables ++ defn.inputs.map(SnapControlFlow.variableName)
        val locals = SnapControlFlow.declaredVariables(defn.body, includeFunctions = false).map(_._1).filterNot(bound)
        val declarations = Option.when(locals.nonEmpty)(block("doDeclareVariables")(list(locals.map(context.spelling.variable).map { name =>
          if plan.slotNames.contains(name) then
            throw ProgrammingConversionException.unsupported(
              s"Snap cannot preserve the local variable '$name' in '${plan.pythonName}'.")
          literal(name)
        }.toVector))).toVector
        plan.definition(declarations ++ renderScriptBody(defn.body)(using context.forDefinition(plan)),
          comments.get(defn).map(SnapRendering.comment))
      }
      .toVector

  private def renderScript(script: ScriptOut)(using RenderContext): SnapElement =
    element("script", "x" -> script.x.toString, "y" -> script.y.toString)(script.statements.toVector.flatMap(renderCommented)*)

  /** `line`'s blocks, the first showing the comments before it. */
  private def renderCommented(line: Commented)(using RenderContext): Nodes = (renderStatement(line.statement), line.comments) match {
    case ((first: SnapElement) +: rest, comments) if comments.nonEmpty =>
      SnapScalaModel.classify(first.element.copy(children = first.element.children :+ SnapRendering.comment(comments), selfClosing = false)) +: rest
    case (nodes, _) => nodes
  }

  private def renderStatement(expression: BeExpression)(using RenderContext): Nodes = expression match {
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ListRemoveAt) =>
      Vector(block("doDeleteFromList")(renderArgument(SnapControlFlow.listPosition(call.arguments.head)), renderArgument(call.target.receiver.get)))
    case call: BeFunctionCall => Vector(renderCall(call))
    case assign: BeAssignVariable => Vector(renderAssignment(assign))
    case variable: BeDefineVariable => Vector(variable.initValue.fold(
      // A local declared without a value is a script variable from there on.
      block("doDeclareVariables")(list(Vector(literal(variableName(variable))))))(value => renderAssignment(BeAssignVariable(variable, value))))
    case ifElse: BeIfElse => Vector(renderIfElse(ifElse))
    case whileExpr: BeWhile => Vector(renderDoUntil(whileExpr))
    case repeat: BeRepeatNr => Vector(renderRepeat(repeat))
    case forExpr: BeFor => renderDoFor(forExpr)
    case loop: BeForEach => Vector(block("doForEach")(literal(variableName(loop.variable)), renderArgument(loop.collection),
      script(renderScriptBody(loop.body))))
    case BeReturn(None) => Vector(block("doStopThis")(option("this block")))
    case BeReturn(Some(value)) => Vector(block("doReport")(renderReported(value)))
    case value: BeUseValue => Vector(SnapReporters.renderStandingValue(value))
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

  private[snapcode] def renderScriptBody(sequence: BeSequence)(using context: RenderContext): Nodes =
    commented(sequence.body.toList).filter(line => SnapExpressionSupport.isScriptStatement(line.statement, context.declaredInPlace))
      .toVector.flatMap(renderCommented)
}
