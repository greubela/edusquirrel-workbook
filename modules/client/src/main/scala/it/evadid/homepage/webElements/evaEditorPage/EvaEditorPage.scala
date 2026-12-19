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
import it.evadid.workbook.content.CreateEvaEditorWorkbook
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Eva as a tool of its own: a thin bar (back to the catalogue, title, page languages) above Eva, which fills the
  * window as a workbook's fullscreen editor does, on the program of [[CreateEvaEditorWorkbook]]. Eva is created as in
  * a workbook ([[WorkbookEvaEditor]]), so it runs, debugs and keeps its history alike, but the page is no task: its
  * shell has only Eva's own tabs (settings, console), no task or grading tab ([[EditorShell]] standalone).
  */
final class EvaEditorPage(fullInfo: FullInfo) extends HtmlAppElement {
  private def label(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId("evaEditorPage/" + key))

  private val program = CreateEvaEditorWorkbook.program

  private def editor: EditorShell = {
    val eva = WorkbookEvaEditor(fullInfo, program, fullInfo.interactions.boundVar(program, UpdateImportance.MAJOR),
      HtmlProgrammingExerciseRenderer.config(program))
    // Eva shows the answer's history in its toolbar ([[EvaEditor.showsHistory]]).
    EditorShell(eva, Nil, fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None)
  }

  override def getDomElement(): Element = div(cls := "eva-editor-page",
    headerTag(cls := "eva-editor-page__bar",
      a(cls := "eva-editor-page__back", href := "../workbooks/", "← ", text <-- label("back")),
      h1(cls := "eva-editor-page__title", text <-- label("title")),
      LanguageSelectionLine(fullInfo).getDomElement()),
    mainTag(cls := "eva-editor-page__editor", editor.getDomElement()))
}
