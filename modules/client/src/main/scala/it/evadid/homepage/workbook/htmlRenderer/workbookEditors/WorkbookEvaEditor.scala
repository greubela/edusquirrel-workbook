package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.core.datastructures.language.WorkbookContent

import it.evadid.workbook.history.AnswerNavigation
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditor, EvaEditorConfig, EvaEditorEnvironment, EvaEditorLabels, WorkbookLanguage}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramTraceSource, RequestedAnnotation}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.runnerVar

/** The single way workbook renderers create Eva: page logging, localized labels, the display language, the
  * exercise's id, which names project downloads, and the user's structure editor configuration.
  */
object WorkbookEvaEditor {
  /** Eva's environment for `exercise`, which runs and debugs the answer as its annotators do: structure editors write commits that leave drafts as MINOR changes, an opened
    * answer's definition order as a TEMPORARY one, and commit their drafts when the controller asks for the committed
    * answer (before grading or running).
    */
  def environment[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F])(using programs: InteractionFormat.State[F] =:= ProgrammingState): EvaEditorEnvironment =
    EvaEditorEnvironment(
      fullInfo.loggerSystemInfo.uiAndDomLogger,
      EvaEditorLabels.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages),
      fullInfo.signals.currentLanguage,
      EditorMode.InExercise(exercise),
      Some(ProgramTraceSource.of(fullInfo.interactions, exercise, fullInfo.loggerSystemInfo.uiAndDomLogger,
        fullInfo.homepage.structureEditorConfig.runnerVar)),
      Option.when(exercise.annotators.exists(_.format == AnnotationFormat.ProgramStepsFormat))(
        RequestedAnnotation.of(fullInfo.interactions, exercise, AnnotationFormat.ProgramStepsFormat, fullInfo.loggerSystemInfo.uiAndDomLogger)),
      Some(EvaEditorEnvironment.AnswerHistory(
        programs.substituteCo[[S] =>> Signal[AnswerNavigation[S]]](fullInfo.interactions.navigationSignal(exercise)),
        choose => fullInfo.interactions.navigate(exercise, navigation =>
          choose(programs.substituteCo[AnswerNavigation](navigation)).map(programs.flip.substituteCo[AnswerNavigation.Target])))),
      Some(programs(exercise.defaultValue)),
      partialAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, UpdateImportance.MINOR))),
      temporaryAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, UpdateImportance.TEMPORARY))),
      commitRequests = fullInfo.interactions.commitRequests(exercise),
      structureEditorConfig = fullInfo.homepage.structureEditorConfig)

  def apply[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState], config: EvaEditorConfig)
                                   (using InteractionFormat.State[F] =:= ProgrammingState): EvaEditor =
    EvaEditor(answer, Var(config), environment(fullInfo, exercise), language = Some(WorkbookLanguage(fullInfo.homepage.programmingLanguage, fullInfo.signals.availableProgrammingLanguages)))

  /** The exercise text shown in the editor's side panel. */
  def instruction(elementId: String, text: LanguageMapContentId): ContentDisplay = ContentDisplay(elementId + "-sidebar-instruction", WorkbookContent(text))
}
