package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.conversion.ProgrammingStateConverter

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Python}
import it.evadid.core.datastructures.vectorShapes.blocks.{BeExpressionBlocks, BlockElements, BlockRole, BlockView}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.vm.BeProgram
import it.evadid.vm.code.controlStructures.BeRepeatNr
import it.evadid.vm.editing.tree.{BeBlockLibrary, BeNodePath, BeProgramEditing, BeSequenceSlot}
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence, FunctionParameter}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression}
import org.scalajs.dom

import scala.scalajs.js

class BlockProgramEditorSpec extends EditorDomSuite {
  private def python(source: String): BeProgram = BeProgram(ProgrammingStateConverter.toBeExpression(
    it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.single(it.evadid.core.datastructures.language.AppLanguage.Python, source,
      Set.empty)).orThrow.expression)
  override def beforeAll(): Unit = {
    super.beforeAll()
    val context = js.Dynamic.literal(font = "", measureText = ((text: String) => js.Dynamic.literal(
      width = text.length * 7.0, actualBoundingBoxAscent = 10.0, actualBoundingBoxDescent = 2.0)): js.Function1[String, js.Dynamic])
    js.Dynamic.global.window.HTMLCanvasElement.prototype.getContext = ((_: js.Any) => context): js.Function1[js.Any, js.Dynamic]
  }

  private val labels = BlockEditorLabels.fromContent(id => Val(id.entryKey))
  private val main = BeNodePath.root / BodySequence(0)
  private val program = python("forward(100)\nfor _ in range(4):\n    right(90)\n")
  private def roles(of: BeProgram) = BlockElements.roles(BlockElements.layout(BeExpressionBlocks.program(of, BlockView())))
  private def centerOf(role: BlockRole) = roles(program).collectFirst { case (`role`, bounds) => bounds.centerPoint }.get

  test("a press picks the innermost statement and value under the pointer") {
    val distance = main / ExpressionInSequence(0) / FunctionParameter(0)
    val (source, literal) = BlockDragging.pressAt(program, roles(program), centerOf(BlockRole.Value(distance)))
    assertEquals(literal, Some(BlockRole.Value(distance)))
    assertEquals(source.collect { case DragSource.Moving(path, _) => path }, Some(main / ExpressionInSequence(0)))
    val nested = main / ExpressionInSequence(1) / BodySequence(0) / ExpressionInSequence(0)
    val (inner, _) = BlockDragging.pressAt(program, roles(program), centerOf(BlockRole.Statement(nested)))
    assertEquals(inner.collect { case DragSource.Moving(path, _) => path }, Some(nested))
  }

  test("a dragged loop accepts every slot outside itself and drops at the nearest one") {
    val loopPath = main / ExpressionInSequence(1)
    val loop = BeProgramEditing.find(program, loopPath).get
    val accepted = BlockDragging.accepted(program, DragSource.Moving(loopPath, loop))
    assert(accepted.contains(BeSequenceSlot(main, 0)))
    assert(!accepted.exists(slot => loopPath.contains(slot.sequence)), accepted)
    val target = BlockDragging.nearest(roles(program), accepted, centerOf(BlockRole.Slot(BeSequenceSlot(main, 0)))).map(_._1)
    assertEquals(target, Some(BeSequenceSlot(main, 0)))
    val moved = BlockDragging.drop(program, DragSource.Moving(loopPath, loop), target.get).toOption.get
    assert(BeProgramEditing.find(moved, main / ExpressionInSequence(0)).exists(_.isInstanceOf[BeRepeatNr]))
    val discarded = BlockDragging.discard(program, DragSource.Moving(loopPath, loop)).toOption.get
    assertEquals(BeProgramEditing.slots(discarded), Seq(BeSequenceSlot(main, 0), BeSequenceSlot(main, 1)))
  }

  test("a statement dropped far from every slot and its origin becomes a free script, and back") {
    val first = main / ExpressionInSequence(0)
    val moving = DragSource.Moving(first, BeProgramEditing.find(program, first).get)
    val placed = roles(program)
    val origin = centerOf(BlockRole.Statement(first))
    val accepted = BlockDragging.accepted(program, moving)
    val reach = BlockDragging.defaultReach
    assertEquals(BlockDragging.decide(placed, accepted, origin, Some(origin), reach) match {
      case DropDecision.Insert(_) => "insert"
      case other => other.toString
    }, "insert")
    val far = Point(origin.x + 1000, origin.y + 1000)
    assertEquals(BlockDragging.decide(placed, accepted, far, Some(origin), reach), DropDecision.Detach)
    assertEquals(BlockDragging.decide(placed, Set.empty, origin, Some(origin), reach), DropDecision.Stay)

    val detached = BlockDragging.apply(program, moving, DropDecision.Detach).toOption.get
    val scripts = it.evadid.vm.editing.tree.BeFreeScripts.of(detached)
    assertEquals(scripts.map(_._2.functionTypeInfo.displayName.universalInterpretation()), Seq("unused_code"))
    val freeRoles = roles(detached).collect { case (BlockRole.Statement(path), bounds) if scripts.head._1.contains(path) => bounds }
    assertEquals(freeRoles.size, 1)
    assert(freeRoles.head.startX > roles(detached).collect { case (BlockRole.Statement(path), bounds) if path.roles.size == 2 => bounds.endX }.max)
    // Moving the free script's only statement back empties the script, which then disappears.
    val freeStatement = scripts.head._1 / BodySequence(0) / ExpressionInSequence(0)
    val back = BlockDragging.apply(detached, DragSource.Moving(freeStatement, BeProgramEditing.find(detached, freeStatement).get),
      DropDecision.Insert(BeSequenceSlot(main, 0))).toOption.get
    assertEquals(it.evadid.vm.editing.tree.BeFreeScripts.of(back), Seq.empty)
    assertEquals(BeProgramEditing.find(back, first), BeProgramEditing.find(program, first))
  }

  test("appending a template adds it to the end of the main program") {
    val template = BeBlockLibrary.turtle.templates.head.statement
    val appended = BlockDragging.appended(program, template, it.evadid.vm.editing.tree.BeFocus.Main).get
    assertEquals(BeProgramEditing.find(appended, main / ExpressionInSequence(2)), Some(template))
    assertEquals(BeProgramEditing.find(appended, main / ExpressionInSequence(1) / BodySequence(0) / ExpressionInSequence(1)), None)
  }

  test("a press only becomes a drag past the threshold and only with a source") {
    val start = Point(10.0, 10.0)
    val press = Press(Some(DragSource.Template(program.fullProgram)), None, start, start, false, None, None, BlockDragging.defaultReach)
    assert(!press.movedTo(Point(12.0, 12.0), None).active)
    assert(press.movedTo(Point(20.0, 10.0), None).active)
    assert(!press.copy(source = None).movedTo(Point(40.0, 10.0), None).active)
  }

  private def editor(start: BeProgram): (Var[BeProgram], BlockProgramEditor, () => Unit) = {
    val state = Var(start)
    val edited = BlockProgramEditor(state, BeBlockLibrary.turtle, labels)
    (state, edited, mount(div(cls := "block-program-editor-spec", edited.getDomElement())))
  }
  /** jsdom is shared by all specs: only this spec's elements count. */
  private def root: dom.Element = dom.document.querySelector(".block-program-editor-spec")
  private def click(selector: String, index: Int = 0): Unit =
    root.querySelectorAll(selector)(index).asInstanceOf[dom.html.Element].click()
  private def typeInto(selector: String, text: String): Unit = {
    val field = root.querySelector(selector).asInstanceOf[dom.html.Input]
    field.value = text
    field.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("input", js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
  }
  private def keyDown(selector: String, key: String): Unit =
    root.querySelector(selector).dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.KeyboardEvent)("keydown",
      js.Dynamic.literal(key = key, bubbles = true)).asInstanceOf[dom.Event])

  test("the value popup applies only a draft of the value's type, explaining a rejection; Escape changes nothing") {
    // With the turtle library, the distance is a number.
    val turtle = BeProgram(ProgrammingStateConverter.toBeExpression(it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased.single(
      Python, "forward(100)\nfor _ in range(4):\n    right(90)\n", it.evadid.vm.conversion.dependencies.KnownDependencies.libraries)).orThrow.expression)
    val state = Var(turtle)
    val values = BlockValueEditor(state, labels, BlockWorkspace())
    val unmount = mount(div(cls := "block-program-editor-spec", values.popup))
    def input = root.querySelector(".block-editor__popup-input")
    def applyDisabled = root.querySelector(".block-editor__popup-apply").asInstanceOf[dom.html.Button].disabled
    def open(path: BeNodePath): Unit = values.open.onNext(path -> it.evadid.core.datastructures.geometry.Bounds(Point(0.0, 0.0),
      it.evadid.core.datastructures.geometry.Dimension(10.0, 10.0)))
    try {
      val distance = main / ExpressionInSequence(0) / FunctionParameter(0)
      open(distance)
      typeInto(".block-editor__popup-input", "abc")
      assertEquals(input.getAttribute("aria-invalid"), "true")
      assert(applyDisabled, "invalid values cannot be applied")
      assert(root.querySelector(".block-editor__popup [role=alert]").textContent.nonEmpty, "the rejection is explained")
      typeInto(".block-editor__popup-input", "40+2")
      assertEquals(input.getAttribute("aria-invalid"), "false")
      assert(!applyDisabled)
      keyDown(".block-editor__popup-input", "Enter")
      assertEquals(root.querySelector(".block-editor__popup"), null, "applying closes the popup")
      assertEquals(it.evadid.vm.editing.tree.BeValueInput.textAt(state.now(), distance), Some("42"))

      val count = main / ExpressionInSequence(1) / ExpressionInSequence(0)
      open(count)
      typeInto(".block-editor__popup-input", "2.5")
      assert(applyDisabled, "repeat counts are whole numbers")
      keyDown(".block-editor__popup-input", "Escape")
      assertEquals(root.querySelector(".block-editor__popup"), null)
      assertEquals(it.evadid.vm.editing.tree.BeValueInput.textAt(state.now(), count), Some("4"))
    } finally unmount()
  }

  test("the body chooser opens a function's body, where a new variable starts with its default") {
    val (state, _, unmount) = editor(python("def spin(n: int):\n    print(n)\nspin(1)\n"))
    try {
      val chooser = root.querySelector(".block-editor__focus").asInstanceOf[dom.html.Select]
      assertEquals((0 until chooser.options.length).map(chooser.options(_).value), Seq("main", "spin"))
      chooser.value = "spin"
      chooser.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("change", js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
      assertEquals(root.querySelector(".block-editor__focus").asInstanceOf[dom.html.Select].value, "spin")
      // The keyboard alternative of the variable block opens its dialog for the focused body.
      keyDown(".block-editor__template:nth-last-child(2)", "Enter")
      typeInto(".block-editor__variable-name", "count")
      click(".block-editor__variable-popup .block-editor__popup-apply")
      val body = it.evadid.vm.editing.tree.BeProgramStructure.definitions(state.now()).find(_.name == "spin").get.function.body.body
      assertEquals(body.toList.collect { case it.evadid.vm.code.usage.BeAssignVariable(target, value) => target.name.spelling() -> value },
        List("count" -> it.evadid.vm.editing.tree.BeProgramStructure.defaultValue(it.evadid.vm.types.BeDataType.Int)))
    } finally unmount()
  }

  test("Snap's look offers every library block once, by Snap category, and the chosen category's only".tag(it.evadid.homepage.support.DesignDecision)) {
    val (_, _, unmount) = editor(python("forward(10)\n"))
    try {
      def templates = root.querySelectorAll(".block-editor__template").length
      val all = templates
      val look = root.querySelector(".block-editor__toolbar select").asInstanceOf[dom.html.Select]
      look.value = "Snap"
      look.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("change", js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
      val categories = (0 until root.querySelectorAll(".block-editor__categories button").length)
        .map(root.querySelectorAll(".block-editor__categories button")(_).textContent)
      // The turtle library: motion and pen commands, loops and branches, and the variable blocks.
      assertEquals(categories, Seq("blockeditor-category-motion", "blockeditor-category-pen", "blockeditor-category-control",
        "blockeditor-category-variables"))
      val offered = categories.indices.map { index =>
        click(".block-editor__categories button", index)
        assertEquals(root.querySelectorAll(".block-editor__categories button[aria-pressed=true]")(0).textContent, categories(index))
        templates
      }
      assert(offered.forall(_ > 0), offered.toString)
      assertEquals(offered.sum, all)
    } finally unmount()
  }

  test("clicking an assignment's variable chooses among the known ones") {
    val assigned = python("x = 0\nflag = True\nx = 5\n")
    val (state, _, unmount) = editor(assigned)
    try {
      val target = roles(assigned).collect { case (BlockRole.Target(path), _) => path }
      assertEquals(target.size, 3)
      val (_, clicked) = BlockDragging.pressAt(assigned, roles(assigned), roles(assigned).collectFirst {
        case (BlockRole.Target(path), bounds) if path == target(2) => bounds.centerPoint }.get)
      assertEquals(clicked, Some(BlockRole.Target(target(2))))
      val retargeted = it.evadid.vm.editing.tree.BeProgramStructure.retarget(assigned, target(2),
        it.evadid.vm.editing.tree.BeProgramStructure.knownVariables(assigned, it.evadid.vm.editing.tree.BeFocus.Main).find(_.name.spelling() == "flag").get).toOption.get
      // 5 is no boolean: the value becomes the default.
      assertEquals(BeProgramEditing.find(retargeted, target(2)).collect { case it.evadid.vm.code.usage.BeAssignVariable(variable, value) =>
        variable.name.spelling() -> value }, Some("flag" -> it.evadid.vm.editing.tree.BeProgramStructure.defaultValue(it.evadid.vm.types.BeDataType.Boolean)))
    } finally unmount()
  }

  test("the Eva tab edits the central answer's expression representation") {
    val tab = BlockProgramEditor.forEvaTab()
    assertEquals(tab.language, EvaLanguage)
    val converted = tab.convert(ProgrammingState.fromRaw("forward(100)\n", Python, it.evadid.vm.conversion.dependencies.KnownDependencies.libraries)).toOption.get
    assertEquals(converted.associatedLanguage, EvaLanguage)
    val state = Var[ProgrammingState](converted)
    val unmount = mount(tab.content(it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab.Binding(state,
      Var(it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig.Default), Var(it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig.Testing), 
      it.evadid.homepage.webElements.editor.code.EvaEditor.EvaTestContext(
        it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorLabels.fromContent(id => Val(id.entryKey))))).getDomElement())
    try {
      def statements = dom.document.querySelectorAll(".block-editor__drawing [data-block-role=statement]").length
      assertEquals(statements, 1)
      assertEquals(dom.document.querySelectorAll(".block-editor__template").length, BeBlockLibrary.standard.templates.size + VariableBlock.values.size)
      // Keyboard alternative to dragging appends the focused template.
      val template = dom.document.querySelector(".block-editor__template")
      template.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.KeyboardEvent)("keydown",
        js.Dynamic.literal(key = "Enter", bubbles = true)).asInstanceOf[dom.Event])
      val appended = state.now().asInstanceOf[ProgrammingStateBeExpression]
      assert(appended.toPythonCode.split("forward\\(100\\)").length >= 3, appended.toPythonCode)
      assertEquals(statements, 2)
      // Every change of the central answer is reflected, whatever its origin.
      state.set(ProgrammingState.fromRaw("left(1)\nleft(2)\nleft(3)\n", Python).toBeExpression)
      assertEquals(statements, 3)
    } finally unmount()
  }
}
