package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{CopyButton, UiIcon}
import it.evadid.workbook.abstractions.InteractionFormat.CopiedAnswer
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success, Try}

/** The History row's clipboard: copy the current answer, in the envelope naming its format and task
  * ([[InteractionFormat.Codecs.answerText]]), and paste one back as a MAJOR answer. A paste of another task's answer in
  * the same format asks for a second click within [[confirmationMillis]]; other text is refused. Both confirm on their
  * button, as every [[CopyButton]] does.
  */
private[interactionInfo] object AnswerClipboard {
  private enum Paste[+S] {
    case Ready
    case Pasted
    case Confirm(state: S)
    case Refused(reason: LanguageMapContentId)
  }

  /** How long a paste of another task's answer waits for the second click. */
  val confirmationMillis = 4000

  def apply[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F]): Seq[Element] = {
    def text(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)
    val codecs = InteractionFormat.codecsFor(interaction.interactionFormat)
    val copy = CopyButton(UiIcon.Copy, () => {
        fullInfo.interactions.requestCommit(interaction)
        codecs.answerText(fullInfo.interactions.currentValue(interaction), interaction.elementId)
      }, CopyButton.Labels(text(WorkbookLabel.InteractionRow("CopyTooltip")), text(WorkbookLabel.InteractionRow("Copied")),
        text(WorkbookLabel.InteractionRow("CopyFailed"))),
      cls := "interaction-drawer__link", span(child.text <-- text(WorkbookLabel.InteractionRow("Copy"))))
    Seq(copy, paste(fullInfo, interaction, codecs, text))
  }

  private def paste[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F],
      codecs: InteractionFormat.Codecs[F], text: LanguageMapContentId => Signal[String]): Element = {
    val shown = Var[Paste[InteractionFormat.State[F]]](Paste.Ready)

    // The exercise may reject an answer of its format (another task's); then nothing changes.
    def pasted(state: InteractionFormat.State[F]): Paste[InteractionFormat.State[F]] =
      Try(fullInfo.interactions.setStateFromUserInteraction(interaction, state, UpdateImportance.MAJOR))
        .fold(_ => Paste.Refused(WorkbookLabel.InteractionRow("PasteRejected")), _ => Paste.Pasted)

    def read(): Unit =
      Try(dom.window.navigator.clipboard.readText().toFuture).fold(
        _ => shown.set(Paste.Refused(WorkbookLabel.InteractionRow("PasteFailed"))),
        _.onComplete {
          case Success(copied) => shown.set(codecs.readAnswer(copied, interaction.elementId) match {
            case CopiedAnswer.ThisTask(state) => pasted(state)
            case CopiedAnswer.OtherTask(state) => Paste.Confirm(state)
            case CopiedAnswer.Unreadable => Paste.Refused(WorkbookLabel.InteractionRow("PasteNone"))
          })
          case Failure(_) => shown.set(Paste.Refused(WorkbookLabel.InteractionRow("PasteFailed")))
        })

    val tooltip = shown.signal.flatMapSwitch {
      case Paste.Ready => text(WorkbookLabel.InteractionRow("PasteTooltip"))
      case Paste.Pasted => text(WorkbookLabel.InteractionRow("Pasted"))
      case Paste.Confirm(_) => text(WorkbookLabel.InteractionRow("PasteOtherTask"))
      case Paste.Refused(reason) => text(reason)
    }
    button(typ := "button", cls := "copy-button interaction-drawer__link",
      cls("copy-button--copied") <-- shown.signal.map(_ == Paste.Pasted),
      cls("copy-button--confirm") <-- shown.signal.map { case Paste.Confirm(_) => true; case _ => false },
      cls("copy-button--failed") <-- shown.signal.map { case Paste.Refused(_) => true; case _ => false },
      title <-- tooltip, aria.label <-- tooltip,
      child <-- shown.signal.map {
        case Paste.Ready => UiIcon.Paste.element
        case Paste.Pasted => UiIcon.Copied.element
        case Paste.Confirm(_) | Paste.Refused(_) => UiIcon.Warning.element
      },
      span(child.text <-- text(WorkbookLabel.InteractionRow("Paste"))),
      onClick --> (_ => shown.now() match {
        case Paste.Confirm(state) => shown.set(pasted(state))
        case _ => read()
      }),
      shown.signal.changes.flatMapSwitch {
        case Paste.Ready => EventStream.empty
        case Paste.Confirm(_) => EventStream.delay(confirmationMillis)
        case _ => EventStream.delay(CopyButton.confirmationMillis)
      } --> (_ => shown.set(Paste.Ready)))
  }
}
