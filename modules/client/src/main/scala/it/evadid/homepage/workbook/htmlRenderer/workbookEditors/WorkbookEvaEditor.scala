package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaEditorEnvironment, EvaEditorLabels}
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.programming.ProgrammingExerciseEnvironment
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The single way workbook renderers create Eva: page logging, localized labels, the display language, the
  * exercise's programming environment and its id, which names project downloads.
  */
object WorkbookEvaEditor {
  type Exercise = WorkbookElement & ProgrammingExerciseEnvironment

  def environment(fullInfo: FullInfo, exercise: Exercise): EvaEditorEnvironment = EvaEditorEnvironment(
    fullInfo.loggerSystemInfo.uiAndDomLogger,
    EvaEditorLabels.fromContent(fullInfo.signals.textSignal),
    fullInfo.signals.currentLanguage,
    exercise.environment,
    exercise.elementId)

  def apply(fullInfo: FullInfo, exercise: Exercise, answer: Var[ProgrammingState], config: EvaEditorConfig): EvaEditor =
    EvaEditor(answer, Var(config), environment(fullInfo, exercise), language = Some(fullInfo.homepage.programmingLanguage))

  /** The exercise text shown in the editor's side panel. */
  def instruction(elementId: String, text: LanguageMapContentId): ContentDisplay = ContentDisplay(elementId + "-sidebar-instruction", text)
}
