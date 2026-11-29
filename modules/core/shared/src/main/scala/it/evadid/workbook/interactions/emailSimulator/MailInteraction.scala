package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory

/** Sorting practice; both mail interactions share the editor and [[MailEditorState]]. */
case class MailInteraction(elementId: String, mails: Seq[Mail] = Nil, account: String = MailSimulator.defaultAccount,
                           allowCompose: Boolean = false) extends WorkbookInteractionElement[MailInteractionFormat.type] {
  override val associatedFactory = MailInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue = MailEditorState.initial(mails)
  override def validateState(state: MailEditorState): Unit = state.validate()
  def isPassed(answer: InteractionStateType): Boolean = answer.sortingResult.passed
}

object MailInteraction {
  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[MailInteraction] =
    MailSimulator.factory(false)(MailInteraction.apply)(e => (e.mails, e.account, e.allowCompose))
}
