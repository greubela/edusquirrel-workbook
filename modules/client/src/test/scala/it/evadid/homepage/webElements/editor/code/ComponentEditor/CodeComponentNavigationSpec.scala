package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import com.raquo.laminar.api.L.Var
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.{JavaComponentLanguage, JavaEditorLabels, JavaFunctionEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.{PythonComponentLanguage, PythonEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentNavigation.Position
import it.evadid.homepage.webElements.editor.config.FractionalEditorMode as Mode
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import it.evadid.homepage.support.DesignDecision
import com.raquo.laminar.api.L.Val
import munit.FunSuite

/** The navigation transitions of the component editor, without any DOM, with Java's and Python's entry points. */
class CodeComponentNavigationSpec extends FunSuite {
  private val java = JavaComponentLanguage(JavaEditorLabels(_ => Val("")))
  private val python = PythonComponentLanguage(PythonEditorLabels(_ => Val("")))
  private val program = ProgrammingStateInternalRepresentation.fromRaw(
    "class Main {\n  static void main(String[] args) {\n    draw();\n  }\n\n  static void draw() {}\n}\n\nclass Helper {\n  int size = 3;\n}", Java)
  private val diagram = ProgrammingStateConverter.umlDiagram(program)
  private def key(className: String, function: Option[String] = None) =
    diagram.key(BeEntityName.fromCodeString(className), function).get
  private val main = key("Main", Some("static void main(String[] args) {\n    draw();\n  }"))
  private val helper = key("Helper")
  /** The structure editor's state of a committed program without drafts. */
  private def shown(program: ProgrammingStateInternalRepresentation) = CodeComponentEditorState.of(program)
  private def initial(state: ProgrammingStateInternalRepresentation, mode: Mode) =
    Position.initial(java.entryPoint(shown(state)), mode, ProgrammingStateConverter.umlDiagram(state).editable)

  test("the editor opens in the configured mode at the main function, otherwise the main class".tag(DesignDecision)) {
    assertEquals(initial(program, Mode.Function), Position(Mode.Function, Some(main)))
    assertEquals(initial(program, Mode.Class), Position(Mode.Class, Some(main)), "the main function's class is shown")
    assertEquals(initial(program, Mode.Program), Position(Mode.Program, Some(main)))
    val single = ProgrammingStateInternalRepresentation.fromRaw("class A { void f() {} }", Java)
    val singleClass = ProgrammingStateConverter.umlDiagram(single).key(BeEntityName.fromCodeString("A"))
    assertEquals(initial(single, Mode.Class), Position(Mode.Class, singleClass))
    assertEquals(initial(single, Mode.Program), Position(Mode.Program, singleClass))
  }

  test("without an entry function, Function Mode opens where the entry point is: the main class or the whole program".tag(DesignDecision)) {
    val single = ProgrammingStateInternalRepresentation.fromRaw("class A { void f() {} }", Java)
    assertEquals(initial(single, Mode.Function), Position(Mode.Class, ProgrammingStateConverter.umlDiagram(single).key(BeEntityName.fromCodeString("A"))))
    assertEquals(initial(ProgrammingStateInternalRepresentation.empty(Java), Mode.Function), Position(Mode.Program, None))
    val script = ProgrammingStateInternalRepresentation.fromRaw("def helper():\n    return 2\nprint(helper())\n", Python)
    assertEquals(Position.initial(python.entryPoint(shown(script)), Mode.Function, python.diagram(shown(script)).editable).mode, Mode.Program)
    val withMain = ProgrammingStateInternalRepresentation.fromRaw("def main():\n    print(1)\nmain()\n", Python)
    assertEquals(Position.initial(python.entryPoint(shown(withMain)), Mode.Function, python.diagram(shown(withMain)).editable).selection
      .flatMap(_.member).map(_.name), Some("main"))
  }

  test("transitions change the configured mode and the selection together") {
    val configured = Var(Mode.Function)
    val navigation = CodeComponentNavigation(configured, java.entryPoint(shown(ProgrammingStateInternalRepresentation.empty(Java))), Val(diagram.editable))
    assertEquals(configured.now(), Mode.Program, "the opening mode is written back")
    navigation.choose.onNext(helper)
    assertEquals(configured.now(), Mode.Class)
    navigation.switchTo(Mode.Function)
    assertEquals(configured.now(), Mode.Function)
  }

  test("choosing an entry picks its mode; switching modes picks a matching entry") {
    val start = Position(Mode.Program, None)
    assertEquals(start.choose(helper), Position(Mode.Class, Some(helper)))
    assertEquals(start.choose(main), Position(Mode.Function, Some(main)))
    assertEquals(start.switchTo(Mode.Class, diagram), Position(Mode.Class, Some(key("Main"))))
    assertEquals(Position(Mode.Class, Some(key("Main"))).switchTo(Mode.Function, diagram).selection, Some(main),
      "the selected class's first function")
    assertEquals(Position(Mode.Class, Some(helper)).switchTo(Mode.Function, diagram).selection, Some(helper),
      "a class without functions stays selected")
    assertEquals(Position(Mode.Function, Some(main)).switchTo(Mode.Program, diagram), Position(Mode.Program, Some(main)))
  }

  test("the diagram highlights what the mode shows; the selection is kept for the next switch".tag(DesignDecision)) {
    assertEquals(Position(Mode.Function, Some(main)).highlight(diagram), Some(main))
    assertEquals(Position(Mode.Class, Some(main)).highlight(diagram), Some(key("Main")), "Class Mode highlights the function's class")
    assertEquals(Position(Mode.Class, Some(helper)).highlight(diagram), Some(helper))
    assertEquals(Position(Mode.Program, Some(main)).highlight(diagram), None, "Full Mode highlights nothing")
    assertEquals(Position(Mode.Program, Some(main)).switchTo(Mode.Function, diagram), Position(Mode.Function, Some(main)),
      "switching back continues at the function")
  }

  test("a draft holding several declarations widens the open editor's mode") {
    val function = Position(Mode.Function, Some(main))
    assertEquals(function.widen(Mode.Function, Scope.Owner, diagram), Position(Mode.Class, Some(key("Main"))))
    assertEquals(function.widen(Mode.Function, Scope.Program, diagram), Position(Mode.Program, Some(main)))
    assertEquals(Position(Mode.Class, Some(helper)).widen(Mode.Class, Scope.Program, diagram), Position(Mode.Program, Some(helper)))
    assertEquals(Position(Mode.Class, Some(helper)).widen(Mode.Function, Scope.Program, diagram), Position(Mode.Class, Some(helper)),
      "an editor that is not shown does not widen")
  }

  test("an edited function stays selected only in Function Mode") {
    val edited = ProgrammingStateInternalRepresentation.fromRaw(program.toString.replace("static void draw() {}", "static void draw() { forward(1); }"), Java)
    val function = JavaFunctionEditor.find(shown(edited), BeEntityName.fromCodeString("Main"), "static void draw() { forward(1); }").get
    val followed = Position(Mode.Function, Some(main)).follow(java.functionKey(shown(edited), function))
    assertEquals(followed.selection.flatMap(_.member).map(_.name), Some("draw"))
    assertEquals(Position(Mode.Class, Some(helper)).follow(java.functionKey(shown(edited), function)), Position(Mode.Class, Some(helper)))
    assertEquals(Position(Mode.Function, Some(main)).follow(java.functionKey(shown(program), function)), Position(Mode.Function, Some(main)),
      "a method not found in the answer never falls back to its class")
  }

  test("a name leads to its class, else its function near the selection; Ctrl+click chooses it".tag(DesignDecision)) {
    val shared = ProgrammingStateConverter.umlDiagram(ProgrammingStateInternalRepresentation.fromRaw(
      "class Main {\n  static void main(String[] args) {}\n  static void draw() {}\n}\n\nclass Helper {\n  int size;\n  void draw() {}\n  void fill() {}\n}", Java)).editable
    def names(key: Option[it.evadid.core.datastructures.uml.UmlEntityKey]) = key.map(found => found.className -> found.member.map(_.name))
    assertEquals(names(Position.definition("Helper", shared, None)), Some("Helper" -> None))
    assertEquals(names(Position.definition("fill", shared, None)), Some("Helper" -> Some("fill")))
    assertEquals(Position.definition("draw", shared, None), None, "two classes define draw")
    assertEquals(names(Position.definition("draw", shared, Some(shared.classes.find(_.name == "Helper").get.key))), Some("Helper" -> Some("draw")))
    assertEquals(Position.definition("size", shared, None), None, "attributes and variables lead nowhere")
    val mode = Var(Mode.Program)
    val navigation = CodeComponentNavigation(mode, Position(Mode.Program, None), Val(shared))
    navigation.goTo("fill")
    assertEquals(navigation.position, Position(Mode.Function, Position.definition("fill", shared, None)))
    navigation.goTo("draw")
    assertEquals(names(navigation.position.selection), Some("Helper" -> Some("draw")), "near the selected function's class")
    navigation.goTo("Main")
    assertEquals(navigation.position, Position(Mode.Class, Some(shared.classes.find(_.name == "Main").get.key)))
    navigation.goTo("size")
    assertEquals(navigation.position.mode, Mode.Class, "a name leading nowhere changes nothing")
  }

  test("a committed rename keeps the mode on the renamed entry; other changes keep the selection".tag(DesignDecision)) {
    def diagramOf(source: String) = ProgrammingStateConverter.umlDiagram(ProgrammingStateInternalRepresentation.fromRaw(source, Java))
    val source = program.toString
    def renamedTo(edited: String, start: Position) = start.renamed(diagram, diagramOf(edited))
    val drawn = Position(Mode.Function, Some(key("Main", Some("static void draw() {}"))))
    assertEquals(renamedTo(source.replace("void draw()", "void paint()"), drawn).selection.flatMap(_.member).map(_.name), Some("paint"))
    assertEquals(renamedTo(source.replace("void draw()", "void paint()"), drawn).mode, Mode.Function)
    assertEquals(renamedTo(source.replace("class Helper", "class Tool"), Position(Mode.Class, Some(helper))),
      Position(Mode.Class, Some(diagramOf(source.replace("class Helper", "class Tool")).key(BeEntityName.fromCodeString("Tool")).get)))
    val renamedClass = renamedTo(source.replace("class Main", "class Start").replace("draw();", "Start.draw();"), drawn)
    assertEquals(renamedClass.selection.map(found => found.className -> found.member.map(_.name)), Some("Start" -> Some("draw")),
      "a renamed class keeps its members")
    assertEquals(renamedTo(source.replace("static void draw() {}", "static void paint() {}\n\n  static void line() {}"), drawn), drawn,
      "a function added with the rename is ambiguous")
    assertEquals(renamedTo(source.replace("static void draw() {}", "static int draw = 0;"), drawn), drawn,
      "a function turned into an attribute is no rename")
    assertEquals(renamedTo(source.replace("int size = 3;", "int width = 3;"), drawn), drawn, "an entry that stays keeps its selection")
  }
}
