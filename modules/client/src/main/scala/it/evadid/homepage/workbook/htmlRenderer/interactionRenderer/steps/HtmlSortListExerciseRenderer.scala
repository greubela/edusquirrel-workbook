package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.Var
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorConfig
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.SortListExercise
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.vm.state.snap.ProgrammingEditorPalette
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.reports.GradedPart

/** Sorting counterpart of the recreate-turtle renderer: the shared programming line with a step-by-step replay of
  * the sort function's list operations, in the overview and beside the editor.
  */
case object HtmlSortListExerciseRenderer extends LineBasedRenderingFactory[SortListExercise] {

  private[homepage] def sortStepsCard(fullInfo: FullInfo, element: SortListExercise, answer: Var[ProgrammingState]): ElementCard =
    ElementCard.preview(fullInfo, WorkbookContent(InteractionEditorLabel.SortSteps("Title")), new SortStepPanel(answer.signal, element.exampleRun, element.exampleList,
      PreviewRuns.of(fullInfo.interactions, element), id => fullInfo.signals.textSignal(id)).getDomElement(), icon = Some(UiIcon.Steps))

  override protected def createRendering(fullInfo: FullInfo, element: SortListExercise): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    ProgrammingExerciseLine(fullInfo, GradedPart.whole(element), answer,
      EvaEditorConfig(enabledLanguages = element.allowedLanguages, snapConfig = SnapCodeEditorConfig.forPalette(ProgrammingEditorPalette.Lists)),
      element.instructionText,
      overviewCards = List(sortStepsCard(fullInfo, element, answer)),
      sideCards = () => List(sortStepsCard(fullInfo, element, answer)))
  }
}
