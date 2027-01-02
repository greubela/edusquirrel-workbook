package it.evadid.homepage.webElements.editor.code.component

import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.ProgrammingStateConverter
import com.raquo.laminar.api.L.Var
import it.evadid.homepage.webElements.editor.code.component.JavaComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.ModuleComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.CodeComponentNavigation.Position
import it.evadid.workbook.session.user.FractionalEditorMode as Mode
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased
import com.raquo.laminar.api.L.Val
import com.raquo.airstream.ownership.ManualOwner
import munit.FunSuite
import it.evadid.homepage.webElements.InteractionEditorTexts

/** The navigation transitions of the component editor, without any DOM, with Java's and Python's entry points. */
class CodeComponentNavigationSpec extends FunSuite {
  private val java = JavaComponentLanguage(CodeComponentLabels(_ => Val(""), InteractionEditorTexts.messages, InteractionEditorLabel.JavaEditor))
  private val python = ModuleComponentLanguage.python(CodeComponentLabels(_ => Val(""), InteractionEditorTexts.messages, InteractionEditorLabel.PythonEditor))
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

  test("transitions change the configured mode and the selection together; moving the focus writes no configuration") {
    val configured = Var(Mode.Class)
    val navigation = CodeComponentNavigation(configured, java.entryPoint(shown(ProgrammingStateTextBased.empty(Java))), Val(diagram.editable))
    assertEquals(configured.now(), Mode.Uml, "the opening mode is written back")
    navigation.choose.onNext(helper)
    assertEquals(configured.now(), Mode.Class)
    navigation.switchTo(Mode.Uml)
    assertEquals(configured.now(), Mode.Uml)
    navigation.choose.onNext(main)
    val owner = new ManualOwner
    val writes = Var(0)
    configured.signal.changes.foreach(_ => writes.update(_ + 1))(using owner)
    navigation.focusOn(key("Main", Some("static void draw() {}")))
    assertEquals(navigation.position, Position(Mode.Class, Some(key("Main", Some("static void draw() {}")))))
    assertEquals(writes.now(), 0, "the cursor moving between functions leaves the configuration as it is")
    owner.killSubscriptions()
  }

  test("choosing an entry shows its class's code; a chosen function is its focus") {
    val start = Position(Mode.Uml, None)
    assertEquals(start.choose(helper), Position(Mode.Class, Some(helper)))
    assertEquals(start.choose(main), Position(Mode.Class, Some(main)))
    assertEquals(start.choose(main).shown(diagram), Some(key("Main")))
    assertEquals(start.choose(main).focus, Some(main))
    assertEquals(start.choose(helper).focus, None, "a class has no focus")
    assertEquals(start.switchTo(Mode.Class, diagram), Position(Mode.Class, Some(key("Main"))))
    assertEquals(Position(Mode.Class, Some(main)).switchTo(Mode.Uml, diagram), Position(Mode.Uml, Some(main)))
    assertEquals(Position(Mode.Uml, Some(main)).focus, None, "the diagram shows no code")
  }

  test("the focus moves only to a function of the shown class") {
    val draw = key("Main", Some("static void draw() {}"))
    assertEquals(Position(Mode.Class, Some(main)).focusOn(draw), Position(Mode.Class, Some(draw)))
    assertEquals(Position(Mode.Class, Some(key("Main"))).focusOn(draw), Position(Mode.Class, Some(draw)), "from the class itself")
    assertEquals(Position(Mode.Class, Some(helper)).focusOn(draw), Position(Mode.Class, Some(helper)), "another class's function")
    assertEquals(Position(Mode.Uml, Some(main)).focusOn(draw), Position(Mode.Uml, Some(main)), "not from the diagram")
  }

  test("the entry point opens in Class Mode, focused on the main method") {
    assertEquals(initial(program, Mode.Class), Position(Mode.Class, Some(main)))
    assertEquals(initial(program, Mode.Uml), Position(Mode.Uml, Some(main)))
  }
}
