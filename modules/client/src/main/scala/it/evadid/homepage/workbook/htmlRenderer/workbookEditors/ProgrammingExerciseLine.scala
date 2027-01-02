package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.interactions.programming.forms.ShownCode
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig, EvaProjectControls}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ClickToEdit, ElementCard}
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
  * ([[WorkbookContentPreview.program]]), which opens the fullscreen editor when clicked ([[ClickToEdit]]). The
  * `overviewCards` (such as the turtle preview) follow. The line adds the Code row to its rail ([[codeRow]]). Eva shows
  * the answer beside the [[TaskSidePanel]]: the task with the `modules` as the first tab, then the tests and hints, whose views
  * draw on the answer through `sources`. The editor and its modules are created on opening, so they start from the
  * current answer and are released when fullscreen closes.
  */
object ProgrammingExerciseLine {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, part: GradedPart[F], answer: Var[ProgrammingState],
                                       config: EvaEditorConfig, task: Option[LanguageMapContentId] = None, overviewCards: Seq[ElementCard] = Nil, offersDrawing: Boolean,
                                       modules: () => Seq[ElementCard] = () => Nil, sources: DerivedContentView.Sources)(using InteractionFormat.State[F] =:= ProgrammingState): AtomarLineRendering = {
    val open = () => editor(fullInfo, part, answer, config, task, modules(), sources)
    val continues = fullInfo.current.workbookInfo.exists(_.loadedWorkbook.continuingTasks.contains(part.element.elementId))
    AtomarLineRendering.partCardLine(fullInfo, part, programCard(fullInfo, answer.signal, config, Some(open), continues) +: overviewCards,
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
    TaskEditorShell(eva, TaskSidePanel(fullInfo, part, task.map(WorkbookEvaEditor.instruction(part.element.elementId, _)),
      fullInfo.reporters.gradingFor(part), modules, sources, TaskSidePanel.Checks.OwnTab))
  }

  /** The preview of `answer`, opening `editor` (where given) when clicked; the class overview shows a learner's answer
    * with it, the grading page without. Its title tells where the task `continues` the program of an earlier one.
    */
  def programCard(fullInfo: FullInfo, answer: Signal[ProgrammingState], config: EvaEditorConfig,
      editor: Option[() => HtmlAppElement], continues: Boolean = false): ElementCard = {
    val title = InteractionEditorLabel.ProgrammingEditor(if continues then "ContinuedCanvas" else "Canvas")
    val preview = WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(title),
      () => programView(fullInfo, answer, config))
    ElementCard(fullInfo, WorkbookContent(title), div(cls := "program-card",
      div(cls := "program-card__preview", editor.fold[Modifier[HtmlElement]](preview)(ClickToEdit(fullInfo, preview, _)))))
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
      div(cls := "code-transfers", EvaProjectControls.lineTransfers(answer, config.enabledLanguages.filter(ShownCode.languages.contains),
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
