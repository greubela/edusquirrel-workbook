package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.ProgrammingStateConverter
import com.raquo.laminar.api.L.Var
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.{JavaComponentLanguage, JavaEditorLabels, JavaFunctionEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.{PythonComponentLanguage, PythonEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentNavigation.Position
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode
import it.evadid.homepage.webElements.editor.code.ComponentEditor.FragmentCodeEditor.Scope
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased
import com.raquo.laminar.api.L.Val
import munit.FunSuite
import it.evadid.homepage.webElements.InteractionEditorTexts

/** The navigation transitions of the component editor, without any DOM, with Java's and Python's entry points. */
class CodeComponentNavigationSpec extends FunSuite {
  private val java = JavaComponentLanguage(JavaEditorLabels(_ => Val(""), InteractionEditorTexts.messages))
  private val python = PythonComponentLanguage(PythonEditorLabels(_ => Val(""), InteractionEditorTexts.messages))
  private val program = ProgrammingStateTextBased.fromRaw(
    "class Main {\n  static void main(String[] args) {\n    draw();\n  }\n\n  static void draw() {}\n}\n\nclass Helper {\n  int size = 3;\n}", Java)
  private val diagram = ProgrammingStateConverter.umlDiagram(program)

  private def key(className: String, function: Option[String] = None) =
    diagram.key(BeEntityName.fromCodeString(className), function).get

  private val main = key("Main", Some("static void main(String[] args) {\n    draw();\n  }"))
  private val helper = key("Helper")

  /** The structure editor's state of a committed program without drafts. */
  private def shown(program: ProgrammingStateTextBased) = CodeComponentEditorState.of(program)

  private def initial(state: ProgrammingStateTextBased, mode: Mode) =
    Position.initial(java.entryPoint(shown(state)), mode, ProgrammingStateConverter.umlDiagram(state).editable)

  test("transitions change the configured mode and the selection together") {
    val configured = Var(Mode.Function)
    val navigation = CodeComponentNavigation(configured, java.entryPoint(shown(ProgrammingStateTextBased.empty(Java))), Val(diagram.editable))
    assertEquals(configured.now(), Mode.Uml, "the opening mode is written back")
    navigation.choose.onNext(helper)
    assertEquals(configured.now(), Mode.Class)
    navigation.switchTo(Mode.Function)
    assertEquals(configured.now(), Mode.Function)
  }

  test("Function Mode shows a function only while nothing outside it is drafted or unreadable; else its class in Class Mode") {
    val text = program.modules.head.text
    val insideOnly = shown(program).withText(text.replace("draw();\n", "draw();\n    draw();\n"))
    val outside = shown(program).withText(text.replace("int size = 3;", "int size = ;"))
    assert(!CodeComponentEditor.keptFromFunction(insideOnly, main), "a draft of the function itself")
    assert(CodeComponentEditor.keptFromFunction(outside, main), "an unreadable draft of another class")
    val brokenMain = shown(ProgrammingStateTextBased.fromRaw(text.replace("draw();\n", "draw(;\n"), Java))
    val brokenKey = brokenMain.committedDiagram.key(BeEntityName.fromCodeString("Main"), Some("static void main(String[] args) {\n    draw(;\n  }")).get
    assert(!CodeComponentEditor.keptFromFunction(brokenMain, brokenKey), "committed unreadable code within the function")
    assert(CodeComponentEditor.keptFromFunction(shown(ProgrammingStateTextBased.fromRaw(text.replace("int size = 3;", "int size = ;"), Java)), main),
      "committed unreadable code of another class")
    val configured = Var(Mode.Uml)
    val navigation = CodeComponentNavigation(configured, Position(Mode.Uml, None), Val(diagram.editable),
      CodeComponentEditor.keptFromFunction(outside, _))
    navigation.choose.onNext(main)
    assertEquals(navigation.position, Position(Mode.Class, Some(main)), "the function's class instead")
    navigation.switchTo(Mode.Function)
    assertEquals(configured.now(), Mode.Class)
    val free = CodeComponentNavigation(configured, Position(Mode.Uml, None), Val(diagram.editable),
      CodeComponentEditor.keptFromFunction(insideOnly, _))
    free.choose.onNext(main)
    assertEquals(free.position, Position(Mode.Function, Some(main)))
  }

  test("choosing an entry picks its mode; switching modes picks a matching entry") {
    val start = Position(Mode.Uml, None)
    assertEquals(start.choose(helper), Position(Mode.Class, Some(helper)))
    assertEquals(start.choose(main), Position(Mode.Function, Some(main)))
    assertEquals(start.switchTo(Mode.Class, diagram), Position(Mode.Class, Some(key("Main"))))
    assertEquals(Position(Mode.Class, Some(key("Main"))).switchTo(Mode.Function, diagram).selection, Some(main),
      "the selected class's first function")
    assertEquals(Position(Mode.Class, Some(helper)).switchTo(Mode.Function, diagram).selection, Some(helper),
      "a class without functions stays selected")
    assertEquals(Position(Mode.Function, Some(main)).switchTo(Mode.Uml, diagram), Position(Mode.Uml, Some(main)))
  }

  test("a function's draft holding several declarations widens to its class; a class's draft stays in Class Mode") {
    val function = Position(Mode.Function, Some(main))
    assertEquals(function.widen(Mode.Function, Scope.Owner, diagram), Position(Mode.Class, Some(key("Main"))))
    assertEquals(Position(Mode.Class, Some(helper)).widen(Mode.Class, Scope.Program, diagram), Position(Mode.Class, Some(helper)),
      "its commit places what it holds")
    assertEquals(Position(Mode.Class, Some(helper)).widen(Mode.Function, Scope.Program, diagram), Position(Mode.Class, Some(helper)),
      "an editor that is not shown does not widen")
  }

  test("an edited function stays selected only in Function Mode") {
    val edited = ProgrammingStateTextBased.fromRaw(program.toString.replace("static void draw() {}", "static void draw() { forward(1); }"), Java)
    val function = JavaFunctionEditor.find(shown(edited), BeEntityName.fromCodeString("Main"), "static void draw() { forward(1); }").get
    val followed = Position(Mode.Function, Some(main)).follow(java.functionKey(shown(edited), function))
    assertEquals(followed.selection.flatMap(_.member).map(_.name), Some("draw"))
    assertEquals(Position(Mode.Class, Some(helper)).follow(java.functionKey(shown(edited), function)), Position(Mode.Class, Some(helper)))
    assertEquals(Position(Mode.Function, Some(main)).follow(java.functionKey(shown(program), function)), Position(Mode.Function, Some(main)),
      "a method not found in the answer never falls back to its class")
  }

}
