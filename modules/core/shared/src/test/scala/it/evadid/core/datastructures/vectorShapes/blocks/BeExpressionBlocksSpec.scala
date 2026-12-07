package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.vm.conversion.ReadText


import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.FlowchartTestPlatform
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.atomar.AppShapeDrawingRoutineElement
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.tree.{BeBlockLibrary, BeNodePath, BeProgramEditing}
import munit.FunSuite

class BeExpressionBlocksSpec extends FunSuite {
  override def beforeAll(): Unit = FlowchartTestPlatform.setup()
  override def afterAll(): Unit = FlowchartTestPlatform.cleanup()

  private val program = ReadText.pythonProgram("""import turtle
      |# draw
      |x = 3
      |for _ in range(4):
      |    forward(100)
      |    right(90)
      |while x < 5:
      |    x = x + 1
      |if x > 2:
      |    penup()
      |else:
      |    pendown()
      |""".stripMargin)

  private def leaves(node: AppElementRendered[Double]): List[AppElementRendered[Double]] =
    if node.children.isEmpty then List(node) else node.children.flatMap(leaves)

  private def laidOut(view: BlockView, highlight: BlockHighlight = BlockHighlight()) =
    BlockElements.layout(BeExpressionBlocks.program(program, view, highlight = highlight))

  test("every view lays out finite, non-empty drawings") {
    ControlFlowDisplay.values.foreach { display =>
      val rendered = laidOut(BlockView(controlFlow = display))
      assert(rendered.outerBounds.width > 0 && rendered.outerBounds.height > 0, display)
      assert(leaves(rendered).forall(leaf => leaf.myBounds.startX.isFinite && leaf.myBounds.startY.isFinite), display)
    }
  }

  test("slots, statements and values carry their editor roles") {
    val roles = BlockElements.roles(laidOut(BlockView())).map(_._1)
    assertEquals(roles.collect { case BlockRole.Slot(slot) => slot }.toSet, BeProgramEditing.slots(program).toSet)
    val statements = roles.collect { case BlockRole.Statement(path) => path }
    assert(statements.nonEmpty)
    assert(statements.forall(path => BeProgramEditing.find(program, path).nonEmpty), statements)
    val literals = roles.collect { case BlockRole.Value(path) => path }
    assert(literals.exists(path => BeProgramEditing.find(program, path).exists(_.toString.contains("BeDataValueLiteral(100)"))), literals)
    assert(BlockElements.roles(laidOut(BlockView(SlotDisplay.Hidden))).forall(!_._1.isInstanceOf[BlockRole.Slot]))
  }

  private def snapLook(view: BlockView) =
    BlockElements.layout(BeExpressionBlocks.program(program, view, BlockRenderingConfig(look = BlockLook.Snap)))

  test("Snap's look offers the same slots, statements, values and variables to edit as Eva's") {
    def roles(rendered: AppElementRendered[Double]) = BlockElements.roles(rendered).map(_._1).toSet
    assertEquals(roles(snapLook(BlockView())), roles(laidOut(BlockView(controlFlow = ControlFlowDisplay.Hidden))))
  }

  test("Snap's look draws neither control flow nor placeholder rows".tag(it.evadid.workbook.support.DesignDecision)) {
    assertEquals(snapLook(BlockView(SlotDisplay.Always, ControlFlowDisplay.Full)).outerBounds,
      snapLook(BlockView(SlotDisplay.OnDrop, ControlFlowDisplay.Hidden)).outerBounds)
  }

  test("placeholders show where a dragged block may go") {
    val slots = BeProgramEditing.slots(program)
    val highlight = BlockHighlight(dragging = true, accepting = slots.take(2).toSet, destination = slots.headOption)
    val rendered = laidOut(BlockView(SlotDisplay.Always), highlight)
    def paintOf(role: BlockRole) = leaves(rendered).collectFirst {
      case leaf if leaf.elementConfig.asInstanceOf[BlockElementConfig].role.contains(role) => leaf.elementConfig.asInstanceOf[BlockElementConfig].paint
    }.get
    val paints = BlockRenderingConfig().paints
    assertEquals(paintOf(BlockRole.Slot(slots.head)), paints.destination)
    assertEquals(paintOf(BlockRole.Slot(slots(1))), paints.accepting)
    assertEquals(paintOf(BlockRole.Slot(slots.last)), paints.error)
    assertEquals(BlockElements.roles(laidOut(BlockView(SlotDisplay.Always))).map(_._2), BlockElements.roles(rendered).map(_._2))
  }

  test("by default slots take no space and a marker over the destination moves no block") {
    val slots = BeProgramEditing.slots(program)
    // The first and last slot of the program and one inside a block body stand for every destination.
    val nested = slots.find(_.sequence != slots.head.sequence)
    assert(nested.nonEmpty)
    val destinations = (slots.headOption ++ nested ++ slots.lastOption).toList.distinct
    def slotBounds(rendered: AppElementRendered[Double]) = BlockElements.roles(rendered).collect { case (BlockRole.Slot(slot), bounds) => slot -> bounds }.toMap
    ControlFlowDisplay.values.foreach { display =>
      val idle = laidOut(BlockView(controlFlow = display))
      assert(slotBounds(idle).values.forall(_.height == 0.0), display)
      assert(idle.outerBounds.height < laidOut(BlockView(SlotDisplay.Always, display)).outerBounds.height, display)
      destinations.foreach { destination =>
        val dragging = laidOut(BlockView(controlFlow = display), BlockHighlight(dragging = true, accepting = slots.toSet, destination = Some(destination)))
        assertEquals(BlockElements.roles(dragging), BlockElements.roles(idle), (display, destination))
        assertEquals(dragging.outerBounds, idle.outerBounds, (display, destination))
      }
    }
  }

  test("C-block headers place their expression where the language's template puts it") {
    import it.evadid.core.datastructures.language.AppLanguage.{English, Turkish}
    def texts(language: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage) = {
      val rendered = BlockElements.layout(BeExpressionBlocks.template(BeBlockLibrary.turtle.templates(6).statement,
        BlockRenderingConfig(language = language)))
      leaves(rendered).collect { case leaf if leaf.baseElement.isInstanceOf[it.evadid.core.datastructures.vectorShapes.atomar.AppShapeTextElement[?]] =>
        leaf.baseElement.asInstanceOf[it.evadid.core.datastructures.vectorShapes.atomar.AppShapeTextElement[?]].text -> leaf.myBounds.startX
      }.sortBy(_._2).map(_._1)
    }
    assertEquals(texts(English), List("repeat", "4", "times"))
    assertEquals(texts(Turkish), List("4", "kez tekrarla"))
  }

  test("the only slot of an empty body keeps one row open, also while dragging") {
    val emptyLoop = ReadText.pythonProgram("for _ in range(4):\n    pass\nforward(10)\n")
    val slots = BeProgramEditing.slots(emptyLoop)
    val body = slots.filter(_.sequence != BeNodePath.root / it.evadid.vm.types.BeChildRole.BodySequence(0))
    assertEquals(body.size, 1)
    ControlFlowDisplay.values.foreach { display =>
      val view = BlockView(controlFlow = display)
      val idle = BlockElements.layout(BeExpressionBlocks.program(emptyLoop, view))
      val heights = BlockElements.roles(idle).collect { case (BlockRole.Slot(slot), bounds) => slot -> bounds.height }.toMap
      assert(slots.filterNot(body.contains).forall(heights(_) == 0.0), (display, heights))
      if display != ControlFlowDisplay.Hidden then assert(heights(body.head) > 0.0, (display, heights))
      val dragging = BlockElements.layout(BeExpressionBlocks.program(emptyLoop, view,
        highlight = BlockHighlight(dragging = true, accepting = slots.toSet, destination = body.headOption)))
      assertEquals(BlockElements.roles(dragging), BlockElements.roles(idle), display)
    }
  }

  test("without control flow, control structures are C-blocks around their indented bodies") {
    val rendered = laidOut(BlockView(controlFlow = ControlFlowDisplay.Hidden))
    val placed = BlockElements.roles(rendered).collect { case (BlockRole.Statement(path), bounds) => path -> bounds }.toMap
    import it.evadid.vm.code.controlStructures.{BeIfElse, BeRepeatNr, BeWhile}
    val structures = placed.filter((path, _) => BeProgramEditing.find(program, path).exists {
      case BeIfElse(_, _, _) | BeWhile(_, _) | BeRepeatNr(_, _) => true
      case _ => false
    })
    assertEquals(structures.size, 3)
    structures.foreach { (path, outer) =>
      val inner = placed.filter((other, _) => other != path && path.contains(other)).values
      assert(inner.nonEmpty, path)
      assert(inner.forall(bounds => bounds.startX > outer.startX && bounds.startY > outer.startY && bounds.endY < outer.endY), (path, outer, inner))
    }
  }

  test("the control-flow overlay rows line up with the block rows") {
    val segment = BlockRenderingConfig().segmentSize
    val rendered = laidOut(BlockView())
    val blocks = rendered.children.head
    assertEquals(blocks.outerBounds.startPoint, Point(0.0, segment))
    val starterBackground = leaves(blocks).head
    assert(starterBackground.baseElement.isInstanceOf[AppShapeDrawingRoutineElement[?]])
    assertEquals(starterBackground.myBounds.startY, segment)
    assertEquals(starterBackground.myBounds.height, segment * 3)
  }

  test("library templates draw labelled control structures and plain commands") {
    BeBlockLibrary.turtle.templates.foreach { template =>
      val size = BlockElements.size(BeExpressionBlocks.template(template.statement))
      assert(size.width > 0 && size.height > 0, template)
    }
    assert(BlockElements.roles(BlockElements.layout(BeExpressionBlocks.program(BeProgram.empty, BlockView()))).nonEmpty)
    assert(BeProgramEditing.find(program, BeNodePath.root).nonEmpty)
  }

  test("typed references, unit values and source errors remain drawable and addressable") {
    import it.evadid.vm.code.abstractions.BeExpression
    import it.evadid.vm.code.controlStructures.BeSequence
    import it.evadid.vm.code.defining.BeDefineVariable
    import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
    import it.evadid.vm.code.others.BeStartProgram
    import it.evadid.vm.code.usage.BeUseValue
    import it.evadid.vm.naming.BeEntityName
    import it.evadid.vm.types.{BeDataType, BeDataValueUnit, BeUseValueReference}
    val references = List(BeDataType.String, BeDataType.Boolean, BeDataType.Date, BeDataType.Unit, BeDataType.AnyType)
      .map(kind => BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString("value"), kind)), None))
    val statements = references ++ List(BeUseValue(BeDataValueUnit(), None),
      BeExpressionUnparsable("unfinished(", "missing input"), BeExpressionUnsupported("unknown construct"))
    val rendered = BlockElements.layout(BeExpressionBlocks.program(
      BeProgram(BeStartProgram(Some(BeSequence.optionalBody(statements)))), BlockView()))
    assert(rendered.outerBounds.width > 0 && rendered.outerBounds.height > 0)
    assert(leaves(rendered).forall(leaf => leaf.myBounds.width.isFinite && leaf.myBounds.height.isFinite))
    val roles = BlockElements.roles(rendered).map(_._1)
    assertEquals(roles.collect { case BlockRole.Statement(path) => path }.distinct.size, statements.size)
  }
}
