package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.state.ProgrammingState

/** Another person's answer as the workbook's overview shows it, where that needs no answer state of the page: the
  * submission review and the class overview show it. Only programs of editable exercises have one so far; other answers
  * are read as text ([[it.evadid.workbook.review.AnswerText]]).
  */
object AnswerPreview {
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F]): Option[Seq[Element]] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) if !exercise.editorConfig.readOnly =>
        Some(HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, Val(program)))
      case _ => None
    }
}
