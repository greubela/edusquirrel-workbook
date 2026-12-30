package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, WorkbookEvaEditor}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.ProgrammingExercise

/** Another person's answer as the workbook's line shows it, on a copy of the answer that nothing saves: the submission
  * review and the class overview show it.
  */
object AnswerPreview {
  /** The preview of `answer` to `interaction`: a program as its exercise's overview line shows it, any other answer as
    * its renderer's [[AnswerView]] ([[HtmlRenderFactory.answerViewOf]], [[AnswerView.content]]); none where the
    * renderer shows only the page's answer. Where the interaction has an editor and the page shows fullscreen elements
    * (`editable`), its button opens the editor on the copy above the page. Programs have their own way because the
    * page's Eva editor writes partial answers into the page's answers; the copy opens in a detached one
    * ([[WorkbookEvaEditor.detached]]).
    */
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F],
      editable: Boolean): Option[Element] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) =>
        Option.unless(exercise.editorConfig.readOnly) {
          val copy = Var[ProgrammingState](program)
          HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, copy.signal, Option.when(editable)(() =>
            TaskEditorShell.detached(fullInfo, WorkbookEvaEditor.detached(fullInfo, copy, HtmlProgrammingExerciseRenderer.config(exercise)))))
        }
      case _ => HtmlRenderFactory.answerViewOf(fullInfo, interaction, answer).map(view =>
        div(children <-- AnswerView.content(fullInfo, interaction, view, Option.when(editable)(TaskEditorShell.detached(fullInfo, _))).allElementsSignal))
    }
}
