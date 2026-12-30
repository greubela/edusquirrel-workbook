package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.ContentFrame
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, WorkbookEvaEditor}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.ProgrammingExercise

/** Another person's answer as the workbook shows it (`content`), and the editor opened on it where the interaction has
  * one (`editor`), both on a copy of the answer that nothing saves: the submission review and the class overview show
  * them.
  */
final case class AnswerPreview(content: Seq[Element], editor: Option[() => EditorShell])

object AnswerPreview {
  /** The preview of `answer` to `interaction`: a program as its exercise's overview line shows it, any other answer as
    * its renderer's [[AnswerView]] ([[HtmlRenderFactory.answerViewOf]]); none where the renderer shows only the page's
    * answer. Programs have their own way because the page's Eva editor writes partial answers into the page's answers;
    * the copy opens in a detached one ([[WorkbookEvaEditor.detached]]).
    */
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], answer: InteractionFormat.State[F]): Option[AnswerPreview] =
    (interaction, answer) match {
      case (exercise: ProgrammingExercise, program: ProgrammingState) =>
        Option.unless(exercise.editorConfig.readOnly)(AnswerPreview(HtmlProgrammingExerciseRenderer.answerPreview(fullInfo, exercise, Val(program)),
          Some(() => TaskEditorShell.detached(fullInfo,
            WorkbookEvaEditor.detached(fullInfo, Var(program), HtmlProgrammingExerciseRenderer.config(exercise))))))
      case _ => HtmlRenderFactory.answerViewOf(fullInfo, interaction, answer).map {
        case AnswerView.Inline(content, _, editor) =>
          AnswerPreview(Seq(div(children <-- content.allElementsSignal)), editor.map(open => () => TaskEditorShell.detached(fullInfo, open())))
        case AnswerView.Card(headline, preview, editor) =>
          AnswerPreview(Seq(ContentFrame(fullInfo, fullInfo.signals.textSignal(headline), preview)),
            Some(() => TaskEditorShell.detached(fullInfo, editor())))
      }
    }
}
