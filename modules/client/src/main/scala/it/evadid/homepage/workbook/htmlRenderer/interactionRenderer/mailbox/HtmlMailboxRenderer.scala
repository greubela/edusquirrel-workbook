package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.mailbox.MailboxEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{MailboxFormat, State}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.mailbox.*

/** A folder summary of the mailbox and the button opening it fullscreen beside the task's hints and checks. */
case object HtmlMailboxRenderer extends AnswerView.Factory[MailboxFormat.type, MailboxInteraction] {
  override def answerView(fullInfo: FullInfo, element: MailboxInteraction, answer: AnswerBinding[State[MailboxFormat.type]]): AnswerView = {
    val state = answer.answer
    // Messages that a failed check found in a wrong folder are marked until the answer changes.
    val misplaced = answer.wrongParts.map(_.flatMap(element.mails.lift).map(_.id)).distinct
    AnswerView.Card(InteractionEditorLabel.MailEditor("Title"), preview(fullInfo, state.signal.map(element.mailbox)),
      () => MailboxEditor(fullInfo, element, state, misplaced))
  }

  private def preview(fullInfo: FullInfo, mailbox: Signal[Mailbox]): Element =
    div(cls := "mail-preview",
      p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.MailEditor("Simulation"))),
      ul(MailFolder.values.toSeq.map(f => li(span(text <-- fullInfo.signals.textSignal(f.label)), " · ",
        span(text <-- mailbox.map(_.mailsIn(f).size.toString))))))
}
