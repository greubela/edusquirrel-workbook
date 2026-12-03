package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaEditorEnvironment, EvaEditorLabels}
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.programming.ProgrammingExerciseEnvironment
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance

/** The single way workbook renderers create Eva: page logging, localized labels, the display language, the
  * exercise's programming environment and its id, which names project downloads.
  */
object WorkbookEvaEditor {
  type Exercise[F <: InteractionFormat] = WorkbookInteractionElement[F] & ProgrammingExerciseEnvironment

  /** Eva's environment for `exercise`: structure editors write commits that leave drafts as MINOR changes and commit
    * their drafts when the controller asks for the committed answer (before grading or running).
    */
  def environment[F <: InteractionFormat](fullInfo: FullInfo, exercise: Exercise[F])(using programs: InteractionFormat.State[F] =:= ProgrammingState): EvaEditorEnvironment =
    EvaEditorEnvironment(
      fullInfo.loggerSystemInfo.uiAndDomLogger,
      EvaEditorLabels.fromContent(fullInfo.signals.textSignal),
      fullInfo.signals.currentLanguage,
      exercise.environment,
      exercise.elementId,
      Some(ProgramTraceSource.of(fullInfo.interactions, exercise, fullInfo.loggerSystemInfo.uiAndDomLogger)),
      Some(() => fullInfo.interactions.setStateFromUserInteraction(exercise, exercise.defaultValue, UpdateImportance.MAJOR)),
      partialAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, UpdateImportance.MINOR))),
      commitRequests = fullInfo.interactions.commitRequests(exercise))

  def apply[F <: InteractionFormat](fullInfo: FullInfo, exercise: Exercise[F], answer: Var[ProgrammingState], config: EvaEditorConfig)
      (using InteractionFormat.State[F] =:= ProgrammingState): EvaEditor =
    EvaEditor(answer, Var(config), environment(fullInfo, exercise), language = Some(fullInfo.homepage.programmingLanguage))

  /** The exercise text shown in the editor's side panel. */
  def instruction(elementId: String, text: LanguageMapContentId): ContentDisplay = ContentDisplay(elementId + "-sidebar-instruction", text)
}
