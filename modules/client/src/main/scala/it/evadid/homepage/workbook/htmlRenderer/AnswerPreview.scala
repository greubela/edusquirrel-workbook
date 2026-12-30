package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.state.ProgrammingState
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.controlElements.SettingsSideTab
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.WorkbookEvaEditor
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** Another person's answer as the workbook's overview shows it, and the editor opened on a copy of it, where neither
  * needs answer state of the page: the submission review and the class overview show them. Only programs of editable
  * exercises have them so far; other answers are read as text ([[it.evadid.workbook.review.AnswerText]]).
  */
object AnswerPreview {
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F]): Option[Seq[Element]] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) if !exercise.editorConfig.readOnly =>
        Some(HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, Val(program)))
      case _ => None
    }

  /** The editor on a copy of `answer`, which nothing saves: closing it discards every change. */
  def editor[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F]): Option[() => EditorShell] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) if !exercise.editorConfig.readOnly => Some(() => {
        val eva = WorkbookEvaEditor.detached(fullInfo, Var(program), HtmlProgrammingExerciseRenderer.config(exercise))
        EditorShell(eva, None, Nil, SettingsSideTab.of(fullInfo, eva), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")), None)
      })
      case _ => None
    }
}
