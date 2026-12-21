package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig, EvaProjectControls}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionFeedbackPanel
import org.scalajs.dom
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.reports.GradedPart

/** The one rendering of programming exercises; renderers supply only what differs: Eva's configuration (languages
  * and Snap palette), the task text and their extra cards.
  *
  * The overview line starts with the program card: the whole answer in the configured languages
  * ([[CodeView.selectedProgram]]), previewed like the programs of matching and sorting items
  * ([[WorkbookContentPreview.program]]), which opens the fullscreen editor when clicked (hovering it says so); below it
  * the line's bar: the answer's download per language and upload ([[EvaProjectControls.lineTransfers]]) and, where the
  * workbook offers one, the link to the exercise alone ([[ExerciseLinkButton]]) at the left, at
  * the right the button opening the editor and the hint and check controls
  * ([[InteractionFeedbackPanel.barControls]]), which take the place of the feedback panel below the line. The
  * `overviewCards` (such as the turtle preview) follow. Eva shows the answer beside the [[GradingSidePanel]]: the task,
  * the `sideCards` and the feedback. The editor and its side cards are created on opening, so they start from the
  * current answer and are released when fullscreen closes.
  */
object ProgrammingExerciseLine {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
                                       config: EvaEditorConfig, task: Option[LanguageMapContentId] = None, overviewCards: Seq[ElementCard] = Nil,
                                       sideCards: () => Seq[ElementCard] = () => Nil)(using InteractionFormat.State[F] =:= ProgrammingState): AtomarLineRendering =
    AtomarLineRendering.partCardLine(fullInfo, part, programCard(fullInfo, part, answer, config,
      () => editor(fullInfo, part, answer, config, task, sideCards())) +: overviewCards, ownFeedback = true)

  /** Eva on `answer` beside the grading side panel of `part` (an exercise, or a stage of a shared one) with `task` and
    * `sideCards`; editing the answer shows the first card again (the comparison rather than the replay of the previous
    * program).
    */
  def editor[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, task: Option[LanguageMapContentId], sideCards: Seq[ElementCard])(using InteractionFormat.State[F] =:= ProgrammingState): EditorShell = {
    val exercise = part.interaction
    val eva = WorkbookEvaEditor(fullInfo, exercise, answer, config)
    TaskEditorShell(eva, GradingSidePanel(fullInfo, exercise, task.map(WorkbookEvaEditor.instruction(part.element.elementId, _)),
      fullInfo.reporters.gradingFor(part), sideCards,
      modulesReset = answer.signal.changes.mapToUnit))
  }

  /** The preview of `answer`, opening `editor` when clicked, above the line's bar. */
  private def programCard[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, editor: () => HtmlAppElement)(using InteractionFormat.State[F] =:= ProgrammingState): ElementCard = {
    val exercise = part.interaction
    val open = () => fullInfo.displayControl.setFullscreen(editor())
    val languages = config.enabledLanguages.filter(CodeView.previewLanguages.contains)
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.ProgrammingEditor("Canvas")), div(cls := "program-card",
      div(cls := "program-card__preview",
        WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("Canvas")),
          () => programView(fullInfo, answer.signal, config)),
        span(cls := "program-card__overlay", aria.hidden := true,
          span(cls := "program-card__overlay-label", UiIcon.Edit.element,
            span(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.Editor("ClickToEdit"))))),
        // The preview's own controls (enlarging it) act as they are; a click anywhere else edits.
        onClick.filter(event => Option(event.target.asInstanceOf[dom.Element].closest("button, a, [role=button]")).isEmpty) --> (_ => open())),
      div(cls := "program-card__bar",
        EvaProjectControls.lineTransfers(answer, languages, WorkbookEvaEditor.environment(fullInfo, exercise), Val(config),
          fullInfo.signals.textSignal(InteractionEditorLabel.ProgramExecution("DownloadAs"))),
        ExerciseLinkButton(fullInfo, exercise),
        span(cls := "program-card__spacer"),
        button(typ := "button", cls := "program-card__edit", UiIcon.Open.element,
          span(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.Editor("Edit"))), onClick --> (_ => open())),
        InteractionFeedbackPanel.barControls(fullInfo, exercise, fullInfo.reporters.gradingFor(part), open))))
  }

  /** The whole answer in `config`'s languages, as the editor's class mode shows it, not only where it starts. */
  def programView(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig): Element =
    CodeView.selectedProgram(answer, fullInfo.homepage.programmingLanguage.signal, Val(config.enabledLanguages),
      fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, config.snapConfig, fullProject = true)
}
