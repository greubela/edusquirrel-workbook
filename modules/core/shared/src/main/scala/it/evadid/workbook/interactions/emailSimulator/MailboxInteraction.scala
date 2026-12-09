package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.InteractionFormat.MailboxFormat
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** A simulated mailbox of `account`. Messages with an expected folder make it a sorting exercise, graded by
  * [[MailSortingGrader]] and, optionally, [[MailLinkCheckGrader]]; `allowCompose` enables local writing practice.
  * `imageDirectory` is where the messages' local images lie, relative to the workbook resources.
  */
case class MailboxInteraction(elementId: String, mails: Seq[Mail], account: String, allowCompose: Boolean = false,
                              imageDirectory: Option[String] = None) extends WorkbookInteractionElement[MailboxFormat.type] {
  override val associatedFactory = MailboxInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue = MailboxState.initial(mails)
  override def validateState(state: MailboxState): Unit = state.validate()
  override val gradingElements: Seq[WorkbookInteractionGrader[InteractionStateType, GradingInfoType]] =
    if (mails.exists(_.expectedFolder.isDefined)) List(MailSortingGrader(), MailLinkCheckGrader()) else Nil
  /** Indices of the exercise messages lying in a wrong folder; unsorted messages are no mistakes. */
  override def wrongParts(state: MailboxState): Set[Int] = mails.zipWithIndex.collect {
    case (mail, index) if mail.expectedFolder.exists(expected =>
      !Set(expected, MailFolder.INBOX).contains(state.folderOf(mail.id))) => index
  }.toSet
}

object MailboxInteraction {
  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[MailboxInteraction] =
    new WorkbookElementFactory.SimpleWorkbookElementFactory[MailboxInteraction] {
      override protected val constructorFieldOrder = List("elementId", "mails", "account", "allowCompose", "imageDirectory")
      override def finishSerialization(base: WorkbookElementSerializable, element: MailboxInteraction): WorkbookElementSerializable =
        base.withElementAddedAs("mails", element.mails).withElementAddedAs("account", element.account)
          .withElementAddedAs("allowCompose", element.allowCompose).withElementAddedAs("imageDirectory", element.imageDirectory)
      override def finishDeserialization(element: WorkbookElementSerializable): MailboxInteraction =
        MailboxInteraction(element.elementId, element.getElementAs[Seq[Mail]]("mails"), element.getElementAs[String]("account"),
          element.getElementAs[Boolean]("allowCompose"), element.getElementAs[Option[String]]("imageDirectory"))
    }
}
