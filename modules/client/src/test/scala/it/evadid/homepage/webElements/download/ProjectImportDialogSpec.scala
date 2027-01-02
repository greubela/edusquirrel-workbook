package it.evadid.homepage.webElements.download

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.{Val, Var}
import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.eva.EvaStateDialogTexts
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.homepage.webElements.editor.code.eva.EvaConversionTexts

class ProjectImportDialogSpec extends EditorDomSuite {
  private val labels = ProjectImportLabels(Val("Import"), Val("Import a program"), Val("Upload a file"), Val("hint"), Val("Paste code"),
    Val("Read as"), Val("Detect automatically"), Val("Detected: _"), Val("Reading…"), Val("Nothing chosen"),
    Val("The archive holds no program."),
    Val("_: a _ program"), Val("Everything can be read."), Val("_ parts unsupported:"), Val("Not provided:"),
    Val("Replaces your answer."), Val("Import now"), Val("Cancel"))
  private val conversion = EvaStateDialogTexts.fromContent(id => Val(id.fullId), InteractionEditorTexts.messages)
  private val errors = InteractionEditorTexts.messages.map(EvaConversionTexts("", "", "line _", "", "", "", "", _))
  private val javaAnswer = ProgrammingState.fromRaw("public class Main {\n  public static void main(String[] args) {\n  }\n}", Java,
    Set(KnownDependencies.turtle))

  /** An event of jsdom's window, which its elements dispatch. */
  private def event(name: String): dom.Event =
    js.Dynamic.newInstance(js.Dynamic.global.window.Event)(name, js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event]

  private def query[T <: dom.Element](selector: String): T = dom.document.querySelector(selector).asInstanceOf[T]

  private def dialog = Option(dom.document.querySelector("dialog.project-import"))

  private def preview = query[dom.html.Element](".project-import__preview").textContent

  private def confirm = query[dom.html.Button](".project-import__confirm")

  private def open(): Unit = query[dom.html.Button]("button[title=Import]").click()

  private def paste(text: String): Unit = {
    val area = query[dom.html.TextArea](".project-import__code")
    area.value = text
    area.dispatchEvent(event("input"))
  }

  test("pasted Python is detected, previewed and imported into a Java answer as Java") {
    val answer = Var(javaAnswer)
    val close = mount(ProjectImportDialog.button(answer, answer.signal.map(_.availableDependencies), labels, conversion, errors, Val(English)))
    open()
    assertEquals(dialog.map(_.getAttribute("aria-labelledby")), Some(query[dom.html.Element]("dialog h2").id), "labelled by its title")
    pollUntil(preview.contains("Nothing chosen"), preview).flatMap { _ =>
      assert(confirm.disabled)
      paste("from turtle import *\nforward(100)\nright(90)\n")
      pollUntil(preview.contains("Replaces your answer."), preview)
    }.map { _ =>
      assert(query[dom.html.Element](".project-import__detected").textContent == "Detected: Python")
      assert(preview.contains("A Python program") && preview.contains("Everything can be read."), preview)
      assert(preview.contains("evaeditor-pseudodependencies") && preview.contains("Turtle"), s"the conversion report as Eva's dialogs show it: $preview")
      assert(!confirm.disabled)
      confirm.click()
      assertEquals(dialog, None, "importing closes the dialog")
      val imported = answer.now().asInstanceOf[ProgrammingStateTextBased]
      assertEquals((imported.associatedLanguage, imported.availableDependencies), (Java, Set(KnownDependencies.turtle)))
      assert(imported.moduleTexts.head.contains("forward(100)"), imported.moduleTexts.head)
    }.andThen(_ => close())
  }

  test("a chosen language overrides detection; Cancel and Escape leave the answer unchanged") {
    val answer = Var(javaAnswer)
    val close = mount(ProjectImportDialog.button(answer, answer.signal.map(_.availableDependencies), labels, conversion, errors, Val(English)))
    open()
    val select = query[dom.html.Select](".project-import__language select")
    select.value = "Java"
    select.dispatchEvent(event("change"))
    paste("def square(x):\n    return x * x\n")
    pollUntil(preview.contains("parts unsupported"), preview).map { _ =>
      assertEquals(query[dom.html.Element](".project-import__detected").textContent, "", "nothing is detected for a chosen language")
      assert(preview.contains("A Java program"), preview)
      assert(query[dom.html.Element](".project-import__preview li").textContent.startsWith("line 1: "), preview)
      dialog.get.dispatchEvent(event("cancel"))
      assertEquals(dialog, None, "Escape closes the dialog")
      open()
      query[dom.html.Button](".project-import__actions button").click()
      assertEquals((dialog, answer.now()), (None, javaAnswer))
    }.andThen(_ => close())
  }

  test("an archive without modules is reported and leaves the answer unchanged") {
    val answer = Var(javaAnswer)
    val emptyZip = Array[Byte](0x50, 0x4b, 0x05, 0x06) ++ Array.fill[Byte](18)(0)
    val close = mount(ProjectImportDialog.button(answer, answer.signal.map(_.availableDependencies), labels, conversion, errors, Val(English),
      _ => Future.successful(emptyZip)))
    open()
    val input = query[dom.html.Input](".project-import input[type=file]")
    js.Dynamic.global.Object.defineProperty(input, "files", js.Dynamic.literal(configurable = true,
      value = js.Array(js.Dynamic.literal(name = "empty.zip"))))
    input.dispatchEvent(event("change"))
    pollUntil(preview.contains("The archive holds no program."), preview).map { _ =>
      assert(query[dom.html.Element](".project-import__problem").textContent == "The archive holds no program.")
      assert(confirm.disabled, "nothing can be imported")
      query[dom.html.Button](".project-import__actions button").click()
      assertEquals((dialog, answer.now()), (None, javaAnswer))
    }.andThen(_ => close())
  }

  test("an uploaded file is read in the format its name gives; an unknown extension is reported") {
    val answer = Var(ProgrammingState.fromRaw("print(1)\n", Python))
    val contents = Map("Main.java" -> "public class Main {\n  public static void main(String[] args) {\n    System.out.println(2);\n  }\n}",
      "notes.txt" -> "hello")
    val close = mount(ProjectImportDialog.button(answer, answer.signal.map(_.availableDependencies), labels, conversion, errors, Val(English),
      file => Future.successful(contents(file.name).getBytes("UTF-8"))))

    def upload(name: String): Unit = {
      val input = query[dom.html.Input](".project-import input[type=file]")
      js.Dynamic.global.Object.defineProperty(input, "files", js.Dynamic.literal(configurable = true,
        value = js.Array(js.Dynamic.literal(name = name))))
      input.dispatchEvent(event("change"))
    }

    open()
    upload("notes.txt")
    pollUntil(preview.contains("notes.txt cannot be imported"), preview).flatMap { _ =>
      assert(confirm.disabled)
      upload("Main.java")
      pollUntil(preview.contains("Main.java: a Java program") && !confirm.disabled, preview)
    }.map { _ =>
      confirm.click()
      assertEquals(answer.now().associatedLanguage, Python, "the import is converted to the answer's language")
      assert(answer.now().asInstanceOf[ProgrammingStateTextBased].moduleTexts.head.contains("print(2)"), answer.now())
    }.andThen(_ => close())
  }

  test("the upload in a programming exercise's Code row imports into the exercise's answer, unless the exercise bans it") {
    val config = ProgrammingEditorConfig.allLibraries
    val exercise = ProgrammingExercise(ElementId("preview-upload"), ProgrammingState.fromRaw("print(1)\n", Python, config.allowedDependencies.toSet),
      config, ProgrammingGraders())
    val banned = exercise.copy(elementId = ElementId("preview-upload-banned"), editorConfig = config.copy(projectUpload = false))
    val section = WorkbookSection(ElementId("ui-section"), WorkbookSectionMetadata(LanguageMapContentId("ui/section")), Seq(exercise, banned))
    val workbook = Workbook(WorkbookId("ui/workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("ui/title"),
      LanguageConfig(Seq(English))), Seq(section))
    // Open while the import's Future runs: the answer belongs to the open workbook.
    pageInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
    def openCode(line: dom.Element): Unit = line.querySelector(".interaction-rail__entry[data-row='code']").asInstanceOf[dom.html.Button].click()
    val shown = HtmlProgrammingExerciseRenderer.renderAppElement(pageInfo, exercise).getDomElement()
    val close = mount(shown)
    openCode(shown.ref)
    val upload = s"${"interactionEditor/ProjectImport-Button".toLowerCase}]"
    query[dom.html.Button](s"button[title$$='$upload']").click()
    paste("from turtle import *\nforward(100)\n")
    pollUntil(!confirm.disabled, preview).map { _ =>
      confirm.click()
      val imported = pageInfo.interactions.currentValue(exercise).asInstanceOf[ProgrammingStateTextBased]
      assert(imported.moduleTexts.head.contains("forward(100)"), imported.moduleTexts.head)
      val line = HtmlProgrammingExerciseRenderer.renderAppElement(pageInfo, banned).getDomElement()
      val closeBanned = mount(line)
      openCode(line.ref)
      assertEquals(line.ref.querySelectorAll(".interaction-drawer .code-transfers").length, 1)
      try assertEquals(line.ref.querySelector(s"button[title$$='$upload']"), null, "a banned upload is not offered")
      finally closeBanned()
    }.andThen { _ =>
      close()
      pageInfo.workbookNavigationControl.changeWorkbook(None)
    }
  }
}
