package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement}
import it.evadid.workbook.interactions.mailbox.{Mail, MailFolder}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** The model solution of a mail-sorting exercise ([[it.evadid.workbook.interactions.mailbox.MailboxInteraction]] of
  * `mails`), for teachers: each folder a mail is expected in, with the subjects of the mails expected there. It is the
  * mails' `expectedFolder`, the answer the mailbox's grader checks, in words.
  */
final case class MailSortingSolution(override val elementId: ElementId, mails: Seq[Mail]) extends WorkbookDisplayElement {
  override val associatedFactory = MailSortingSolution.factory

  /** The folders mails are expected in, in the mailbox's order, each with its mails in their order. */
  def byFolder: Seq[(MailFolder, Seq[Mail])] =
    MailFolder.values.toSeq.map(folder => folder -> mails.filter(_.expectedFolder.contains(folder))).filter(_._2.nonEmpty)
}

object MailSortingSolution {
  val factory = new SimpleWorkbookElementFactory[MailSortingSolution]() {
    override protected val constructorFieldOrder = List("elementId", "mails")

    override def finishSerialization(base: WorkbookElementSerializable, element: MailSortingSolution): WorkbookElementSerializable =
      base.withElementAddedAs("mails", element.mails)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, MailSortingSolution] =
      element.getElementAs[Seq[Mail]]("mails").map(MailSortingSolution(element.elementId, _))
  }
}
