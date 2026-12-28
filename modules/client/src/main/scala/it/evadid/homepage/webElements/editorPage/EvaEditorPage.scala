package it.evadid.homepage.webElements.editorPage

import it.evadid.homepage.workbook.htmlRenderer.controlElements.SettingsSideTab
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.WorkbookEvaEditor
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.{CreateEvaEditorWorkbook, SingleExercise, SiteRoute}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Eva as a tool of its own ([[EditorPage]]).
  *
  * With an exercise of a workbook ([[SingleExercise.Found]], whose workbook the page has opened), Eva shows it exactly as
  * that workbook's fullscreen editor does ([[HtmlProgrammingExerciseRenderer.editor]]: task, previews, hints and
  * checks) on the workbook's own answer; the bar names the workbook and the section and leads back to the page the
  * exercise names ([[SingleExercise.Found.page]]).
  * Otherwise Eva edits the program of [[CreateEvaEditorWorkbook]], created as in a workbook ([[WorkbookEvaEditor]]) so
  * that it runs, debugs and keeps its history alike, but as no task: its shell has only Eva's own tabs; an address
  * that names no exercise (`target` is `Left(Some(...))`) is noted in the bar.
  */
final class EvaEditorPage(fullInfo: FullInfo, target: Either[Option[SingleExercise.Address], SingleExercise.Found]) extends HtmlAppElement {
  private def label(key: String): Signal[String] = EditorPage.label(fullInfo, key)

  private def freeEditor: EditorShell = {
    val program = CreateEvaEditorWorkbook.program
    val eva = WorkbookEvaEditor(fullInfo, program, fullInfo.interactions.boundVar(program, UpdateImportance.MAJOR),
      HtmlProgrammingExerciseRenderer.config(program))
    // Eva shows the answer's history in its toolbar ([[EvaEditor.showsHistory]]).
    EditorShell(eva, None, Nil, Some(SettingsSideTab(fullInfo)), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None)
  }

  override def getDomElement(): Element = target match {
    case Right(found) => EditorPage(fullInfo, found.page.href, label(found.page match {
      case SiteRoute.Workbook(_) => "backToWorkbook"
      case _ => "back"
    }),
      fullInfo.signals.textSignal(found.workbook.loadedWorkbook.metadata.workbookTitle),
      Seq(span(cls := "editor-page__section", text <-- fullInfo.signals.textSignal(found.section.metadata.sectionTitle))),
      HtmlProgrammingExerciseRenderer.editor(fullInfo, found.exercise, fullInfo.interactions.boundVar(found.exercise, UpdateImportance.MAJOR))
        .getDomElement())
    case Left(missing) => EditorPage(fullInfo, SiteRoute.Catalogue.href, label("back"), label("evaTitle"),
      missing.toSeq.map(_ => span(cls := "editor-page__notice", role := "status", text <-- label("exerciseNotFound"))),
      freeEditor.getDomElement())
  }
}
