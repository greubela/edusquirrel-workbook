package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement}
import it.evadid.workbook.interactions.mailbox.Mail
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** One `mail` of `account`'s mailbox, shown read-only as the mail simulator shows it
  * ([[it.evadid.workbook.interactions.mailbox.MailboxInteraction]]): pointing at a link shows its target, following it
  * is only simulated. It has no answer. `imageDirectory` is where the mail's local images lie, relative to the workbook
  * resources.
  */
final case class MailPreview(override val elementId: ElementId, mail: Mail, account: String,
    imageDirectory: Option[String] = None) extends WorkbookDisplayElement {
  override val associatedFactory = MailPreview.factory
}

object MailPreview {
  val factory = new SimpleWorkbookElementFactory[MailPreview]() {
    override protected val constructorFieldOrder = List("elementId", "mail", "account", "imageDirectory")

    override def finishSerialization(base: WorkbookElementSerializable, element: MailPreview): WorkbookElementSerializable =
      base.withElementAddedAs("mail", element.mail).withElementAddedAs("account", element.account)
        .withElementAddedAs("imageDirectory", element.imageDirectory)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, MailPreview] =
      for {
        mail <- element.getElementAs[Mail]("mail")
        account <- element.getElementAs[String]("account")
        imageDirectory <- element.getElementAs[Option[String]]("imageDirectory")
      } yield MailPreview(element.elementId, mail, account, imageDirectory)
  }
}
