package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, WorkbookEvaEditor}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.programming.ProgrammingExercise

/** Another person's answer as the workbook's line shows it, on a copy of the answer that nothing saves: the submission
  * review and the class overview show it.
  */
object AnswerPreview {
  /** The preview of `answer` to `interaction` (the answer a review reports) with the `history` it comes from: a
    * program as its exercise's overview line shows it, any other answer as its renderer's brief view of the history
    * ([[AnswerView.Factory.overview]], which takes the place of the line's view, editor button included) or else its
    * [[AnswerView]] on a copy ([[AnswerView.content]]); none where the renderer builds no such view. Where the
    * interaction has an editor and the page shows fullscreen elements (`editable`), its button opens the editor on the
    * copy above the page. Programs have their own way because the
    * page's Eva editor writes partial answers into the page's answers; the copy opens in a detached one
    * ([[WorkbookEvaEditor.detached]]).
    */
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F],
      history: InteractionHistory[F], editable: Boolean): Option[Element] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) =>
        Option.unless(exercise.editorConfig.readOnly) {
          val copy = Var[ProgrammingState](program)
          HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, copy.signal, Option.when(editable)(() =>
            TaskEditorShell.detached(fullInfo, WorkbookEvaEditor.detached(fullInfo, copy, HtmlProgrammingExerciseRenderer.config(exercise)))))
        }
      case _ => HtmlRenderFactory.answerViewFactoryOf(interaction).map(factory => factory.overview(fullInfo, interaction, history)
        .getOrElse(div(children <-- AnswerView.content(fullInfo, interaction, factory.answerView(fullInfo, interaction,
          AnswerBinding.copy(interaction, answer)), Option.when(editable)(TaskEditorShell.detached(fullInfo, _))).allElementsSignal)))
    }
}
