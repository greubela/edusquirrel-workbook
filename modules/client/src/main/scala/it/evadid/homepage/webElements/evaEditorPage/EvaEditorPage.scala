package it.evadid.homepage.webElements.evaEditorPage

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.WorkbookEvaEditor
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.{CreateEvaEditorWorkbook, SingleExercise}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Eva as a tool of its own: a thin bar (back link, title, page languages) above Eva, which fills the window as a
  * workbook's fullscreen editor does.
  *
  * With an exercise of a workbook ([[SingleExercise.Found]], whose workbook the page has opened), Eva shows it exactly as
  * that workbook's fullscreen editor does ([[HtmlProgrammingExerciseRenderer.editor]]: task, previews, hints and
  * checks) on the workbook's own answer; the bar names the workbook and the section and leads back into the workbook.
  * Otherwise Eva edits the program of [[CreateEvaEditorWorkbook]], created as in a workbook ([[WorkbookEvaEditor]]) so
  * that it runs, debugs and keeps its history alike, but as no task: its shell has only Eva's own tabs; an address
  * that names no exercise (`target` is `Left(Some(...))`) is noted in the bar.
  */
final class EvaEditorPage(fullInfo: FullInfo, target: Either[Option[SingleExercise.Address], SingleExercise.Found]) extends HtmlAppElement {
  private def label(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId("evaEditorPage/" + key))

  private def freeEditor: EditorShell = {
    val program = CreateEvaEditorWorkbook.program
    val eva = WorkbookEvaEditor(fullInfo, program, fullInfo.interactions.boundVar(program, UpdateImportance.MAJOR),
      HtmlProgrammingExerciseRenderer.config(program))
    // Eva shows the answer's history in its toolbar ([[EvaEditor.showsHistory]]).
    EditorShell(eva, Nil, fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None)
  }

  private def back(target: String, key: String): Element =
    a(cls := "eva-editor-page__back", href := target, "← ", text <-- label(key))

  private def bar(content: Modifier[HtmlElement]*): Element =
    headerTag(cls := "eva-editor-page__bar", content, LanguageSelectionLine(fullInfo).getDomElement())

  override def getDomElement(): Element = target match {
    case Right(found) => div(cls := "eva-editor-page",
      bar(back(s"../${found.page}/", "backToWorkbook"),
        h1(cls := "eva-editor-page__title", text <-- fullInfo.signals.textSignal(found.workbook.loadedWorkbook.metadata.workbookTitle)),
        span(cls := "eva-editor-page__section", text <-- fullInfo.signals.textSignal(found.section.metadata.sectionTitle))),
      mainTag(cls := "eva-editor-page__editor",
        HtmlProgrammingExerciseRenderer.editor(fullInfo, found.exercise, fullInfo.interactions.boundVar(found.exercise, UpdateImportance.MAJOR))
          .getDomElement()))
    case Left(missing) => div(cls := "eva-editor-page",
      bar(back("../workbooks/", "back"), h1(cls := "eva-editor-page__title", text <-- label("title")),
        missing.map(_ => span(cls := "eva-editor-page__notice", role := "status", text <-- label("exerciseNotFound")))),
      mainTag(cls := "eva-editor-page__editor", freeEditor.getDomElement()))
  }
}
