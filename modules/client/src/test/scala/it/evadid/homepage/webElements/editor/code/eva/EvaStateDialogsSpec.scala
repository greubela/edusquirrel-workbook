package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.homepage.webElements.editor.code.{EditorDomSuite, EditorMode}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python, ProgrammingLanguage}
import it.evadid.homepage.webElements.editor.code.component.javaeditor.JavaComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.pythoneditor.PythonComponentLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.state.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.Dynamic
import it.evadid.homepage.webElements.InteractionEditorTexts

/** Eva's questions before it converts what is no state of the shown language yet ([[EvaStateDialogs]]): a pseudo answer
  * converts only on «Convert»; a module of another language is converted («Convert and display», a MINOR change), shown
  * in its own language (a tab switch with a selected target, the editor's [[it.evadid.homepage.webElements.editor.code.EditorMode]])
  * or, without a tab of its language, left unshown («Cancel»).
  */
class EvaStateDialogsSpec extends EditorDomSuite {
  private val labels = EvaEditorLabels.fromContent(id => Val(id.fullId), InteractionEditorTexts.messages)
  private val turtle = Set(KnownDependencies.turtle)
  private val javaMain = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n"
  private val tabs = List(JavaComponentLanguage.forEvaTab, PythonComponentLanguage.forEvaTab)

  private def eva(state: Var[ProgrammingState], languages: List[ProgrammingLanguage]): EvaEditor =
    EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = languages)), EvaTestContext.environment(labels),
      Some(tabs.filter(tab => languages.contains(tab.language))))

  private def dialog: Option[dom.Element] = Option(dom.document.querySelector(".eva-state-dialog"))

  private def button(css: String): Option[dom.html.Button] =
    Option(dom.document.querySelector(s".eva-state-dialog $css")).map(_.asInstanceOf[dom.html.Button])

  private def ready(css: String): Boolean = button(css).exists(!_.disabled)

  test("a deployed GdP answer is converted only when the student clicks Convert") {
    val deployed = PseudoProgrammingState.of(GdpDeployedProgram.DeployedAnswer(
      ConvertibleToProgrammingState.LegacySource.Text(javaMain, Java), turtle, "sha256:deployed"))
    val state = Var[ProgrammingState](deployed)
    val editor = eva(state, List(Java, Python))
    val close = mount(editor.getDomElement())
    pollUntil(ready(".eva-state-dialog__convert"), "the dialog offers Convert once the conversion is analysed").map { _ =>
      assertEquals(dialog.map(_.getAttribute("role")), Some("alertdialog"))
      assertEquals(state.now(), deployed, "nothing converts it on its own")
      assertEquals(editor.selectedLanguage, Some(Java))
      button(".eva-state-dialog__convert").foreach(_.click())
      assertEquals(state.now(), ProgrammingState.fromRaw(javaMain, Java, turtle))
      assert(dialog.isEmpty, "the dialog closes with the converted answer")
    }.flatMap { _ =>
      def shown = Option(dom.document.querySelector("textarea")).map(_.asInstanceOf[dom.html.TextArea].value).getOrElse("")

      pollUntil(shown.contains("Turtle.forward(10);"), s"the editor opens at the converted answer's main method: '$shown'")
    }.andThen { case _ => close() }
  }

  test("a converted deployed Java answer stays Java when the editor is opened again, whatever the workbook's language") {
    val deployed = PseudoProgrammingState.of(GdpDeployedProgram.DeployedAnswer(
      ConvertibleToProgrammingState.LegacySource.Text(javaMain, Java), turtle, "sha256:deployed"))
    val state = Var[ProgrammingState](deployed)
    val workbookLanguage = Var[ProgrammingLanguage](Python)

    def opened() = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java, Python))), EvaTestContext.environment(labels),
      Some(tabs), language = Some(WorkbookLanguage(workbookLanguage, Val(List(Java, Python)))))

    val first = opened()
    val close = mount(first.getDomElement())
    pollUntil(ready(".eva-state-dialog__convert"), "the dialog offers Convert").flatMap { _ =>
      assertEquals(first.selectedLanguage, Some(Java), "the deployed answer opens in its own language")
      button(".eva-state-dialog__convert").foreach(_.click())
      assertEquals(state.now().associatedLanguage, Java)
      close()
      val again = opened()
      val closeAgain = mount(again.getDomElement())
      // A conversion to the workbook's language would run in a Future: give it time to happen.
      pollUntil(state.now().associatedLanguage != Java, attempts = 100).recover { case _ => () }.map { _ =>
        assertEquals(workbookLanguage.now(), Java, "converting the deployed answer chose its language for the workbook")
        assertEquals((state.now().associatedLanguage, again.selectedLanguage), (Java, Some(Java)), "opening again keeps it Java")
      }.andThen { case _ => closeAgain() }
    }
  }

  test("a deployed block program's tree opens and converts in Java") {
    val tree = ProgrammingStateConverter.toBeExpression(ProgrammingState.fromRaw(javaMain, Java, turtle)).orThrow.expression
    val state = Var[ProgrammingState](PseudoProgrammingState.of(GdpDeployedProgram.DeployedAnswer(
      ConvertibleToProgrammingState.LegacySource.Tree(tree), turtle, "sha256:tree")))
    val editor = eva(state, List(Java, Python))
    val close = mount(editor.getDomElement())
    pollUntil(ready(".eva-state-dialog__convert"), "the dialog offers Convert").map { _ =>
      assertEquals(editor.selectedLanguage, Some(Java))
      button(".eva-state-dialog__convert").foreach(_.click())
      assertEquals(state.now().associatedLanguage, Java)
      assert(state.now().isInstanceOf[ProgrammingStateTextBased], state.now())
    }.andThen { case _ => close() }
  }

  test("an editor state held as a pseudo answer reopens its drafts and is asked about; one the editor writes is not") {
    val committed = ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle)
    val drafted = CodeComponentEditorState.of(committed).withText(javaMain.replace("forward(10)", "forward(10"))
    val state = Var[ProgrammingState](PseudoProgrammingState.of(drafted))
    val pseudo = EvaPseudoDialog(state, labels.stateDialogs, Val(English))
    val asked = Var(Option.empty[PseudoProgrammingState])
    val close = mount(div(eva(state, List(Java)).getDomElement(), pseudo.asked --> asked.writer))
    pollUntil(ready(".eva-state-dialog__convert"), "the opened pseudo answer is asked about").map { _ =>
      assertEquals(asked.now(): Option[ProgrammingState], Some(state.now()))
      assert(dom.document.querySelector("textarea").asInstanceOf[dom.html.TextArea].value.contains("forward(10"), "its drafts are shown")
      // A pseudo answer written while the editor is shown (drafts kept on hiding the page) is not asked about.
      state.set(PseudoProgrammingState.of(drafted.withText(javaMain.replace("forward(10)", "forward(2"))))
      assertEquals(asked.now(), None)
    }.andThen { case _ => close() }
  }

  test("drafts a forced commit leaves on unmounting are kept as a TEMPORARY pseudo answer of the editor's state") {
    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle))
    val environment = EvaTestContext.environment(labels).copy(partialAnswer = Some(state), temporaryAnswer = Some(state))
    val close = mount(EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Java))), environment, Some(tabs.take(1))).getDomElement())
    val textarea = dom.document.querySelector("textarea").asInstanceOf[dom.html.TextArea]
    pollUntil(textarea.value.contains("forward(10)"), "the class is shown").flatMap { _ =>
      // A draft adding a second class of a taken name never commits, so it stays behind a forced commit.
      textarea.value = javaMain + "\nclass Main {}\n"
      textarea.dispatchEvent(Dynamic.newInstance(Dynamic.global.window.Event)("input",
        Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
      Future.unit
    }.flatMap { _ =>
      close()
      pollUntil(state.now().isInstanceOf[PseudoProgrammingState], "the drafts are kept")
    }.map { _ =>
      state.now() match {
        case PseudoProgrammingState(editor: CodeComponentEditorState, _) =>
          assert(editor.uncommittedChanges.nonEmpty)
          assertEquals(editor.fullProgram, ProgrammingStateTextBased.fromRaw(javaMain, Java, turtle))
        case other => fail(s"expected the editor's state, got $other")
      }
    }
  }

  private def module(path: String, kind: SourceKind, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(kind, ModuleEncoding.Source), text)

  private val mixed = ProgrammingStateTextBased(Vector(module("main.java", SourceKind.JavaCompilationUnit, javaMain),
    module("helper.py", SourceKind.PythonModule, "def helper():\n    forward(5)\n")), turtle)

  test("a module in another language: «Show in original language» switches Eva's tab without converting") {
    val state = Var[ProgrammingState](mixed)
    val editor = eva(state, List(Java, Python))
    val close = mount(editor.getDomElement())
    pollUntil(ready(".eva-state-dialog__convert"), "the Java editor asks about the Python module").flatMap { _ =>
      assertEquals(editor.selectedLanguage, Some(Java))
      assert(button(".eva-state-dialog__cancel").isEmpty, "Eva has a Python tab: the module can be shown as it is")
      button(".eva-state-dialog__original").foreach(_.click())
      pollUntil(editor.selectedLanguage.contains(Python), "Eva shows the Python tab")
    }.map { _ =>
      assertEquals(state.now(), mixed, "showing it in its language changes nothing")
      assert(dom.document.querySelectorAll(".structure-editor__uml .uml-class").toSeq.exists(_.textContent.contains("helper")),
        "the Python tab shows the program's diagram, the module among it")
    }.andThen { case _ => close() }
  }

  test("a module in another language: «Convert and display» writes it converted") {
    val state = Var[ProgrammingState](mixed)
    val close = mount(eva(state, List(Java, Python)).getDomElement())
    pollUntil(ready(".eva-state-dialog__convert")).map { _ =>
      button(".eva-state-dialog__convert").foreach(_.click())
      state.now() match {
        case converted: ProgrammingStateTextBased =>
          assertEquals(converted.modules.map(_.id.name), Vector("main.java", "helper.java"))
          assertEquals(converted.modules.head, mixed.modules.head)
        case other => fail(s"expected a text-based answer, got $other")
      }
    }.andThen { case _ => close() }
  }

  test("a module in a language Eva has no tab for: «Cancel» leaves it unshown and unchanged") {
    val state = Var[ProgrammingState](mixed)
    val close = mount(eva(state, List(Java)).getDomElement())
    pollUntil(ready(".eva-state-dialog__convert")).map { _ =>
      assert(button(".eva-state-dialog__original").isEmpty, "no Python tab to show it in")
      button(".eva-state-dialog__cancel").foreach(_.click())
      assert(dialog.isEmpty, "the dialog closes")
      assertEquals(state.now(), mixed)
    }.andThen { case _ => close() }
  }

  test("the editor's mode lists the owner's language switches, each selecting a target") {
    val requests = Var(Vector.empty[(ProgrammingLanguage, StructurePath)])
    val mode = EditorMode.Standalone()
      .withSwitchLanguageCallback(Map(Python -> (path => requests.update(_ :+ (Python -> path)))))
    assertEquals(mode.configuredExercise, None)
    assertEquals(mode.projectName, "program")
    mode.switchLanguageCallback(Python)(StructurePath.program)
    assertEquals(requests.now(), Vector(Python -> StructurePath.program))
    Future.unit
  }
}
