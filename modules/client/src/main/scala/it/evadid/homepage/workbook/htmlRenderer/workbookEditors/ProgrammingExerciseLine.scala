package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig, EvaProjectControls}
import org.scalajs.dom
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentPreview}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookLabel}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionRow
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.reports.GradedPart

/** The one rendering of programming exercises; renderers supply only what differs: Eva's configuration (languages
  * and Snap palette), the task text and their extra cards.
  *
  * The overview line starts with the program card: the whole answer in the configured languages
  * ([[CodeView.selectedProgram]]), previewed like the programs of matching and sorting items
  * ([[WorkbookContentPreview.program]]), which opens the fullscreen editor when clicked (hovering it says so). The
  * `overviewCards` (such as the turtle preview) follow. The line adds the Code row to its rail ([[codeRow]]). Eva shows
  * the answer beside the [[TaskSidePanel]]: the task with the `modules` as the first tab, then the tests and hints, whose views
  * draw on the answer through `sources`. The editor and its modules are created on opening, so they start from the
  * current answer and are released when fullscreen closes.
  */
object ProgrammingExerciseLine {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
                                       config: EvaEditorConfig, task: Option[LanguageMapContentId] = None, overviewCards: Seq[ElementCard] = Nil, offersDrawing: Boolean,
                                       modules: () => Seq[ElementCard] = () => Nil, sources: DerivedContentView.Sources)(using InteractionFormat.State[F] =:= ProgrammingState): AtomarLineRendering =
  {
    val open = () => editor(fullInfo, part, answer, config, task, modules(), sources)
    AtomarLineRendering.partCardLine(fullInfo, part, programCard(fullInfo, answer.signal, config, Some(open)) +: overviewCards,
      Seq(codeRow(fullInfo, part, answer, config, offersDrawing, open)))
  }

  /** Eva on `answer` beside the side panel of `part` (an exercise, or a stage of a shared one) with `task` and
    * `modules`.
    */
  def editor[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, task: Option[LanguageMapContentId], modules: Seq[ElementCard],
      sources: DerivedContentView.Sources)(using InteractionFormat.State[F] =:= ProgrammingState): EditorShell = {
    val exercise = part.interaction
    val eva = WorkbookEvaEditor(fullInfo, exercise, answer, config)
    TaskEditorShell(eva, TaskSidePanel(fullInfo, exercise, task.map(WorkbookEvaEditor.instruction(part.element.elementId, _)),
      fullInfo.reporters.gradingFor(part), modules, sources, TaskSidePanel.Checks.OwnTab))
  }

  /** The preview of `answer`, opening `editor` (where given) when clicked; the class overview shows a learner's answer
    * with it, the grading page without.
    */
  def programCard(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig,
      editor: Option[() => HtmlAppElement]): ElementCard = {
    val preview = WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("Canvas")),
      () => programView(fullInfo, answer, config))
    ElementCard(fullInfo, WorkbookContent(InteractionEditorLabel.ProgrammingEditor("Canvas")), div(cls := "program-card",
      editor.fold(div(cls := "program-card__preview", preview))(open => div(cls := "program-card__preview", preview,
        span(cls := "program-card__overlay", aria.hidden := true,
          span(cls := "program-card__overlay-label", UiIcon.Edit.element,
            span(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.Editor("ClickToEdit"))))),
        // The preview's own controls (enlarging it) act as they are; a click anywhere else edits.
        onClick.filter(event => Option(event.target.asInstanceOf[dom.Element].closest("button, a, [role=button]")).isEmpty) -->
          (_ => fullInfo.displayControl.setFullscreen(open()))))))
  }

  /** The row of the answer as a program: its download per language, with `offersDrawing` also of its drawing, and upload
    * ([[EvaProjectControls.lineTransfers]]) |
    * where the workbook offers one, the link to the exercise alone ([[ExerciseLinkButton]]) | the button opening the
    * editor.
    */
  private def codeRow[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
      config: EvaEditorConfig, offersDrawing: Boolean, editor: () => HtmlAppElement)(using InteractionFormat.State[F] =:= ProgrammingState): InteractionRow = {
    val exercise = part.interaction
    InteractionRow("code", InteractionRow.Entry(Val(UiIcon.Source), WorkbookLabel.InteractionRow("Code"),
      fullInfo.signals.textSignal(WorkbookLabel.InteractionRow("CodeTooltip"))), () => InteractionRow.Columns(
        div(cls := "code-transfers", EvaProjectControls.lineTransfers(answer, config.enabledLanguages.filter(CodeView.previewLanguages.contains),
          WorkbookEvaEditor.environment(fullInfo, exercise), Val(config),
          fullInfo.signals.textSignal(InteractionEditorLabel.ProgramExecution("DownloadAs")), offersDrawing,
          ProgramRunRequest(inputs = ProgramRunAnnotator.inputsOf(exercise)))),
        ExerciseLinkButton(fullInfo, exercise, InteractionEditorLabel.ProgrammingEditor("LinkToCopy"), cls := "interaction-drawer__link"),
        AtomarLineRendering.openEditorButton(fullInfo, editor, AtomarLineRendering.OpenEditorLabel, cls := "feedback-action feedback-action--primary")))
  }

  /** The whole answer in `config`'s languages, as the editor's class mode shows it, not only where it starts. */
  def programView(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig): Element =
    CodeView.selectedProgram(answer, fullInfo.homepage.programmingLanguage.signal, Val(config.enabledLanguages),
      fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, config.snapConfig, fullProject = true)
}
