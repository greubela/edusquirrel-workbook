package it.evadid.homepage.webElements.sitePage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation.{EvacuationConstructFloorRenderer, EvacuationFlowRenderer, EvacuationSimulationRenderer}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.network.NetworkTrainingRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.TaskEditorShell
import it.evadid.homepage.workbook.htmlRenderer.AnswerBinding
import it.evadid.workbook.content.SingleExercise.{Found, Opened}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** An exercise on its own on its editor's page ([[Found]], whose workbook the page has opened): its editor exactly as
  * that workbook's fullscreen editor shows it, beside its task, on the workbook's own answer. The bar names the workbook
  * and the exercise ([[Found.title]]) and leads back to the page the exercise names, if any ([[Found.page]]).
  */
object SingleExercisePage {
  def apply(fullInfo: FullInfo, found: Found): HtmlElement =
    SitePage(fullInfo, None, found.page.map(SitePage.Back(_, SitePage.label(fullInfo, "backToWorkbook"))),
      fullInfo.signals.textSignal(found.workbook.loadedWorkbook.metadata.workbookTitle),
      Seq(span(cls := "site-page__section", text <-- fullInfo.signals.messageSignal(found.title))),
      editor(fullInfo, found.exercise).getDomElement())

  /** The exercise's fullscreen editor, as its renderer opens it. */
  private def editor(fullInfo: FullInfo, exercise: Opened): EditorShell = {
    val answers = fullInfo.interactions
    exercise match {
      case Opened.Programming(e) => HtmlProgrammingExerciseRenderer.editor(fullInfo, e, answers.boundVar(e, UpdateImportance.MAJOR))
      case Opened.EvacuationFloor(e) =>
        TaskEditorShell.of(fullInfo, e, EvacuationConstructFloorRenderer.editor(fullInfo, e, AnswerBinding.page(fullInfo, e, UpdateImportance.MAJOR)))
      case Opened.EvacuationSimulation(e) =>
        TaskEditorShell.of(fullInfo, e, EvacuationSimulationRenderer.editor(fullInfo, e, AnswerBinding.page(fullInfo, e, UpdateImportance.MAJOR)))
      case Opened.EvacuationFlow(e) =>
        TaskEditorShell.of(fullInfo, e, EvacuationFlowRenderer.editor(fullInfo, e, AnswerBinding.page(fullInfo, e, UpdateImportance.MAJOR), None))
      case Opened.NetworkTraining(e) =>
        TaskEditorShell.of(fullInfo, e, NetworkTrainingRenderer.editor(fullInfo, e, AnswerBinding.page(fullInfo, e, UpdateImportance.MAJOR)))
    }
  }
}
