package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.mailbox.{MailboxEditor, MailboxLists}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{MailboxFormat, State}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.mailbox.*

/** The mailbox small ([[MailboxLists.preview]]); a click on its messages or the button opens it fullscreen beside the
  * task's hints and checks. Both show the folder the learner chose last.
  */
case object HtmlMailboxRenderer extends AnswerView.Factory[MailboxFormat.type, MailboxInteraction] {
  override def answerView(fullInfo: FullInfo, element: MailboxInteraction, answer: AnswerBinding[State[MailboxFormat.type]]): AnswerView = {
    val state = answer.answer
    // Messages that a failed check found in a wrong folder are marked until the answer changes.
    val misplaced = answer.wrongParts.map(_.flatMap(element.mails.lift).map(_.id)).distinct
    val chosenFolder = Var(Option.empty[MailFolder])
    AnswerView.Card(InteractionEditorLabel.MailEditor("Title"),
      AnswerView.Preview.Operated(MailboxLists.preview(fullInfo, state.signal.map(element.mailbox), chosenFolder, misplaced, _)),
      () => MailboxEditor(fullInfo, element, state, misplaced, chosenFolder))
  }
}
