package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory

/** Local writing practice; both mail interactions share the editor and [[MailEditorState]]. */
case class MailEditor(elementId: String, mails: Seq[Mail] = Nil, account: String = MailSimulator.defaultAccount,
                      allowCompose: Boolean = true) extends WorkbookInteractionElement[MailEditorFormat.type] {
  override val associatedFactory = MailEditor.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue = MailEditorState.initial(mails)
  override def validateState(state: MailEditorState): Unit = state.validate()
  def isPassed(answer: InteractionStateType): Boolean = answer.sortingResult.passed
}

object MailEditor {
  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[MailEditor] =
    MailSimulator.factory(true)(MailEditor.apply)(e => (e.mails, e.account, e.allowCompose))
}
