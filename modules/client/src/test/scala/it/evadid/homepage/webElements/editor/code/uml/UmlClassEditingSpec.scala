package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaEditorLabels
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonEditorLabels
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.uml.{BeStructure, BeStructureLabels}
import it.evadid.homepage.webElements.editor.code.uml.JavaEditor.JavaStructureDialog
import it.evadid.homepage.webElements.editor.code.uml.PythonEditor.PythonStructureDialog
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.BeFocus
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.{BeUmlDiagram, JavaUmlDiagram, PythonUmlDiagram}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateJavaStructured, ProgrammingStatePythonStructured}
import org.scalajs.dom

/** Renaming and deleting classes, through each editor's [[UmlStructure]] and through the panel's class tools. */
class UmlClassEditingSpec extends EditorDomSuite {
  private val text: it.evadid.core.datastructures.language.LanguageMapContentId => Signal[String] = id => Val(id.entryKey)

  test("Java renames a class with its constructor and uses, rejects taken names, and deletes it") {
    val state = Var(ProgrammingStateJavaStructured.fromRaw(
      "public class Main { public static void main(String[] args) { Box b = new Box(); } }\nclass Box { Box() {} String s = \"Box\"; }", Set.empty))
    val structure = JavaStructureDialog(state, JavaEditorLabels(text), Observer.empty, Val(true))
    def box(name: String) = JavaUmlDiagram(state.now()).editable.classes.find(_.name == name).get
    assertEquals(structure.renameClass(box("Box"), "Main"), None)
    assert(structure.renameClass(box("Box"), "Crate").nonEmpty)
    assert(state.now().toString.contains("new Crate()") && state.now().toString.contains("Crate() {}") &&
      state.now().toString.contains("\"Box\""), state.now().toString)
    structure.deleteClass(box("Crate"))
    assertEquals(JavaUmlDiagram(state.now()).editable.classes.map(_.name), Seq("Main"))
  }

  test("Python renames a class with its uses in the module and deletes it; the module itself stays") {
    val state = Var(ProgrammingStatePythonStructured.fromRaw("class Box:\n    pass\nb = Box()\n"))
    val structure = PythonStructureDialog(state, PythonEditorLabels(text), Observer.empty)
    def classes = PythonUmlDiagram(state.now()).classes
    assert(!structure.editsClass(classes.head) || classes.head.name == "Box")
    val box = classes.find(_.name == "Box").get
    assert(structure.renameClass(box, "Crate").nonEmpty)
    assert(state.now().mainScript.contains("Crate()"), state.now().mainScript)
    structure.deleteClass(PythonUmlDiagram(state.now()).classes.find(_.name == "Crate").get)
    assert(!PythonUmlDiagram(state.now()).classes.exists(_.name == "Crate"))
  }

  test("the panel's class tools rename and delete a block program's class") {
    val program = Var(SourceParsing.parse("class Box:\n    pass\nb = Box()\n", SourceLanguage.Python).parsed().program)
    val labels = BeStructureLabels(text)
    val structure = BeStructure(program, Var(BeFocus.Main), labels, Val("Cancel"))
    val panel = UmlStructurePanel(program.signal.map(BeUmlDiagram(_)), Val(None), Observer.empty, structure,
      labels.diagram, labels.navigation, labels.diagramHint)
    val unmount = mount(div(cls := "uml-class-editing-spec", panel.element, structure.dialog))
    // jsdom is shared by all specs: only this spec's elements count.
    def root = dom.document.querySelector(".uml-class-editing-spec")
    def tools = root.querySelectorAll(".uml-class__tool")
    try {
      // The program box has no class tools; the class Box has rename and delete.
      assertEquals(tools.length, 2)
      tools(0).asInstanceOf[dom.html.Element].click()
      val name = root.querySelector(".uml-dialog__name").asInstanceOf[dom.html.Input]
      name.value = "Crate"
      name.dispatchEvent(scala.scalajs.js.Dynamic.newInstance(scala.scalajs.js.Dynamic.global.window.Event)("input",
        scala.scalajs.js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
      root.querySelector(".uml-dialog__confirm").asInstanceOf[dom.html.Element].click()
      assertEquals(BeUmlDiagram(program.now()).classes.map(_.name), Seq(BeUmlDiagram.programBox, "Crate"))
      tools(1).asInstanceOf[dom.html.Element].click()
      root.querySelector(".uml-dialog__confirm").asInstanceOf[dom.html.Element].click()
      assertEquals(BeUmlDiagram(program.now()).classes.map(_.name), Seq(BeUmlDiagram.programBox))
    } finally unmount()
  }
}
