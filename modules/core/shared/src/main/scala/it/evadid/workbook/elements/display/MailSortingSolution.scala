package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement}
import it.evadid.workbook.authoring.WorkbookStructure
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.mailbox.MailboxInteraction
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** The model solution of the mail-sorting exercise `mailbox` of the same workbook, for teachers: its
  * [[MailboxInteraction.solution]], the answer its grader checks, in words.
  */
final case class MailSortingSolution(override val elementId: ElementId, mailbox: ElementId) extends WorkbookDisplayElement {
  override val associatedFactory = MailSortingSolution.factory

  /** The mailbox this solves in `workbook`, if it holds one by that id. */
  def mailboxIn(workbook: Workbook): Option[MailboxInteraction] =
    WorkbookStructure.find(workbook, mailbox).collect { case (found: MailboxInteraction, _) => found }
}

object MailSortingSolution {
  val factory = new SimpleWorkbookElementFactory[MailSortingSolution]() {
    override protected val constructorFieldOrder = List("elementId", "mailbox")

    override def finishSerialization(base: WorkbookElementSerializable, element: MailSortingSolution): WorkbookElementSerializable =
      base.withElementAddedAs("mailbox", element.mailbox)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, MailSortingSolution] =
      element.getElementAs[ElementId]("mailbox").map(MailSortingSolution(element.elementId, _))
  }
}
