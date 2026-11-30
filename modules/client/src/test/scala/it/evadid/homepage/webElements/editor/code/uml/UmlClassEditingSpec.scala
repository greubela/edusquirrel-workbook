package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.{JavaComponentLanguage, JavaEditorLabels}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.{PythonComponentLanguage, PythonEditorLabels}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.config.{FractionalCodeEditorConfig, UmlDisplayConfig}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.vm.BeProgram
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateJavaStructured, ProgrammingStatePythonStructured}
import org.scalajs.dom

import scala.scalajs.js

/** Renaming and deleting classes through the class diagram's tools: a block program directly, Java and Python
  * answers through their expression ([[BeStructure]]), written back with their converter.
  */
class UmlClassEditingSpec extends EditorDomSuite {
  private val text: it.evadid.core.datastructures.language.LanguageMapContentId => Signal[String] = id => Val(id.entryKey)
  private val logger = Logger.withNameAndPrefixes(Some("uml-class-editing-test"), PrintToStdLogger.printNothing)
  private def allShown = Var(FractionalCodeEditorConfig(umlConfig = UmlDisplayConfig(shouldShowPrivateMembers = true, showStructureButtons = true)))

  /** jsdom is shared by all specs: only this spec's elements count. */
  private def root = dom.document.querySelector(".uml-class-editing-spec")
  private def click(selector: String, index: Int = 0): Unit = root.querySelectorAll(selector)(index).asInstanceOf[dom.html.Element].click()
  private def rename(to: String): Unit = {
    val name = root.querySelector(".uml-dialog__name").asInstanceOf[dom.html.Input]
    name.value = to
    name.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("input", js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
    click(".uml-dialog__confirm")
  }
  private def classNames: Seq[String] = (0 until root.querySelectorAll(".uml-class").length)
    .map(index => root.querySelectorAll(".uml-class")(index).getAttribute("data-uml-class"))

  test("the panel's class tools rename and delete a block program's class") {
    val program = Var(SourceParsing.parse("class Box:\n    pass\nb = Box()\n", SourceLanguage.Python).parsed().program)
    val labels = BeStructureLabels(text)
    val structure = BeStructure(program, Observer.empty, labels)
    val panel = UmlStructurePanel(program.signal.map(BeUmlDiagram(_)), Val(None), Observer.empty, structure,
      labels.diagram, labels.navigation, labels.diagramHint)
    val unmount = mount(div(cls := "uml-class-editing-spec", panel.element, structure.dialog))
    try {
      // The program box has no class tools; the class Box has rename and delete.
      assertEquals(root.querySelectorAll(".uml-class__tool").length, 2)
      click(".uml-class__rename")
      rename("Crate")
      assertEquals(BeUmlDiagram(program.now()).classes.map(_.name), Seq(BeUmlDiagram.programBox, "Crate"))
      click(".uml-class__delete")
      click(".uml-dialog__confirm")
      assertEquals(BeUmlDiagram(program.now()).classes.map(_.name), Seq(BeUmlDiagram.programBox))
    } finally unmount()
  }

  test("Java and Python answers show the expression's diagram and are edited through it") {
    val java = Var(ProgrammingStateJavaStructured.fromRaw(
      "public class Main { public static void main(String[] args) { Box b = new Box(); } }\nclass Box { void open() {} }"))
    val javaEditor = CodeComponentEditor(JavaComponentLanguage(JavaEditorLabels(text)), logger, java, Val("Loading"), config = allShown)
    val unmountJava = mount(div(cls := "uml-class-editing-spec", javaEditor.classDiagram, javaEditor.getDomElement()))
    try {
      assert(classNames.contains("Box"), classNames)
      click(".uml-class[data-uml-class=Box] .uml-class__rename")
      rename("Crate")
      assert(java.now().toString.contains("class Crate") && java.now().toString.contains("new Crate()"), java.now().toString)
      click(".uml-class[data-uml-class=Crate] .uml-class__delete")
      click(".uml-dialog__confirm")
      assert(!java.now().toString.contains("class Crate"), java.now().toString)
    } finally unmountJava()

    val python = Var(ProgrammingStatePythonStructured.fromRaw("class Box:\n    def open(self):\n        pass\nb = Box()\n"))
    val pythonEditor = CodeComponentEditor(PythonComponentLanguage(PythonEditorLabels(text)), logger, python, Val("Loading"), config = allShown)
    val unmountPython = mount(div(cls := "uml-class-editing-spec", pythonEditor.classDiagram, pythonEditor.getDomElement()))
    try {
      click(".uml-class[data-uml-class=Box] .uml-class__rename")
      rename("Crate")
      assert(python.now().toString.contains("class Crate") && python.now().toString.contains("Crate()"), python.now().toString)
    } finally unmountPython()
  }
}
