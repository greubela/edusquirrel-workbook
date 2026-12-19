package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.core.datastructures.language.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.{CodeView, EvaEditorConfig, EvaProjectControls}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.vm.state.ProgrammingState

/** The one rendering of programming exercises; renderers supply only what differs: Eva's configuration (languages
  * and Snap palette), the task text and their extra cards.
  *
  * The overview line starts with the actions card: the button that opens the fullscreen editor and the project upload and
  * download of Eva's console ([[EvaProjectControls.transfers]]) and the link to the exercise alone, downloading in the language the program card shows. The program card follows with the whole answer in
  * the configured languages ([[CodeView.selectedProgram]]), previewed like the programs of matching and sorting items
  * ([[WorkbookContentPreview.program]]), then the `overviewCards` (such as the turtle preview). Eva shows
  * the answer beside the [[GradingSidePanel]]: the task, the `sideCards` and the feedback. The editor and its side
  * cards are created on opening, so they start from the current answer and are released when fullscreen closes.
  */
object ProgrammingExerciseLine {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
                                       config: EvaEditorConfig, task: Option[LanguageMapContentId] = None, overviewCards: Seq[ElementCard] = Nil,
                                       sideCards: () => Seq[ElementCard] = () => Nil)(using InteractionFormat.State[F] =:= ProgrammingState): AtomarLineRendering =
    AtomarLineRendering.cardLine(fullInfo, exercise, actionsCard(fullInfo, exercise, answer, config,
      () => editor(fullInfo, exercise, answer, config, task, sideCards())) +: programCard(fullInfo, answer, config) +: overviewCards)

  /** Eva on `answer` beside the grading side panel with `task` and `sideCards`; editing the answer shows the first card
    * again (the comparison rather than the replay of the previous program).
    */
  def editor[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, task: Option[LanguageMapContentId], sideCards: Seq[ElementCard])(using InteractionFormat.State[F] =:= ProgrammingState): EditorShell = {
    val eva = WorkbookEvaEditor(fullInfo, exercise, answer, config)
    TaskEditorShell(eva, GradingSidePanel(fullInfo, exercise, task.map(WorkbookEvaEditor.instruction(exercise.elementId, _)),
      fullInfo.reporters.reportersFor(exercise).grading, sideCards,
      modulesReset = answer.signal.changes.mapToUnit))
  }

  /** The button opening `editor`, then the project upload and download of `answer` that `config` offers and, where the
    * workbook offers one, the link to the exercise alone ([[ExerciseLinkButton]]).
    */
  private def actionsCard[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, editor: () => HtmlAppElement)(using InteractionFormat.State[F] =:= ProgrammingState): ElementCard =
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.ProgrammingEditor("Actions")), div(cls := "editor-actions",
      AtomarLineRendering.openEditorButton(fullInfo, editor),
      EvaProjectControls.transfers(answer, CodeView.shownLanguage(fullInfo.homepage.programmingLanguage.signal, Val(config.enabledLanguages)),
        WorkbookEvaEditor.environment(fullInfo, exercise), Val(config)),
      ExerciseLinkButton(fullInfo, exercise)))

  private def programCard(fullInfo: FullInfo, answer: Var[ProgrammingState], config: EvaEditorConfig): ElementCard =
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.ProgrammingEditor("Canvas")),
      WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("Canvas")),
        () => programView(fullInfo, answer.signal, config)))

  /** The whole answer in `config`'s languages, as the editor's class mode shows it, not only where it starts. */
  def programView(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig): Element =
    CodeView.selectedProgram(answer, fullInfo.homepage.programmingLanguage.signal, Val(config.enabledLanguages),
      fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, config.snapConfig, fullProject = true)
}
