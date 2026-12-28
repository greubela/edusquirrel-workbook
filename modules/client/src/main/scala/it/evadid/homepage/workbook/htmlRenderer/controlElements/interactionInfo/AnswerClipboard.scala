package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ConfirmingButton, UiIcon}
import it.evadid.homepage.webElements.basic.ConfirmingButton.Outcome
import it.evadid.workbook.abstractions.InteractionFormat.CopiedAnswer
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

/** The History row's clipboard: copy the current answer, in the envelope naming its format and task
  * ([[InteractionFormat.Codecs.answerText]]), and paste one back as a MAJOR answer. A paste of another task's answer in
  * the same format asks for a second click; other text is refused. Both confirm on their button
  * ([[ConfirmingButton]]).
  */
private[interactionInfo] object AnswerClipboard {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F]): Seq[Element] = {
    def text(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)
    val codecs = InteractionFormat.codecsFor(interaction.interactionFormat)
    val copy = ConfirmingButton.copying(UiIcon.Copy, () => {
        fullInfo.interactions.requestCommit(interaction)
        codecs.answerText(fullInfo.interactions.currentValue(interaction), interaction.elementId)
      }, ConfirmingButton.Labels(text(WorkbookLabel.InteractionRow("CopyTooltip")), text(WorkbookLabel.Clipboard("Copied")),
        text(WorkbookLabel.Clipboard("CopyFailed"))),
      cls := "interaction-drawer__link", span(child.text <-- text(WorkbookLabel.InteractionRow("Copy"))))

    // The exercise may reject an answer of its format (another task's); then nothing changes.
    def pasted(state: InteractionFormat.State[F]): Outcome =
      Try(fullInfo.interactions.setStateFromUserInteraction(interaction, state, UpdateImportance.MAJOR))
        .fold(_ => Outcome.Failed(text(WorkbookLabel.InteractionRow("PasteRejected"))), _ => Outcome.Done(text(WorkbookLabel.InteractionRow("Pasted"))))

    def paste(): Future[Outcome] =
      Try(dom.window.navigator.clipboard.readText().toFuture).fold(Future.failed, identity).map { copied =>
        codecs.readAnswer(copied, interaction.elementId) match {
          case CopiedAnswer.ThisTask(state) => pasted(state)
          case CopiedAnswer.OtherTask(state) => Outcome.Asking(text(WorkbookLabel.InteractionRow("PasteOtherTask")), () => pasted(state))
          case CopiedAnswer.Unreadable => Outcome.Failed(text(WorkbookLabel.InteractionRow("PasteNone")))
        }
      }.recover(_ => Outcome.Failed(text(WorkbookLabel.InteractionRow("PasteFailed"))))

    Seq(copy, ConfirmingButton(UiIcon.Paste, text(WorkbookLabel.InteractionRow("PasteTooltip")), () => paste(),
      cls := "interaction-drawer__link", span(child.text <-- text(WorkbookLabel.InteractionRow("Paste")))))
  }
}
