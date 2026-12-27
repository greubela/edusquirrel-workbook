package it.evadid.workbook.interactions.basic

import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.basic.MessagingInteraction.*
import it.evadid.workbook.serialization.WorkbookElementFactory.NoContentElementFactory
import it.evadid.workbook.abstractions.InteractionFormat.MessagingInteractionFormat
import upickle.ReadWriter

case class MessagingInteraction(override val elementId: ElementId) extends WorkbookInteractionElement[MessagingInteractionFormat.type] {

  override val associatedFactory: NoContentElementFactory[MessagingInteraction] = MessagingInteraction.factory

  lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

  override val defaultValue: MessengerModelScaffolding = MessengerModelScaffolding(MessengerModel.empty)

}

object MessagingInteraction {

  val factory: NoContentElementFactory[MessagingInteraction] = new NoContentElementFactory[MessagingInteraction]() {

    override def callConstructor(elementId: ElementId): MessagingInteraction = MessagingInteraction(elementId)
  }

  case class MessengerModelScaffolding(messengerModel: MessengerModel) derives ReadWriter {

  }
}
