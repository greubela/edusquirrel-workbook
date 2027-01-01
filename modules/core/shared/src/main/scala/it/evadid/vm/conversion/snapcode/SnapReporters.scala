package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.FunctionNames
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.state.snap.SnapScalaModel.{Node, SnapElement}
import it.evadid.vm.state.snap.SnapNodes
import it.evadid.vm.state.snap.SnapNodes.{element, emptyElement, text}

import it.evadid.vm.state.snap.SnapBlockCatalog


import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.*
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference, StringLiteral}
import it.evadid.vm.state.snap.SnapBlockCatalog.SnapInputKind
import it.evadid.vm.state.snap.SnapVocabulary.{BlockCategory, BlockType}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, TextIntrinsics}


/** What [[BeToSnap]] and [[SnapReporters]] share while rendering: the `<block-definition>` each function is written as
  * (its label from the function's name words, its slots, block type and palette category), the rendering state and
  * the element builders.
  */
private[snapcode] object SnapRendering {
  /** Palette category for blocks Python declares from scratch: the exercise palette's own Variables tab. */
  val DefaultNewBlockCategory: BlockCategory = BlockCategory.fromXml(SnapBlockCatalog.PaletteTab.Variables.toString)

  /** Everything needed to emit one `<block-definition>` and its calls. */
  final case class CustomBlockPlan(
      functionName: String,
      spec: String,
      slotNames: List[String],
      slotTypes: List[String],
      blockType: BlockType,
      category: BlockCategory,

      /** Python parameter name → slot name of this definition. */
      parameterSlots: Map[String, String]
  ) {

    /** The `s` every `<custom-block>` calling this definition must carry. */
    def callSpec: String = SnapCustomBlockRules.blockSpec(spec, slotTypeOf)

    def slotTypeOf(slotName: String): String =
      slotNames.indexOf(slotName) match
        case -1 => SnapCustomBlockRules.DefaultSlotType
        case index => slotTypes.lift(index).getOrElse(SnapCustomBlockRules.DefaultSlotType)

    /** The `<block-definition>` with `body` as its script and `comment`; child order follows Snap's own
      * `CustomBlockDefinition.toXML`.
      */
    def definition(body: Vector[SnapScalaModel.Node], comment: Option[SnapScalaModel.SnapElement] = None): SnapScalaModel.SnapElement =
      SnapNodes.element("block-definition", "s" -> spec, "type" -> blockType.xml, "category" -> category.xml)(
        (comment.toVector ++ Vector(SnapNodes.element("header")(), SnapNodes.element("code")(), SnapNodes.element("translations")(),
          SnapNodes.element("inputs")(slotTypes.map(slotType => SnapNodes.element("input", "type" -> slotType)()) *)) ++
          Option.when(body.nonEmpty)(SnapNodes.element("script")(body *))) *)
  }

  /** The planned definitions of one project, in emission order. */
  final class CustomBlockPlans(val ordered: List[CustomBlockPlan]) {
    private val byFunctionName: Map[(String, Int), CustomBlockPlan] =
      ordered.map(plan => (plan.functionName, plan.slotNames.size) -> plan).toMap

    /** The plan of the block `functionName` of `arity` inputs (overloads are blocks of their own), else the only block of
      * that name, which a call of other arguments is aligned to.
      */
    def get(functionName: String, arity: Int): Option[CustomBlockPlan] = byFunctionName.get(functionName -> arity)
      .orElse(ordered.filter(_.functionName == functionName) match {
        case List(only) => Some(only)
        case _ => None
      })

    def categories: List[BlockCategory] = ordered.map(_.category).distinct
  }

  object CustomBlockPlans {
    val empty: CustomBlockPlans = new CustomBlockPlans(Nil)
  }

  /** One fresh definition per function; Python decides whether the block reports a value. */
  def planFor(defs: List[BeDefineFunction], newBlockCategory: BlockCategory = DefaultNewBlockCategory,
      spelling: SnapSpelling = SnapSpelling.universal): CustomBlockPlans =
    new CustomBlockPlans(defs.map { defn =>
      freshPlan(FunctionNames.defined(defn), defn.signature.inputs.map(SnapControlFlow.variableName), newBlockCategory, spelling)
        .copy(blockType = blockTypeOf(defn))
    })

  /** Snap's block type for a definition: one returning a truth value is a predicate, any other value a reporter. */
  def blockTypeOf(defn: BeDefineFunction): BlockType = defn.signature.output match {
    case None => BlockType.Command
    case Some(output) if output.variableType == BeDataType.Boolean => BlockType.Predicate
    case Some(_) => BlockType.Reporter
  }

  /** A function's definition: its name words as the label, numeric slots, both as `spelling` shows them; the plan is
    * found by the universal `functionName` and maps its universal `parameters` to the slots.
    */
  private def freshPlan(functionName: String, parameters: List[String], category: BlockCategory, spelling: SnapSpelling): CustomBlockPlan = {
    val slotNames = SnapCustomBlockRules.uniqueSlotNames(parameters.map(spelling.variable))
    val slotTypes = List.fill(slotNames.size)("%n")
    CustomBlockPlan(
      functionName = functionName,
      spec = SnapCustomBlockRules.specOf(spelling.function(functionName), parameters.map(spelling.variable)),
      slotNames = slotNames.toList,
      slotTypes = slotTypes,
      blockType = BlockType.Command,
      category = category,
      parameterSlots = parameters.zip(slotNames).toMap
    )
  }

  /**
    * Rendering state: which definitions will exist, and — while rendering a definition
    * body — how that definition names its slots.
    */
  final case class RenderContext(
      plans: CustomBlockPlans,
      parameterSlots: Map[String, String] = Map.empty,
      spelling: SnapSpelling = SnapSpelling.universal,
      humanLanguage: AppLanguage.HumanLanguage =
      AppLanguage.English,

      /** The declarations without a value written as `script variables` where they stand
        * ([[it.evadid.vm.conversion.snapcode.SnapExpressionSupport.declaredInPlace]]).
        */
      declaredInPlace: Seq[BeDefineVariable] = Vector.empty
  ) {
    def forDefinition(plan: CustomBlockPlan): RenderContext = copy(parameterSlots = plan.parameterSlots)

    /** A variable as the project shows it: a parameter as its definition's slot, any other one as `spelling` spells it. */
    def slotName(variableName: String): String = parameterSlots.getOrElse(variableName, spelling.variable(variableName))
  }

  type Nodes = Vector[Node]

  def block(selector: String)(inputs: Node*): SnapElement = element("block", "s" -> selector)(inputs *)

  def literal(value: String): SnapElement = element("l")(text(value) *)

  def option(value: String): SnapElement = element("l")(element("option")(text(value) *))

  def script(body: Nodes): SnapElement = element("script")(body *)

  def list(items: Nodes): SnapElement = element("list")(items *)

  /** Snap's comment on a block or block definition, at Snap's default width. */
  def comment(lines: Vector[String]): SnapElement = element("comment", "w" -> "90", "collapsed" -> "false")(text(lines.mkString("\n")) *)
}

/** Snap's reporters and command calls: calls of functions, custom blocks and intrinsics (text, lists, math), operators,
  * conditions and variables, with the input kinds Snap's slots expect. Scripts and their statements are [[BeToSnap]]'s.
  */
private[snapcode] object SnapReporters {

  import SnapRendering.*

  def renderCall(call: BeFunctionCall)(using context: RenderContext): SnapElement = {
    if SnapControlFlow.relativeMove(call).nonEmpty then
      val (selector, amount) = SnapControlFlow.relativeMove(call).get
      block(selector)(renderArgument(amount, SnapInputKind.Numeric))
    else if SnapControlFlow.isNumberWidening(call) then renderArgument(call.arguments.head)
    else if SnapControlFlow.isToText(call) then renderJoin(call.arguments)
    else if SnapControlFlow.isMathReporter(call) then renderMath(call)
    else if call.isOperator then renderOperator(call)
    else if TextIntrinsics.intrinsics.exists(call.signature.intrinsic.contains) then renderText(call)
    else if ListFunctionality.isListOperation(call.signature) then renderList(call)
    else renderOrdinaryCall(call)
  }

  private def renderOrdinaryCall(call: BeFunctionCall)(using context: RenderContext): SnapElement = {
    val selector = SnapExpressionSupport.snapSelectorOf(call)
    val arguments = call.arguments
    val kinds = SnapBlockCatalog.inputKindsForSelector(selector)
    // The block of the overload the call binds to.
    val plan = context.plans.get(FunctionNames.called(call), call.signature.inputs.size)
    if SnapExpressionSupport.isPrimitiveSelector(selector) && (TurtleOperations.isTurtleMethod(call.signature) || plan.isEmpty) then
      block(selector)(arguments.zipWithIndex.map((argument, index) =>
        renderShown(call, argument, renderArgument(_, kinds.lift(index).getOrElse(SnapInputKind.String)))) *)
    else
      val functionName = FunctionNames.called(call)
      val arity = plan.map(_.slotNames.size).getOrElse(arguments.size)
      val aligned = arguments.take(arity) ++ List.fill((arity - arguments.size).max(0))(
        BeUseValue(BeDataValueLiteral(""), None)
      )
      val spec = plan
        .map(_.callSpec)
        .getOrElse(SnapCustomBlockRules.blockSpecOfNewDefinition(
          SnapCustomBlockRules.specOf(functionName, arguments.indices.toList.map(index => s"arg$index"))
        ))
      element("custom-block", "s" -> spec)(renderInputs(aligned, kinds) *)
  }

  private def renderText(call: BeFunctionCall)(using RenderContext): SnapElement = {
    val receiver = renderArgument(call.arguments.head)

    // The block of a part up to the text's end names the text again in its end ([[TextIntrinsics.toEnd]]).
    if TextIntrinsics.isToEnd(call) && !ListFunctionality.recomputable(call.arguments.head) then
      throw ProgrammingConversionException.unsupported(UnsupportedReason.SnapTextPart)
    spelledBlock(call, renderArgument(_)).getOrElse(call.signature.intrinsic.get match {
      case BeIntrinsic.TextLetter => block("reportLetter")(renderArgument(SnapControlFlow.listPosition(call.arguments(1)), SnapInputKind.Numeric), receiver)
      case BeIntrinsic.TextSplit => SnapIntrinsicBlocks.call(BeIntrinsic.TextSplit, Seq(receiver, renderArgument(call.arguments(1))))
      case BeIntrinsic.TextCharacters => block("reportTextSplit")(receiver, option(SnapControlFlow.SplitByLetter))
      case intrinsic => SnapIntrinsicBlocks.call(intrinsic, call.arguments.map(renderArgument(_)))
    })
  }

  /** `call` as the block the intrinsic table spells for its shared function (`round`, `sqrt of`, `length of text`), its
    * menu choice first and its arguments rendered by `render`; none where the table has no Snap block for it.
    */
  private def spelledBlock(call: BeFunctionCall, render: BeExpression => Node): Option[SnapElement] =
    IntrinsicSpellings.spelled(AppLanguage.SnapLanguage, Seq(call.signature.universalName), call.arguments.size).map(spelling =>
      block(spelling.path.mkString("."))((spelling.options.map(option) ++ call.arguments.map(render)) *))

  /** Snap's list blocks. Snap counts positions from 1, so an index `i` shows as `i + 1` (and `n - 1` as `n`). */
  private def renderList(call: BeFunctionCall)(using RenderContext): SnapElement = {
    def items = renderArgument(call.receiver.get)

    def position(index: BeExpression) = renderArgument(SnapControlFlow.listPosition(index), SnapInputKind.Numeric)

    // `reshape` takes the items of a list as its values instead of repeating the list.
    def repeated(value: BeExpression) = value.staticInformationExpression.staticType match {
      case _: BeDataType.ListType => throw ProgrammingConversionException.unsupported(UnsupportedReason.SnapRepeatedList)
      case _ => renderArgument(value)
    }

    (call.signature.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.ListOf, values) => block("reportNewList")(list(values.map(renderArgument(_)).toVector))
      case (BeIntrinsic.ListFilled, Seq(length, value)) =>
        block("reportReshape")(repeated(value), list(Vector(renderArgument(length, SnapInputKind.Numeric))))
      case (BeIntrinsic.ListTable, Seq(rows, columns, value)) =>
        block("reportReshape")(repeated(value), list(Vector(rows, columns).map(renderArgument(_, SnapInputKind.Numeric))))
      case (BeIntrinsic.ListGet, Seq(index)) => block("reportListItem")(position(index), items)
      case (BeIntrinsic.ListSet, Seq(index, value)) => block("doReplaceInList")(position(index), items, renderArgument(value))
      case (BeIntrinsic.ListAppend, Seq(value)) => block("doAddToList")(renderArgument(value), items)
      case (BeIntrinsic.ListContains, Seq(item)) => block("reportListContainsItem")(items, renderArgument(item))
      case (BeIntrinsic.ListIndexOf, Seq(item)) => block("reportDifference")(block("reportListIndex")(renderArgument(item), items), literal("1"))
      case (BeIntrinsic.ListRemoveAt, Seq(index)) => SnapIntrinsicBlocks.call(BeIntrinsic.ListRemoveAt, Seq(items, renderArgument(index)))
      case (BeIntrinsic.ListSlice, Seq(start, end)) =>
        SnapIntrinsicBlocks.call(BeIntrinsic.ListSlice, Seq(items, renderArgument(start, SnapInputKind.Numeric), renderArgument(end, SnapInputKind.Numeric)))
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

  def renderArgument(argument: BeExpression, kind: SnapInputKind = SnapInputKind.String)(using RenderContext): SnapElement =
    argument match {
      // A truth value outside a boolean slot is Snap's true/false reporter, not the text "True".
      case BeUseValue(BeDataValueLiteral("True" | "False"), _) if kind != SnapInputKind.Bool => renderCondition(argument)
      case text@BeUseValue(BeDataValueLiteral(value), _) if SnapControlFlow.isText(text) && kind == SnapInputKind.String => renderTextLiteral(value)
      case BeUseValue(BeDataValueLiteral(value), _) => SnapInputCodec.literal(kind, value)
      case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
      case sequence: BeSequence => script(BeToSnap.renderScriptBody(sequence))
      case call: BeFunctionCall => renderCall(call)
      case _ => literal("")
    }

  def renderCondition(expression: BeExpression)(using RenderContext): SnapElement = expression match {
    case BeUseValue(BeDataValueLiteral("True"), _) => block("reportTrue")()
    case BeUseValue(BeDataValueLiteral("False"), _) => block("reportFalse")()
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall if call.isOperator => renderOperator(call)
    case call: BeFunctionCall => renderCall(call)
    case _ => block("reportTrue")()
  }

  private def monadic(name: String, inner: Node): SnapElement = block("reportMonadic")(option(name), inner)

  /** A value standing alone in a script, where a slot cannot stand: a variable or truth value as its block, a text in
    * `join` and any other literal in `id of`, which [[SnapBlockLowering]] reads back as the value itself.
    */
  def renderStandingValue(value: BeUseValue)(using RenderContext): SnapElement = value match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(value)
    case BeUseValue(BeDataValueLiteral(raw), _) if SnapControlFlow.isText(value) => joinOf(StringLiteral.content(raw))
    case BeUseValue(_: BeDataValueLiteral, _) => monadic("id", renderConditionValue(value))
    case _ => renderArgument(value)
  }

  /** `sqrt of value`, `abs of value`, `pick random` over [0, 1) for `random()`, or `int(x)` as
    * `sign of x × floor of (abs of x)`, which truncates towards zero like `int`.
    */
  private def renderMath(call: BeFunctionCall)(using RenderContext): SnapElement =
    if SnapControlFlow.isTruncation(call) then {
      val value = renderConditionValue(call.arguments.head)
      block("reportVariadicProduct")(list(Vector(monadic("sign", value), monadic("floor", monadic("abs", value)))))
    }
    else if call.signature.intrinsic.contains(BeIntrinsic.Pi) then SnapIntrinsicBlocks.call(BeIntrinsic.Pi, Nil)
    // `random()` is `pick random` over [0, 1), which the table cannot spell as a call of its own.
    else if call.signature.intrinsic.contains(BeIntrinsic.Random) then
      block("reportRandom")(literal("0"), literal(SnapControlFlow.RandomUpperBound.toString))
    else spelledBlock(call, renderConditionValue).getOrElse(throw IllegalArgumentException(s"${call.signature.universalName} has no Snap block"))

  /** Snap's `join`, which converts its items to text; `str(value)` items are their value, and a join's items are this
    * join's.
    */
  private def renderJoin(items: List[BeExpression])(using RenderContext): SnapElement = {
    def joined(item: BeExpression): Seq[BeExpression] = item match {
      case call: BeFunctionCall if SnapControlFlow.isToText(call) => call.arguments
      case call: BeFunctionCall if SnapControlFlow.isTextJoin(call) => call.arguments.flatMap(joined)
      case other => Seq(other)
    }
    // Each item is shown as text: a widening among them is the `float` block.
    block("reportJoinWords")(list(items.toVector.flatMap(joined).map {
      case call: BeFunctionCall if SnapControlFlow.isNumberWidening(call) => renderWidening(call)
      case item => renderConditionValue(item)
    }))
  }

  /** `value` as `shown` shows it: a widening it shows as text as the `float` block ([[SnapControlFlow.shownWidening]]),
    * any other value as `render` writes it.
    */
  private def renderShown(shown: BeFunctionCall, value: BeExpression, render: BeExpression => SnapElement)(using RenderContext): SnapElement =
    value match {
      case call: BeFunctionCall if SnapControlFlow.shownWidening(shown, call) => renderWidening(call)
      case other => render(other)
    }

  private def renderWidening(call: BeFunctionCall)(using RenderContext): SnapElement =
    SnapIntrinsicBlocks.call(BeIntrinsic.ToNumber, Seq(renderConditionValue(call.arguments.head)))

  private def checkLiteralRemainder(symbol: String, args: List[BeExpression]): Unit = {
    def number(value: BeExpression): Option[Double] = value match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.toDoubleOption
      case call: BeFunctionCall if call.operatorSymbol.contains("-") && call.arguments.size == 1 =>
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
        throw ProgrammingConversionException.unsupported(UnsupportedReason.SnapRemainder(left.toString, right.toString))
    }
  }

  private def renderOperator(call: BeFunctionCall)(using RenderContext): SnapElement = {
    val op = call.signature.universalName
    val args = call.arguments
    if op == "%" || op == "fmod" then checkLiteralRemainder(op, args)
    op match {
      case "+" if SnapControlFlow.isTextJoin(call) => renderJoin(args)
      case "-" if args.size == 1 => monadic("neg", renderConditionValue(args.head))
      // Floor division is the floor of the quotient, which SnapBlockLowering reads back as `//`.
      case "//" => monadic("floor", block("reportQuotient")(args.map(renderConditionValue) *))
      case "not" => block("reportNot")(args.headOption.map(renderCondition).getOrElse(block("reportTrue")()))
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
          case SnapControlFlow.SnapReporterKind.Unary => block(reporter.selector)(args.headOption.map(renderCondition).toSeq *)
          case SnapControlFlow.SnapReporterKind.Binary => block(reporter.selector)(items *)
      case _ => block(SnapExpressionSupport.snapSelectorOf(call))(args.map(renderArgument(_)) *)
    }
  }

  private def renderConditionValue(expression: BeExpression)(using RenderContext): SnapElement = expression match {
    case BeUseValue(BeDataValueLiteral("True" | "False"), _) => renderCondition(expression)
    case text@BeUseValue(BeDataValueLiteral(value), _) if SnapControlFlow.isText(text) => renderTextLiteral(value)
    case BeUseValue(BeDataValueLiteral(value), _) => literal(StringLiteral.content(value))
    case BeUseValue(BeUseValueReference(variable), _) => renderVariableReporter(variable)
    case call: BeFunctionCall => renderCall(call)
    case _ => literal("0")
  }

  /** A text literal. Snap's slots read a number's digits (trimmed) as that number and an empty operator slot as 0: such
    * a text is the join of it alone, which reports exactly the text and [[SnapBlockLowering]] reads back as it.
    */
  private def renderTextLiteral(value: String): SnapElement = {
    val content = StringLiteral.content(value)
    if joinsText(content) then joinOf(content) else literal(content)
  }

  /** The `join` of the text `content` alone. */
  private def joinOf(content: String): SnapElement = block("reportJoinWords")(list(Vector(literal(content))))

  private def joinsText(content: String): Boolean = content.trim.toDoubleOption.nonEmpty || content.isEmpty

  /** Whether `value` is written as a literal in its slot: a literal, but no text that is written as a join ([[renderTextLiteral]]). */
  def isSlotLiteral(value: BeExpression): Boolean = value match {
    case text@BeUseValue(BeDataValueLiteral(raw), _) => !(SnapControlFlow.isText(text) && joinsText(StringLiteral.content(raw)))
    case _ => false
  }

  private def renderVariableReporter(variable: BeDefineVariable)(using RenderContext): SnapElement =
    emptyElement("block", "var" -> variableName(variable))

  def variableName(variable: BeDefineVariable)(using context: RenderContext): String =
    context.slotName(SnapControlFlow.variableName(variable))
}
