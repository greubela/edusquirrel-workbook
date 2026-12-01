package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.Var
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.{JavaComponentLanguage, JavaEditorLabels, JavaFunctionEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.{PythonComponentLanguage, PythonEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentNavigation.Position
import it.evadid.homepage.webElements.editor.config.FractionalEditorMode as Mode
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.vm.naming.BeEntityName
import it.evadid.core.datastructures.uml.{UmlEntityKey, UmlEntityKind, UmlMemberKey}
import it.evadid.vm.BeProgram
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateJavaStructured, ProgrammingStatePythonStructured}
import it.evadid.homepage.support.DesignDecision
import com.raquo.laminar.api.L.Val
import munit.FunSuite

/** The navigation transitions of the component editor, without any DOM, with Java's and Python's entry points. */
class CodeComponentNavigationSpec extends FunSuite {
  private val java = JavaComponentLanguage(JavaEditorLabels(_ => Val("")))
  private val python = PythonComponentLanguage(PythonEditorLabels(_ => Val("")))
  private val program = ProgrammingStateJavaStructured.fromRaw(
    "class Main {\n  static void main(String[] args) {\n    draw();\n  }\n\n  static void draw() {}\n}\n\nclass Helper {\n  int size = 3;\n}")
  /** The program's class diagram, from its expression, whose keys the navigation uses. */
  private def diagramOf(state: ProgrammingState) = BeUmlDiagram(BeProgram(state.toBeExpression.expression))
  private val diagram = diagramOf(program)
  private def key(className: String, function: Option[String] = None) = {
    val found = UmlEntityKey(className, function.map(UmlMemberKey(UmlEntityKind.Function, _, 0)))
    assert(diagram.entity(found).nonEmpty, s"$found in $diagram")
    found
  }
  private val main = key("Main", Some("main"))
  private val helper = key("Helper")
  private def initial(state: ProgrammingStateJavaStructured, mode: Mode) =
    Position.initial(java.entryPoint(state), mode, diagramOf(state))

  test("the editor opens in the configured mode at the main function, otherwise the main class".tag(DesignDecision)) {
    assertEquals(initial(program, Mode.Function), Position(Mode.Function, Some(main)))
    assertEquals(initial(program, Mode.Class), Position(Mode.Class, Some(main)), "the main function's class is shown")
    assertEquals(initial(program, Mode.Program), Position(Mode.Program, Some(main)))
    val single = ProgrammingStateJavaStructured.fromRaw("class A { void f() {} }")
    val singleClass = Some(UmlEntityKey("A", None))
    assertEquals(initial(single, Mode.Class), Position(Mode.Class, singleClass))
    assertEquals(initial(single, Mode.Program), Position(Mode.Program, singleClass))
  }

  test("without an entry function, Function Mode opens where the entry point is: the main class or the whole program".tag(DesignDecision)) {
    val single = ProgrammingStateJavaStructured.fromRaw("class A { void f() {} }")
    assertEquals(initial(single, Mode.Function), Position(Mode.Class, Some(UmlEntityKey("A", None))))
    assertEquals(initial(ProgrammingStateJavaStructured.empty, Mode.Function), Position(Mode.Program, None))
    val script = ProgrammingStatePythonStructured.fromRaw("def helper():\n    return 2\nprint(helper())\n")
    assertEquals(Position.initial(python.entryPoint(script), Mode.Function, diagramOf(script)).mode, Mode.Program)
    val withMain = ProgrammingStatePythonStructured.fromRaw("def main():\n    print(1)\nmain()\n")
    assertEquals(Position.initial(python.entryPoint(withMain), Mode.Function, diagramOf(withMain)).selection
      .flatMap(_.member).map(_.name), Some("main"))
  }

  test("transitions change the configured mode and the selection together") {
    val configured = Var(Mode.Function)
    val navigation = CodeComponentNavigation(configured, java.entryPoint(ProgrammingStateJavaStructured.empty), () => diagram)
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
    val edited = ProgrammingStateJavaStructured.fromRaw(program.toString.replace("static void draw() {}", "static void draw() { forward(1); }"))
    val function = JavaFunctionEditor.find(edited, BeEntityName.fromCodeString("Main"), "static void draw() { forward(1); }").get
    val followed = Position(Mode.Function, Some(main)).follow(java.functionKey(edited, function))
    assertEquals(followed.selection.flatMap(_.member).map(_.name), Some("draw"))
    assertEquals(Position(Mode.Class, Some(helper)).follow(java.functionKey(edited, function)), Position(Mode.Class, Some(helper)))
    assertEquals(Position(Mode.Function, Some(main)).follow(java.functionKey(program, function)), Position(Mode.Function, Some(main)),
      "a method not found in the answer never falls back to its class")
  }

  test("diagram entries lead to their declarations through the program's expression, and back") {
    // A private Python method is the entry `secret`; the function editor edits its declaration `__secret`.
    val boxed = ProgrammingStatePythonStructured.fromRaw(
      "class Box:\n    def __secret(self) -> int:\n        return 1\n    def show(self) -> int:\n        return self.__secret()\n\nprint(Box().show())\n")
    val secret = UmlEntityKey("Box", Some(UmlMemberKey(UmlEntityKind.Function, "secret", 0)))
    assert(diagramOf(boxed).entity(secret).nonEmpty, diagramOf(boxed).toString)
    val function = python.function(boxed, secret).getOrElse(fail("no declaration"))
    assertEquals((function.owner.spelling(), function.name, function.occurrence), ("Box", "__secret", 0))
    assertEquals(python.functionKey(boxed, function), Some(secret))
    assertEquals(python.className(boxed, UmlEntityKey(BeUmlDiagram.programBox, None)), Some(it.evadid.vm.editing.PythonMethodEditing.module))
    // Java's module code is the program box: its `main` is declared in the class `Main`.
    val module = ProgrammingStateJavaStructured.fromRaw("class Main {\n  static int twice(int n) { return 2 * n; }\n\n" +
      "  public static void main(String[] args) {\n    System.out.println(twice(2));\n  }\n}\n")
    val asModule = module.withMetaInformation(module.metaInformation.copy(mainIsModule = true))
    val twice = UmlEntityKey(BeUmlDiagram.programBox, Some(UmlMemberKey(UmlEntityKind.Function, "twice", 0)))
    val declared = java.function(asModule, twice).getOrElse(fail(diagramOf(asModule).toString))
    assertEquals((declared.className.spelling(), declared.method.name), ("Main", "twice"))
    assertEquals(java.functionKey(asModule, declared), Some(twice))
    assertEquals(java.className(asModule, UmlEntityKey(BeUmlDiagram.programBox, None)).map(_.spelling()), Some("Main"))
    assertEquals(java.entryPoint(asModule).selection.flatMap(_.member).map(_.name), Some("main"))
    assertEquals(java.entryPoint(asModule).selection.map(_.className), Some(BeUmlDiagram.programBox))
    // An empty `main` starts nothing: the diagram shows module code as `main`, which is still Java's entry method.
    val empty = ProgrammingStateJavaStructured.fromRaw("public class Main {\n  public static void main(String[] args) {\n  }\n}\n")
    val emptyMain = UmlEntityKey(BeUmlDiagram.programBox, Some(UmlMemberKey(UmlEntityKind.Function, "main", 0)))
    assertEquals(java.entryPoint(empty), Position(Mode.Function, Some(emptyMain)))
    assertEquals(java.function(empty, emptyMain).map(_.method.name), Some("main"))
    val emptyPython = ProgrammingStatePythonStructured.fromRaw("def main():\n    pass\n\nmain()\n")
    assertEquals(python.entryPoint(emptyPython), Position(Mode.Function, Some(emptyMain)))
    assertEquals(python.function(emptyPython, emptyMain).map(_.name), Some("main"))
  }
}
