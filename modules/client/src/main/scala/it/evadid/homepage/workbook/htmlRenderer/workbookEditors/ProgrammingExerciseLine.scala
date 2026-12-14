package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.{CodeView, EvaEditorConfig}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The one rendering of programming exercises; renderers supply only what differs: Eva's configuration (languages
  * and Snap palette), the task text and their extra cards.
  *
  * The overview line starts with the program card ([[AtomarLineRendering.editorCard]]): the answer in the configured
  * languages ([[CodeView.selectedProgram]]) above the button that opens the fullscreen editor; `overviewCards` follow. Eva shows
  * the answer beside the [[GradingSidePanel]]: the task, the `sideCards` and the feedback. The editor and its side
  * cards are created on opening, so they start from the current answer and are released when fullscreen closes.
  */
object ProgrammingExerciseLine {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, task: Option[LanguageMapContentId] = None, overviewCards: Seq[ElementCard] = Nil,
      sideCards: () => Seq[ElementCard] = () => Nil)(using InteractionFormat.State[F] =:= ProgrammingState): AtomarLineRendering =
    AtomarLineRendering.cardLine(fullInfo, exercise, programCard(fullInfo, exercise, answer, config,
      () => editor(fullInfo, exercise, answer, config, task, sideCards())) +: overviewCards)

  /** Eva on `answer` beside the grading side panel with `task` and `sideCards`. */
  def editor[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, task: Option[LanguageMapContentId], sideCards: Seq[ElementCard])(using InteractionFormat.State[F] =:= ProgrammingState): EditorWithSidePanel =
    EditorWithSidePanel(WorkbookEvaEditor(fullInfo, exercise, answer, config),
      GradingSidePanel(fullInfo, exercise, task.map(WorkbookEvaEditor.instruction(exercise.elementId, _)),
        fullInfo.reporters.reportersFor(exercise).grading, sideCards))

  /** The answer in `config`'s languages, above the button opening `editor`. */
  private def programCard[F <: InteractionFormat](fullInfo: FullInfo, exercise: WorkbookInteractionElement[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, editor: () => HtmlAppElement): ElementCard =
    AtomarLineRendering.editorCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("Canvas"), programView(fullInfo, answer.signal, config), editor)

  /** The answer in `config`'s languages ([[CodeView.selectedProgram]]), as the program card shows it. */
  def programView(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig): Element =
    CodeView.selectedProgram(answer, fullInfo.homepage.programmingLanguage, Val(config.enabledLanguages),
      fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage, config.snapConfig)
}
