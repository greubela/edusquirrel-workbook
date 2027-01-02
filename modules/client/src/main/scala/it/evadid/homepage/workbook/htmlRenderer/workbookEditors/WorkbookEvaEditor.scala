package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.homepage.webElements.editor.AnswerHistory
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.{EvaEditor, EvaEditorConfig, EvaEditorEnvironment, EvaEditorLabels, WorkbookLanguage}
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.webElements.editor.code.eva.program.{ProgramTraceSource, RequestedAnnotation}
import it.evadid.vm.execution.ProgramEngine
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.InteractionHistory
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.runnerVar
import it.evadid.homepage.webElements.editor.code.eva.debug.SteppedRuns
import it.evadid.vm.execution.ExecutionLimits
import it.evadid.workbook.interactions.programming.{ProgramRunAnnotator, ProgrammingExercise}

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
      ProgramTraceSource.of(fullInfo.interactions, exercise, fullInfo.loggerSystemInfo.uiAndDomLogger,
        fullInfo.homepage.structureEditorConfig.runnerVar),
      Option.when(runs(exercise))(SteppedRuns(
        RequestedAnnotation.of(fullInfo.interactions, exercise, AnnotationFormat.ProgramRunFormat, fullInfo.loggerSystemInfo.uiAndDomLogger,
          ProgramRunAnnotator.learnerRun(ProgramEngine.Pyodide, ProgramRunAnnotator.inputsOf(exercise))),
        exercise match {
          case programming: ProgrammingExercise => programming.editorConfig.debugSteps
          case _ => ExecutionLimits.defaultRecordedSteps
        })),
      Option.when(runs(exercise))((state, request) => PageWorkers.programForms.run(state,
        request.copy(inputs = ProgramRunAnnotator.inputsOf(exercise)))),
      Some(programs.substituteCo[AnswerHistory](AnswerHistory.of(fullInfo.interactions, exercise))),
      Some(programs(exercise.defaultValue)),
      partialAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, UpdateImportance.MINOR))),
      temporaryAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, UpdateImportance.TEMPORARY))),
      // The exercise's own program stays the exercise's in any language; a given answer changes like any other.
      convertedAnswer = Some(programs.substituteCo[Var](fullInfo.interactions.boundVar(exercise, change =>
        if InteractionHistory.isGiven(change.lastState.updateImportance) then UpdateImportance.MAJOR else UpdateImportance.DEFAULT))),
      commitRequests = fullInfo.interactions.commitRequests(exercise),
      structureEditorConfig = fullInfo.homepage.structureEditorConfig,
      openSettings = Some(Observer(_ => fullInfo.displayControl.showSettings(true))))

  /** Whether the learner runs their answers of `exercise`. */
  private def runs(exercise: WorkbookInteractionElement[?]): Boolean =
    exercise.annotators.exists(_.format == AnnotationFormat.ProgramRunFormat)

  def apply[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState], config: EvaEditorConfig)
                                   (using InteractionFormat.State[F] =:= ProgrammingState): EvaEditor =
    EvaEditor(answer, Var(config), environment(fullInfo, exercise), language = Some(WorkbookLanguage(fullInfo.homepage.programmingLanguage, fullInfo.signals.availableProgrammingLanguages)))

  /** Eva on `answer` alone, outside any exercise: nothing it does reaches the page's answers, their history or
    * grading, e.g. a teacher trying out a learner's program ([[it.evadid.homepage.workbook.htmlRenderer.AnswerPreview]]).
    */
  def detached(fullInfo: FullInfo, answer: Var[ProgrammingState], config: EvaEditorConfig): EvaEditor =
    EvaEditor(answer, Var(config), EvaEditorEnvironment(fullInfo.loggerSystemInfo.uiAndDomLogger,
      EvaEditorLabels.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages), fullInfo.signals.currentLanguage,
      structureEditorConfig = fullInfo.homepage.structureEditorConfig,
      openSettings = Some(Observer(_ => fullInfo.displayControl.showSettings(true)))),
      language = Some(WorkbookLanguage(fullInfo.homepage.programmingLanguage, fullInfo.signals.availableProgrammingLanguages)))

  /** The exercise text shown in the editor's side panel. */
  def instruction(elementId: ElementId, text: LanguageMapContentId): ContentDisplay = ContentDisplay(ElementId(elementId.text + "-sidebar-instruction"), WorkbookContent(text))
}
