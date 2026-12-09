package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, Python}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement
import it.evadid.core.datastructures.vectorShapes.blocks.BlockArrangement.*
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilder
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.tree.{BeExpressionReference, BeExtensionPoint}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.editing.tree.{BeFocus, BeFreeScripts, BeNodePath, BeProgramEditing, BeSequenceSlot}
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.BeChildRole.{BodySequence, ConditionInControlStructure, ExpressionInSequence, FunctionParameter, ValueInAssignment}
import it.evadid.vm.types.BeScope.GlobalScope
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.conversion.snapexpression.SnapInputCodec
import it.evadid.workbook.interactions.programming.state.snap.SnapPalette
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockCategory

/** How much of the control flow is drawn next to the blocks. */
enum ControlFlowDisplay {
  /** Expressions only, one below the other. */
  case Hidden
  /** Nested blocks with their control-flow backgrounds. */
  case Backgrounds
  /** Backgrounds plus the control-flow lines, branches and arrows. */
  case Full
}

/** How the slots where statements can be dropped are drawn. */
enum SlotDisplay {
  /** No slots: nothing can be dropped, as in library templates. */
  case Hidden
  /** Slots take no space; while dragging, a thin bar over the drop destination marks it, without moving any block. */
  case OnDrop
  /** Every slot is a placeholder block of its own row, coloured while dragging. */
  case Always
}

final case class BlockView(slots: SlotDisplay = SlotDisplay.OnDrop, controlFlow: ControlFlowDisplay = ControlFlowDisplay.Full) {
  /** The options `look` draws: Snap!'s look has neither control-flow drawings nor placeholder rows. */
  def in(look: BlockLook): BlockView = look match {
    case BlockLook.Eva => this
    case BlockLook.Snap => BlockView(if slots == SlotDisplay.Always then SlotDisplay.OnDrop else slots, ControlFlowDisplay.Hidden)
  }
}

object BlockView {
  /** Library templates: expressions only, without slots. */
  val library: BlockView = BlockView(slots = SlotDisplay.Hidden, controlFlow = ControlFlowDisplay.Hidden)
}

/** Drag state colouring the program. While dragging, everything but the `moving` statement is muted and the
  * destination is marked; while `detaching` (the drop makes it a free script), only the moving statement is muted.
  */
final case class BlockHighlight(dragging: Boolean = false, accepting: Set[BeSequenceSlot] = Set.empty,
                                destination: Option[BeSequenceSlot] = None, moving: Option[BeNodePath] = None,
                                detaching: Boolean = false)

/** Draws programs as nested blocks with control-flow columns, using the vector shape framework. */
object BeExpressionBlocks {

  /** One drawn node: its nested shape, the control-flow and expression parts of a single statement row,
    * and its control-flow rows with the expression that sets each row's height.
    */
  private final case class Block(element: AppShapeElement[Double], flow: Option[AppShapeElement[Double]],
                                 expression: Option[AppShapeElement[Double]],
                                 lines: List[(FlowLine, Option[AppShapeElement[Double]])])

  private final case class Context(rendering: BlockRenderingConfig, view: BlockView, highlight: BlockHighlight, muted: Boolean) {
    val paints: BlockPaints = rendering.paints
    val snap: Boolean = rendering.look == BlockLook.Snap
    /** Labels on blocks: white on Snap's coloured blocks. */
    val label: BlockPaint = if snap then paints.snapLabel else paints.text
    /** The paint of the block `expression` is drawn as: its Snap category's colour in Snap's look, else `eva`. */
    def block(expression: BeExpression, eva: BlockPaint): BlockPaint =
      mutedOnDrag(if snap then paints.snap(SnapPalette.categoryOf(expression)) else eva)
    /** The outline of a value of `dataType`, or of a command for `Unit`. */
    def outline(dataType: BeDataType): BlockContainer =
      if !snap then container(dataType)
      else dataType match {
        case BeDataType.Unit => BlockContainer.SnapCommand
        case BeDataType.Boolean => BlockContainer.SnapPredicate
        case _ => BlockContainer.SnapReporter
      }
    /** The outline of a node drawn as `eva` in Eva's look: in a Snap script every statement is a command. */
    def statement(eva: BlockContainer, statement: Boolean): BlockContainer =
      if snap && statement then BlockContainer.SnapCommand else eva
    val segment: Double = rendering.segmentSize
    def config(paint: BlockPaint, role: Option[BlockRole] = None): BlockElementConfig = BlockElementConfig(paint, rendering.font, role = role)
    def mutedOnDrag(paint: BlockPaint): BlockPaint = if muted then paints.muted else paint
    def background: BlockPaint = if muted then paints.mutedBackground else paints.controlFlowBackground
    /** A C-block header from a template whose underscore runs mark where `values` go, in the language's word order. */
    def header(template: LanguageMap[HumanLanguage], values: List[AppShapeElement[Double]]): List[AppShapeElement[Double]] = {
      val words = localized(template).split("_+", -1).toList.map(part => Option(part.trim).filter(_.nonEmpty).map(text(_, label)).toList)
      words.head ++ words.tail.zip(values).flatMap((after, value) => value :: after) ++ values.drop(words.size - 1)
    }
    def text(value: String, paint: BlockPaint): AppShapeElement[Double] = BlockElements.text(value, rendering, paint)
    def localized(map: LanguageMap[HumanLanguage]): String = map.getInLanguage(rendering.language)
    /** Without control flow, statements are stacked and control structures drawn as C-blocks. */
    val withoutFlow: Boolean = view.controlFlow == ControlFlowDisplay.Hidden
  }

  /** Draws the `focus` body (the main program by default) and the program's free scripts beside it. */
  def program(program: BeProgram, view: BlockView, rendering: BlockRenderingConfig = BlockRenderingConfig(),
              highlight: BlockHighlight = BlockHighlight(), focus: BeFocus = BeFocus.Main): AppShapeElement[Double] = {
    val context = Context(rendering, view.in(rendering.look), highlight, highlight.dragging && !highlight.detaching)
    val focused = focus match {
      case BeFocus.Main => None
      case BeFocus.Function(path) => BeProgramEditing.find(program, path).collect { case function: BeDefineFunction =>
        val name = context.localized(function.functionTypeInfo.displayName.asLanguageMap(NamingStyle.SnakeCase))
        started(List(node(function.body, focus.body, context)), context, Some(name -> BlockCategory.Other))
      }
    }
    val block = focused.getOrElse(node(program.fullProgram, BeNodePath.root, context))
    val main = context.view.controlFlow match {
      case ControlFlowDisplay.Hidden => block.expression.getOrElse(block.element)
      case ControlFlowDisplay.Backgrounds => block.element
      case ControlFlowDisplay.Full =>
        val layout = FlowLayout(block.lines.map(_._1))
        val heights = layout.stacked.zip(block.lines).map { case ((line, stack), (_, expression)) =>
          (FlowLayout.minimumHeight(line, stack, context.segment) :: expression.map(BlockElements.size(_).height).toList).max
        }
        val overlay = layout.overlay(rendering, heights).toShape(rendering)
        // The overlay's first row starts one segment below its origin.
        val blocks = Bounds(Point(0.0, context.segment), BlockElements.size(block.element))
        BlockElements.composite(Fixed(List(blocks, Bounds(Point(0.0, 0.0), BlockElements.size(overlay)))),
          List(block.element, overlay), context.config(context.paints.control))
    }
    val drawing = program.fullProgram match {
      case _: BeStartProgram => withFreeScripts(main, program, context)
      case _ => main
    }
    if context.view.slots == SlotDisplay.OnDrop then highlight.destination.filter(_ => highlight.dragging).fold(drawing)(destinationMarker(drawing, _, context))
    else drawing
  }

  /** Free scripts (see [[BeFreeScripts]]) stacked to the right of the main program. They are not run, so they are
    * drawn without control flow, as Snap! stacks.
    */
  private def withFreeScripts(main: AppShapeElement[Double], program: BeProgram, context: Context): AppShapeElement[Double] = {
    val scripts = BeFreeScripts.of(program)
    if scripts.isEmpty then main
    else {
      val stacked = context.copy(view = context.view.copy(controlFlow = ControlFlowDisplay.Hidden))
      val segment = context.segment
      val drawn = scripts.toList.map((path, function) => node(function.body, path / BodySequence(0), stacked).element)
      val sizes = drawn.map(BlockElements.size)
      val left = BlockElements.size(main).width + segment * 4
      val tops = sizes.scanLeft(segment)((top, size) => top + size.height + segment * 3)
      val placed = sizes.zip(tops).map((size, top) => Bounds(Point(left, top), size))
      BlockElements.composite(Fixed(Bounds(Point(0.0, 0.0), BlockElements.size(main)) :: placed), main :: drawn,
        context.config(context.paints.control))
    }
  }

  /** A thin bar drawn over the middle of the destination gap; it takes no space, so no block moves while dragging. */
  private def destinationMarker(drawing: AppShapeElement[Double], destination: BeSequenceSlot, context: Context): AppShapeElement[Double] = {
    val laidOut = BlockElements.layout(drawing)
    val size = laidOut.outerBounds.dimension
    BlockElements.roles(laidOut).collectFirst { case (BlockRole.Slot(`destination`), bounds) => bounds }.fold(drawing) { gap =>
      val height = context.segment * 0.6
      val top = math.min(math.max(gap.centerPoint.y - height / 2, 0.0), math.max(size.height - height, 0.0))
      val marker = Bounds(Point(gap.startX, top), Dimension(math.max(math.min(gap.width, size.width - gap.startX), 0.0), height))
      val bar = BlockElements.path(BlockPaths.buildRectangle(_), marker.dimension, context.config(context.paints.destination))
      BlockElements.composite(Fixed(List(Bounds(Point(0.0, 0.0), size), marker)), List(drawing, bar), context.config(context.paints.control))
    }
  }

  /** A library template as it will be inserted: commands as blocks, control structures as Snap!-like C-blocks. */
  def template(statement: BeExpression, rendering: BlockRenderingConfig = BlockRenderingConfig()): AppShapeElement[Double] =
    program(BeProgram(statement), BlockView.library, rendering)

  /** A command-shaped library block showing `label`, for blocks a dialog completes after the drop. */
  def labelled(label: String, rendering: BlockRenderingConfig = BlockRenderingConfig()): AppShapeElement[Double] = {
    val context = Context(rendering, BlockView.library, BlockHighlight(), false)
    val paint = if context.snap then context.paints.snap(BlockCategory.Variables) else context.paints.function
    around(context.outline(BeDataType.Unit), context.text(label, context.label), paint, None, context)
  }

  private def around(container: BlockContainer, inner: AppShapeElement[Double], paint: BlockPaint, role: Option[BlockRole], context: Context): AppShapeElement[Double] = {
    val outline = BlockElements.path(container.draw(_, context.rendering), container.naturalSize, context.config(paint))
    BlockElements.composite(AroundChild(container, context.rendering), List(outline, inner), context.config(paint, role))
  }

  private def flowElement(shape: FlowShape, context: Context): AppShapeElement[Double] =
    BlockElements.path(shape.background(_, context.segment), shape.naturalSize(context.segment), context.config(context.background))

  /** A statement drawn as one row: control-flow column and expression. */
  private def single(shape: FlowShape, expression: AppShapeElement[Double], context: Context): Block = {
    val flow = flowElement(shape, context)
    Block(BlockElements.composite(Row(context.rendering, false, Horizontal.Left), List(flow, expression), context.config(context.paints.control)),
      Some(flow), Some(expression), List(FlowLine.Plain(shape) -> Some(expression)))
  }

  private def childrenWithSlots(expression: BeExpression, context: Context) =
    expression.structureInfo.getChildren(context.view.slots != SlotDisplay.Hidden, GlobalScope()).distinct

  private def child(expression: BeExpression, path: BeNodePath, role: it.evadid.vm.types.BeChildRole, context: Context,
                    blockRole: BeNodePath => Option[BlockRole] = _ => None): Option[Block] =
    expression.structureInfo.getChildrenAsReference(GlobalScope()).collectFirst {
      case BeExpressionReference(info, value) if info.myRoleInParent == role => node(value, path / role, context, blockRole(path / role))
    }

  private def value(path: BeNodePath): Option[BlockRole] = Some(BlockRole.Value(path))

  /** `role` is how the editor treats the node: a statement of a sequence, an editable value, or neither. */
  /** A body between the start and stop of the control flow: the main program or a function's body. */
  /** In Snap's look a hat starts it: the green flag's for the main program, the function's own for its body. */
  private def started(body: List[Block], context: Context, hat: Option[(String, BlockCategory)] = None): Block = {
    val column = BlockElements.composite(Column(context.rendering, false, Horizontal.Left), body.map(_.element), context.config(context.paints.control))
    val element = if context.snap then {
      val (label, category) = hat.getOrElse(context.localized(Keywords.whenFlagClicked).replace("_", "⚑") -> BlockCategory.Control)
      val top = around(BlockContainer.SnapHat, context.text(label, context.label), context.mutedOnDrag(context.paints.snap(category)), None, context)
      BlockElements.composite(Stacked(context.rendering.snapShapes.overlap), top :: body.map(_.element), context.config(context.paints.control))
    } else if context.withoutFlow then column else BlockElements.composite(PlainColumn,
      List(flowElement(FlowShape.ProgramStarter, context), column, flowElement(FlowShape.ProgramStopper, context)), context.config(context.paints.control))
    Block(element, None, None, (FlowLine.Plain(FlowShape.ProgramStarter) -> None) :: body.flatMap(_.lines) ++
      List(FlowLine.Plain(FlowShape.ProgramStopper) -> None))
  }

  /** The moving statement is coloured opposite to the rest: shown while the rest is muted, muted while detaching. */
  private def node(expression: BeExpression, path: BeNodePath, context: Context, role: Option[BlockRole] = None): Block =
    if context.highlight.moving.contains(path) then drawNode(expression, path, context.copy(muted = context.highlight.detaching), role)
    else drawNode(expression, path, context, role)

  private def drawNode(expression: BeExpression, path: BeNodePath, context: Context, role: Option[BlockRole]): Block = expression match {
    case BeStartProgram(sequence) => started(sequence.map(node(_, path / BodySequence(0), context)).toList, context)
    case sequence: BeSequence => this.sequence(sequence, path, context)
    case BeIfElse(_, _, _) =>
      val condition = conditionExpression(expression, path, ConditionInControlStructure, context)
      val thenBody = child(expression, path, BodySequence(0), context).toList
      val elseBody = child(expression, path, BodySequence(1), context).toList
      if context.withoutFlow then cBlock(List(context.header(Keywords.ifThen, List(condition)) -> thenBody,
        context.header(Keywords.elseWord, Nil) -> elseBody), context.block(expression, context.paints.function), role, context)
      else nested(List(FlowShape.IfElseSplit, FlowShape.IfElseCross, FlowShape.IfElseUnion), List(Some(condition), None, None),
        List(thenBody, elseBody), role, context,
        (FlowLine.Increase(FlowShape.IfElseSplit, FlowShape.Directed(true, false)) -> Some(condition)) ::
          thenBody.flatMap(_.lines) ++ ((FlowLine.Replace(FlowShape.IfElseCross, FlowShape.Directed(true, false)) -> None) ::
          elseBody.flatMap(_.lines)) :+ (FlowLine.Decrease(FlowShape.IfElseUnion) -> None))
    case BeWhile(_, _) =>
      val condition = conditionExpression(expression, path, ConditionInControlStructure, context)
      loop(expression, path, condition, context.header(Keywords.repeatWhile, List(condition)), role, context)
    case BeRepeatNr(_, _) =>
      val amount = child(expression, path, ExpressionInSequence(0), context, value).flatMap(_.expression)
        .getOrElse(throw IllegalArgumentException("A repetition needs an amount."))
      loop(expression, path, amount, context.header(Keywords.repeatTimes, List(amount)), role, context)
    case BeForEach(item, _, _) =>
      val collection = child(expression, path, ExpressionInSequence(0), context, value).flatMap(_.expression)
        .getOrElse(throw IllegalArgumentException("A loop over a collection needs the collection."))
      val name = context.text(context.localized(item.name.asLanguageMap(NamingStyle.SnakeCase)), context.label)
      loop(expression, path, collection, context.header(Keywords.forEachIn, List(name, collection)), role, context)
    case call: BeFunctionCall => single(FlowShape.FunctionCall, functionCall(call, path, context, role), context)
    case used: BeUseValue => single(FlowShape.Empty, useValue(used, context, role), context)
    case variable: BeDefineVariable => single(FlowShape.Empty, defineVariable(variable, context), context)
    case BeAssignVariable(target, _) if context.snap =>
      val assigned = child(expression, path, ValueInAssignment, context, value).flatMap(_.expression).toList
      val content = BlockElements.composite(Row(context.rendering),
        context.header(Keywords.setTo, defineVariable(target, context, Some(BlockRole.Target(path))) :: assigned), context.config(context.paints.control))
      single(FlowShape.Directed(true, true), around(BlockContainer.SnapCommand, content, context.block(expression, context.paints.function), role, context), context)
    case BeAssignVariable(target, _) =>
      val assigned = child(expression, path, ValueInAssignment, context, value).flatMap(_.expression).toList
      val arrow = BlockElements.path(bounds => FlowDecorationPaths[Double](context.segment).dataArrowLeft(bounds.centerPoint),
        Dimension(context.segment / 5.0 * 8.0, context.segment / 5.0 * 8.0), context.config(context.paints.activeDecoration))
      val content = BlockElements.composite(Row(context.rendering), defineVariable(target, context, Some(BlockRole.Target(path))) :: arrow :: assigned, context.config(context.paints.control))
      single(FlowShape.Directed(true, true),
        around(BlockContainer.Unit, content, context.mutedOnDrag(context.paints.function), role, context), context)
    case definition: BeDefineFunction =>
      val source = it.evadid.vm.conversion.ProgrammingStateConverter.fragment(definition, it.evadid.core.datastructures.language.AppLanguage.Python, English).replaceAll("\n", "")
      single(FlowShape.Empty, around(context.statement(BlockContainer.Rectangle, isStatement(role, path)), context.text(source, context.paints.text), context.paints.control,
        role, context), context)
    case BeSingleLineComment(comment) =>
      single(FlowShape.Directed(true, false), around(context.statement(BlockContainer.Comment, isStatement(role, path)), context.text(context.localized(comment), context.paints.text),
        context.mutedOnDrag(context.paints.control), role, context), context)
    case unparsable: BeExpressionUnparsable =>
      single(FlowShape.Empty, errorBox(unparsable.originalSource, role, path, context), context)
    case unsupported: BeExpressionUnsupported =>
      single(FlowShape.Directed(true, false), errorBox(unsupported.originalSource, role, path, context), context)
    case other =>
      single(FlowShape.Directed(true, false), errorBox(other.getClass.getSimpleName, role, path, context), context)
  }

  /** Whether the node at `path` is a statement: one of a sequence, or a library template's (drawn as the program). */
  private def isStatement(role: Option[BlockRole], path: BeNodePath): Boolean =
    role.exists(_.isInstanceOf[BlockRole.Statement]) || path == BeNodePath.root

  private def errorBox(source: String, role: Option[BlockRole], path: BeNodePath, context: Context): AppShapeElement[Double] =
    around(context.statement(BlockContainer.Rectangle, isStatement(role, path)), context.text(source, context.paints.text), context.paints.error, role, context)

  private def loop(expression: BeExpression, path: BeNodePath, condition: AppShapeElement[Double], header: List[AppShapeElement[Double]],
                   role: Option[BlockRole], context: Context): Block = {
    val body = child(expression, path, BodySequence(0), context).toList
    if context.withoutFlow then cBlock(List(header -> body), context.block(expression, context.paints.function), role, context)
    else nested(List(FlowShape.RepetitionSplit, FlowShape.RepetitionUnion), List(Some(condition), None), List(body), role, context,
      (FlowLine.Increase(FlowShape.RepetitionSplit, FlowShape.DownUp(false)) -> Some(condition)) :: body.flatMap(_.lines) ++
        List(FlowLine.Decrease(FlowShape.RepetitionUnion) -> None))
  }

  /** The expressions of a condition sequence, one below the other. */
  private def conditionExpression(expression: BeExpression, path: BeNodePath, role: it.evadid.vm.types.BeChildRole, context: Context): AppShapeElement[Double] = {
    val parts = child(expression, path, role, context).toList.flatMap(_.lines.flatMap(_._2))
    BlockElements.composite(Column(context.rendering, false, Horizontal.Left, Vertical.Top), parts, context.config(context.paints.control))
  }

  private def sequence(sequence: BeSequence, path: BeNodePath, context: Context): Block = {
    // Definitions are edited through the class diagram, free scripts are drawn beside the main program.
    val references = childrenWithSlots(sequence, context).filter {
      case BeExpressionReference(_, _: BeDefineFunction | _: BeDefineClass) => path != BeFreeScripts.main
      case _ => true
    }
    val empty = !references.exists(_.isInstanceOf[BeExpressionReference])
    val children = references.map {
      case BeExpressionReference(info, statement) =>
        node(statement, path / info.myRoleInParent, context, Some(BlockRole.Statement(path / info.myRoleInParent)))
      case BeExtensionPoint(_, info, dataType) => info.myRoleInParent match {
        case ExpressionInSequence(index) => placeholder(BeSequenceSlot(path, index), dataType, empty, context)
        case other => throw IllegalArgumentException(s"Unexpected sequence slot $other.")
      }
    }.toList
    val element =
      if context.withoutFlow then
        BlockElements.composite(if context.snap then Stacked(context.rendering.snapShapes.overlap) else PlainColumn,
          children.map(block => block.expression.getOrElse(block.element)), context.config(context.paints.control))
      else {
        val rows = children.map(block => if block.flow.nonEmpty && block.expression.nonEmpty then SequenceRow.FlowAndExpression else SequenceRow.Whole)
        val elements = children.flatMap(block => (block.flow, block.expression) match {
          case (Some(flow), Some(expression)) => List(flow, expression)
          case _ => List(block.element)
        })
        BlockElements.composite(SequenceRows(rows), elements, context.config(context.paints.control))
      }
    Block(element, None, None, children.flatMap(_.lines))
  }

  private def placeholder(slot: BeSequenceSlot, dataType: BeDataType, alone: Boolean, context: Context): Block =
    if context.view.slots == SlotDisplay.OnDrop then gap(slot, alone, context) else placeholderBlock(slot, dataType, context)

  /** An invisible slot without height between statements; its bounds keep its place for choosing the nearest
    * slot and for the destination marker (see [[destinationMarker]]). It is the same while dragging, so no block moves.
    * The only slot of an empty body keeps one row's height in the control-flow views, so the body stays open
    * (C-blocks give their bodies a minimum height themselves).
    */
  private def gap(slot: BeSequenceSlot, alone: Boolean, context: Context): Block = {
    val segment = context.segment
    val height = if alone && !context.withoutFlow then FlowShape.Directed(true, true).naturalSize(segment).height else 0.0
    val flow =
      if height > 0 then BlockElements.path(FlowDecorationPaths[Double](segment).buildControlFlowBackground(_),
        Dimension(FlowShape.Gap.naturalSize(segment).width, 0.0), context.config(context.background))
      else BlockElements.path(BlockPaths.buildRectangle(_), Dimension(FlowShape.Gap.naturalSize(segment).width, 0.0),
        context.config(context.paints.hidden))
    val bar = BlockElements.path(BlockPaths.buildRectangle(_), Dimension(segment * 8, height),
      context.config(context.paints.hidden, Some(BlockRole.Slot(slot))))
    Block(BlockElements.composite(Row(context.rendering, false, Horizontal.Left), List(flow, bar), context.config(context.paints.control)),
      Some(flow), Some(bar), List(FlowLine.Plain(FlowShape.Gap) -> Some(bar)))
  }

  private def placeholderBlock(slot: BeSequenceSlot, dataType: BeDataType, context: Context): Block = {
    val highlight = context.highlight
    val paint =
      if !highlight.dragging then context.paints.mutedFunction
      else if highlight.destination.contains(slot) then context.paints.destination
      else if highlight.accepting.contains(slot) then context.paints.accepting
      else context.paints.error
    val outline = container(dataType)
    single(FlowShape.Directed(true, true), BlockElements.path(outline.draw(_, context.rendering),
      outline.naturalSize, context.config(paint, Some(BlockRole.Slot(slot)))), context)
  }

  private def container(dataType: BeDataType): BlockContainer = dataType match {
    case BeDataType.String => BlockContainer.Text
    case BeDataType.Numeric | BeDataType.Int | BeDataType.Error => BlockContainer.Numeric
    case BeDataType.Boolean => BlockContainer.Boolean
    case BeDataType.Date => BlockContainer.Date
    case BeDataType.Unit => BlockContainer.Unit
    case _ => BlockContainer.Duck
  }

  private def functionCall(call: BeFunctionCall, path: BeNodePath, context: Context, role: Option[BlockRole]): AppShapeElement[Double] = {
    val parameters = call.structureInfo.getChildrenAsReference(GlobalScope()).collect {
      case BeExpressionReference(info @ _, value) if info.myRoleInParent.isInstanceOf[FunctionParameter] =>
        info.myRoleInParent.asInstanceOf[FunctionParameter].nr -> node(value, path / info.myRoleInParent, context, this.value(path / info.myRoleInParent))
    }.sortBy(_._1).flatMap(_._2.expression).toList
    val name = context.text(context.localized(call.funcDef.functionTypeInfo.displayName.asLanguageMap(NamingStyle.SnakeCase)), context.label)
    val position = call.funcDef.functionTypeInfo.displayNamePosition
    val content = BlockElements.composite(Row(context.rendering),
      parameters.take(position) ++ (name :: parameters.drop(position)), context.config(context.paints.control))
    // In a Snap script every statement is a command.
    val output = context.outline(if context.snap && isStatement(role, path) then BeDataType.Unit else call.funcDef.outputs.fold(BeDataType.Unit)(_.variableType))
    around(output, content, context.block(call, context.paints.function), role, context)
  }

  /** Literals show their own text, variables their name. */
  private def useValue(used: BeUseValue, context: Context, role: Option[BlockRole]): AppShapeElement[Double] = used.value match {
    case literal: BeDataValueLiteral if context.snap =>
      val slot = literal.currentType match {
        case BeDataType.Int | BeDataType.Numeric => BlockContainer.SnapNumberSlot
        case BeDataType.Boolean => BlockContainer.SnapPredicate
        case _ => BlockContainer.SnapTextSlot
      }
      // Snap's text slots hold the text itself, as Snap's inputs write it.
      val shown = if slot == BlockContainer.SnapTextSlot then SnapInputCodec.stripQuotes(literal.literalString) else literal.literalString
      around(slot, context.text(shown, context.paints.text), context.paints.snapSlot, role, context)
    case BeDataValueUnit() if context.snap =>
      around(BlockContainer.SnapTextSlot, context.text("", context.paints.text), context.paints.snapSlot, role, context)
    case BeUseValueReference(reference) if context.snap =>
      around(context.outline(reference.variableType), context.text(context.localized(reference.name.asLanguageMap(NamingStyle.SnakeCase)),
        context.label), context.block(used, context.paints.variableUse), role, context)
    case BeDataValueLiteral(text) =>
      around(BlockContainer.Literal, context.text(text, context.paints.text), context.paints.literal, role, context)
    case BeDataValueUnit() =>
      around(BlockContainer.Literal, context.text("", context.paints.text), context.paints.literal, role, context)
    case BeUseValueReference(reference) =>
      around(container(reference.variableType), context.text(context.localized(reference.name.asLanguageMap(NamingStyle.SnakeCase)),
        context.paints.text), context.paints.variableUse, role, context)
  }

  private def defineVariable(variable: BeDefineVariable, context: Context, role: Option[BlockRole] = None): AppShapeElement[Double] =
    if context.snap then around(context.outline(variable.variableType), context.text(context.localized(
      variable.name.asLanguageMap(NamingStyle.SnakeCase)), context.label), context.block(variable, context.paints.variableDefinition), role, context)
    else around(container(variable.variableType), context.text(context.localized(variable.name.asLanguageMap(NamingStyle.SnakeCase)),
      context.paints.invertedText), context.paints.variableDefinition, role, context)

  /** A control structure: flow-change rows with optional expressions, separated by indented bodies. */
  private def nested(changes: List[FlowShape], expressions: List[Option[AppShapeElement[Double]]], bodies: List[List[Block]],
                     role: Option[BlockRole], context: Context, lines: List[(FlowLine, Option[AppShapeElement[Double]])]): Block = {
    val segment = context.segment
    val leftColumn = segment * FlowShape.columnSegments
    val flowWidth = leftColumn * 2
    val expressionSizes = expressions.map(_.map(BlockElements.size))
    val bodySizes = bodies.map(_.map(block => BlockElements.size(block.element)))
    val changeHeights = changes.zip(expressionSizes).map((shape, size) => (size.map(_.height).toList :+ shape.naturalSize(segment).height).max)
    val bodyHeights = bodySizes.map(_.map(_.height).sum)
    val sections = changeHeights.zip(bodyHeights)
    val tops = sections.scanLeft(0.0) { case (top, (change, body)) => top + change + body }
    val placedExpressions = expressions.zip(expressionSizes).zip(sections).zip(tops).collect {
      case (((Some(expression), Some(size)), (change, _)), top) => expression -> Bounds(Point(flowWidth, top + (change - size.height) / 2), size)
    }
    val placedBodies = bodies.zip(bodySizes).zip(sections).zip(tops).flatMap { case (((blocks, sizes), (change, _)), top) =>
      blocks.map(_.element).zip(sizes.zip(sizes.scanLeft(top + change)(_ + _.height)).map((size, y) => Bounds(Point(leftColumn, y), size)))
    }
    val content = placedBodies ++ placedExpressions
    val size = Fixed(content.map(_._2)).minimum(Nil).ensureWidth(flowWidth * 2).ensureHeight(changeHeights.sum + bodyHeights.sum)
    val background = BlockElements.path(bounds => nestedBackground(bounds, changeHeights, bodyHeights, leftColumn, flowWidth, segment),
      size, context.config(context.background))
    val element = BlockElements.composite(Fixed(Bounds(Point(0.0, 0.0), size) :: content.map(_._2)),
      background :: content.map(_._1), context.config(context.paints.control, role))
    Block(element, None, None, lines)
  }

  /** A Snap!-like C-block: header rows (keywords and expressions), each followed by its indented body, and a
    * closing bar. Empty bodies keep a mouth of minimal height. In Snap's look it is Snap's C-block.
    */
  private def cBlock(sections: List[(List[AppShapeElement[Double]], List[Block])], paint: BlockPaint, role: Option[BlockRole],
                     context: Context): Block = {
    val headers = sections.map((parts, _) => BlockElements.composite(Row(context.rendering), parts, context.config(context.paints.control)))
    val bodies = sections.map((_, blocks) => BlockElements.composite(if context.snap then Stacked(context.rendering.snapShapes.overlap) else PlainColumn,
      blocks.map(_.element), context.config(context.paints.control)))
    val (size, placed, outline) =
      if context.snap then snapCLayout(headers, bodies, context) else evaCLayout(headers, bodies, context)
    val content = headers.zip(placed.take(headers.size)) ++ bodies.zip(placed.drop(headers.size))
    val drawn = BlockElements.path(outline, size, context.config(paint))
    val element = BlockElements.composite(Fixed(Bounds(Point(0.0, 0.0), size) :: content.map(_._2)),
      drawn :: content.map(_._1), context.config(context.paints.control, role))
    Block(element, None, None, Nil)
  }

  private type CLayout = (Dimension[Double], List[Bounds[Double]], Bounds[Double] => SvgPathBuilder[Double])

  /** Size, bounds of the headers then of the bodies, and outline of an Eva C-block. */
  private def evaCLayout(headers: List[AppShapeElement[Double]], bodies: List[AppShapeElement[Double]], context: Context): CLayout = {
    val segment = context.segment
    val arm = segment * 1.5
    val headerSizes = headers.map(BlockElements.size)
    val bodySizes = bodies.map(BlockElements.size)
    val headerHeights = headerSizes.map(_.height.max(segment * 2.4))
    val bodyHeights = bodySizes.map(_.height.max(segment * 1.6))
    val footer = segment * 1.2
    val width = (segment * 8 :: headerSizes.map(_.width + segment) ++ bodySizes.map(arm + _.width)).max
    val tops = headerHeights.zip(bodyHeights).scanLeft(0.0) { case (top, (header, body)) => top + header + body }
    val placedHeaders = headerSizes.zip(headerHeights).zip(tops).map { case ((size, height), top) =>
      Bounds(Point(segment / 2, top + (height - size.height) / 2), size)
    }
    val placedBodies = bodySizes.zip(headerHeights).zip(tops).map { case ((size, header), top) => Bounds(Point(arm, top + header), size) }
    (Dimension(width, tops.last + footer), placedHeaders ++ placedBodies, cOutline(_, headerHeights.zip(bodyHeights), arm, footer))
  }

  /** Snap's C-block (`SyntaxElementMorph.fixLayout`): each header line, then its C-slot reaching to the right edge and
    * holding its blocks a corner below its top; the last block's bump covers the arm below.
    */
  private def snapCLayout(headers: List[AppShapeElement[Double]], bodies: List[AppShapeElement[Double]], context: Context): CLayout = {
    val shapes = context.rendering.snapShapes
    val headerSizes = headers.map(BlockElements.size)
    val bodySizes = bodies.map(BlockElements.size)
    val slotHeights = bodySizes.map(size => if size.height > 0 then size.height + shapes.corner else shapes.emptySlotHeight)
    val headerTops = headerSizes.zip(slotHeights).scanLeft(shapes.commandBefore.height) { case (top, (header, slot)) => top + header.height + slot }
    val slotTops = headerTops.zip(headerSizes).map((top, header) => top + header.height)
    val width = (shapes.minimumCommandWidth ::
      headerSizes.map(shapes.commandBefore.width + _.width + shapes.commandAfter.width) ++
      bodySizes.map(size => (size.width + shapes.cSlotPadding * 2).max(shapes.minimumSlotWidth) + shapes.labelPadding)).max
    val placedHeaders = headerSizes.zip(headerTops).map((size, top) => Bounds(Point(shapes.commandBefore.width, top), size))
    val placedBodies = bodySizes.zip(slotTops).map((size, top) => Bounds(Point(shapes.arm, top + shapes.corner), size))
    (Dimension(width, headerTops.last + shapes.footer), placedHeaders ++ placedBodies, shapes.cBlock(_, slotTops.zip(slotHeights)))
  }

  private def cOutline(bounds: Bounds[Double], sections: List[(Double, Double)], arm: Double, footer: Double): SvgPathBuilder[Double] = {
    val inner = bounds.width - arm
    val sides = sections.foldLeft(SvgPathBuilder(bounds.startPoint).horizontalLineWithWidth(bounds.width)) { case (path, (header, body)) =>
      path.verticalLineWithHeight(header).horizontalLineWithWidth(-inner).verticalLineWithHeight(body).horizontalLineWithWidth(inner)
    }
    sides.verticalLineWithHeight(footer).horizontalLineWithWidth(-bounds.width).closePath()
  }

  /** The headers of C-blocks as templates: `_` marks where the condition or count goes in each language. */
  private object Keywords {
    private def template(english: String, german: String, french: String, ukrainian: String, russian: String,
                         turkish: String, danish: String, spanish: String): LanguageMap[HumanLanguage] = {
      def content(text: String) = LanguageMapContent.Text(text, LanguageMapContent.TextFormat.Template)
      LanguageMap.tabulate[HumanLanguage](Map(AppLanguage.English -> english, AppLanguage.German -> german,
        AppLanguage.French -> french, AppLanguage.Ukrainian -> ukrainian, AppLanguage.Russian -> russian,
        AppLanguage.Turkish -> turkish, AppLanguage.Danish -> danish, AppLanguage.Spanish -> spanish).view.mapValues(content).toMap)
        .withFallback(LanguageMap.universal(content(english)))
    }

    val ifThen: LanguageMap[HumanLanguage] = template("if _", "falls _", "si _", "якщо _", "если _", "eğer _ ise", "hvis _", "si _")
    val elseWord: LanguageMap[HumanLanguage] = template("else", "sonst", "sinon", "інакше", "иначе", "değilse", "ellers", "si no")
    val repeatTimes: LanguageMap[HumanLanguage] = template("repeat _ times", "wiederhole _ mal", "répéter _ fois", "повторити _ разів",
      "повторить _ раз", "_ kez tekrarla", "gentag _ gange", "repetir _ veces")
    val repeatWhile: LanguageMap[HumanLanguage] = template("repeat while _", "wiederhole solange _", "répéter tant que _", "повторювати поки _",
      "повторять пока _", "_ olduğu sürece tekrarla", "gentag mens _", "repetir mientras _")
    // As Snap's dictionaries (lang-xx.js) translate its `set` and `when … clicked` blocks.
    val setTo: LanguageMap[HumanLanguage] = template("set _ to _", "setze _ auf _", "mettre _ à _", "надати _ значення _",
      "установить _ знач. _", "_ ayarını _ yap", "sæt _ til _", "fijar _ a _")
    val whenFlagClicked: LanguageMap[HumanLanguage] = template("when _ clicked", "Wenn _ angeklickt", "Quand _ est pressé",
      "коли натиснуто _", "при нажатии на _", "_ tıklanınca", "når _ klikkes", "cuando se pulse _")
    val forEachIn: LanguageMap[HumanLanguage] = template("for each _ in _", "für jedes _ in _", "pour chaque _ dans _", "для кожного _ у _",
      "для каждого _ в _", "her _ için _ içinde", "for hver _ i _", "para cada _ en _")
  }

  private def nestedBackground(bounds: Bounds[Double], changeHeights: List[Double], bodyHeights: List[Double],
                               leftColumn: Double, flowWidth: Double, segment: Double): SvgPathBuilder[Double] = {
    val extra = bounds.width - flowWidth
    val right = flowWidth - leftColumn
    val top = SvgPathBuilder(bounds.startPoint).addControlFlowConnector(segment).horizontalLineWithWidth(right).horizontalLineWithWidth(extra)
    val sections = changeHeights.zip(bodyHeights).foldLeft(top) { case (path, (change, body)) =>
      path.verticalLineWithHeight(change).horizontalLineWithWidth(-extra).addControlFlowConnector(-segment, true)
        .verticalLineWithHeight(body).addControlFlowConnector(segment).horizontalLineWithWidth(extra)
    }
    changeHeights.lastOption.fold(sections)(last => sections.verticalLineWithHeight(last).horizontalLineWithWidth(-extra)
      .horizontalLineWithWidth(-right).addControlFlowConnector(-segment, true).closePath())
  }
}
