package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Configuration shared by [[MailInteraction]] and [[MailEditor]]. */
private[emailSimulator] object MailSimulator {
  val defaultAccount = "opa.jürgen@gmail.com"

  def factory[E <: WorkbookElement](defaultCompose: Boolean)(create: (String, Seq[Mail], String, Boolean) => E)
      (fields: E => (Seq[Mail], String, Boolean)): WorkbookElementFactory.SimpleWorkbookElementFactory[E] =
    new WorkbookElementFactory.SimpleWorkbookElementFactory[E] {
      override protected val constructorFieldOrder = List("elementId", "mails", "account", "allowCompose")
      override def finishSerialization(base: WorkbookElementSerializable, element: E): WorkbookElementSerializable = {
        val (mails, account, allowCompose) = fields(element)
        base.withElementAddedAs("mails", mails).withElementAddedAs("account", account).withElementAddedAs("allowCompose", allowCompose)
      }
      override def finishDeserialization(element: WorkbookElementSerializable): E =
        create(element.elementId, element.getOptionalElementAs[Seq[Mail]]("mails", Nil),
          element.getOptionalElementAs[String]("account", defaultAccount),
          element.getOptionalElementAs[Boolean]("allowCompose", defaultCompose))
    }
}
