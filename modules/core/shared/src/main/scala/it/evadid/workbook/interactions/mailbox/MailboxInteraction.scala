package it.evadid.workbook.interactions.mailbox

import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** A simulated mailbox of `account`. Messages with an expected folder make it a sorting exercise, graded by
  * [[MailSortingGrader]] and, optionally, [[MailLinkCheckGrader]]; `allowCompose` enables local writing practice.
  * `imageDirectory` is where the messages' local images lie, relative to the workbook resources.
  */
case class MailboxInteraction(elementId: ElementId, mails: Seq[Mail], account: String, allowCompose: Boolean = false,
    imageDirectory: Option[String] = None) extends WorkbookInteractionElement[MailboxFormat.type] {
  Mailbox.validateMails(mails)

  /** The language-map texts of its mails. */
  override def shownContents: Seq[WorkbookContent] = mails.flatMap(mail => Seq(mail.senderName, mail.subject, mail.body))
    .collect { case MailText.Entry(id) => WorkbookContent(id) }

  override val associatedFactory = MailboxInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue = MailboxState.initial(mails)

  /** The mailbox as `state` leaves it. */
  def mailbox(state: MailboxState): Mailbox = Mailbox(mails, state)

  override def validateState(state: MailboxState): Unit = mailbox(state).validate()

  override val gradingElements: Seq[WorkbookInteractionGrader[InteractionStateType, GradingInfoType]] =
    Some(mails.filter(_.expectedFolder.isDefined)).filter(_.nonEmpty).toSeq.flatMap(sorted => Seq(MailSortingGrader(sorted), MailLinkCheckGrader()))

  /** The answer of the sorting exercise: each folder mails are expected in, in the mailbox's order, with the mails
    * expected there in their order.
    */
  def solution: Seq[(MailFolder, Seq[Mail])] =
    MailFolder.values.toSeq.map(folder => folder -> mails.filter(_.expectedFolder.contains(folder))).filter(_._2.nonEmpty)

  /** Indices of the exercise messages lying in a wrong folder; unsorted messages are no mistakes. */
  override def wrongParts(state: MailboxState): Set[Int] = {
    val folderOf = mailbox(state).folderOf
    mails.zipWithIndex.collect {
      case (mail, index) if mail.expectedFolder.exists(expected => !Set(expected, MailFolder.INBOX).contains(folderOf(mail.id))) => index
    }.toSet
  }
}

object MailboxInteraction {
  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[MailboxInteraction] =
    new WorkbookElementFactory.SimpleWorkbookElementFactory[MailboxInteraction] {
      override protected val constructorFieldOrder = List("elementId", "mails", "account", "allowCompose", "imageDirectory")

      override def finishSerialization(base: WorkbookElementSerializable, element: MailboxInteraction): WorkbookElementSerializable =
        base.withElementAddedAs("mails", element.mails).withElementAddedAs("account", element.account)
          .withElementAddedAs("allowCompose", element.allowCompose).withElementAddedAs("imageDirectory", element.imageDirectory)

      override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, MailboxInteraction] =
        for {
          mails <- element.getElementAs[Seq[Mail]]("mails")
          account <- element.getElementAs[String]("account")
          allowCompose <- element.getElementAs[Boolean]("allowCompose")
          imageDirectory <- element.getElementAs[Option[String]]("imageDirectory")
        } yield MailboxInteraction(element.elementId, mails, account, allowCompose, imageDirectory)
    }
}
