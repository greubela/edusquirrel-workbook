package it.evadid.workbook.interactions.gpt

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.workbook.interactions.gpt.chat.SenderRole.USER
import it.evadid.workbook.interactions.gpt.chat.{ChatParticipant, MessengerModel}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMapContentId, LanguageTexts}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.basic.MessagingInteraction
import it.evadid.workbook.interactions.basic.MessagingInteraction.MessengerModelScaffolding
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

import it.evadid.workbook.control.InteractionController
import java.time.Instant

object GptInteractionElement {

  val factory: WorkbookElementFactory[GptInteractionElement] = new WorkbookElementFactory[GptInteractionElement] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "underlyingTextInteraction", "exerciseText", "scaffoldingHints", "gradingCriteria")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable) = Set(element.getElementAs[WorkbookElementReference]("underlyingTextInteraction").referencedId)

    override def toSerializableElement(e: GptInteractionElement) = {
      toFactoryBase(e).withElementAddedAs[WorkbookElementReference]("underlyingTextInteraction", e.underlyingTextInteraction.asRef)
        .withElementAddedAs("exerciseText", e.exerciseText)
        .withElementsAddedAs[LanguageMapContentId]("scaffoldingHints", e.scaffoldingHints)
        .withElementsAddedAs[LanguageMapContentId]("gradingCriteria", e.gradingCriteria)
    }

    override def fromSerializedElement(f: WorkbookElementSerializable, parsed: Map[ElementId, WorkbookElement]) = {
      GptInteractionElement(f.elementId,
        f.getAndResolveWorkbookElement[WorkbookInteractionElement[TextInteractionFormat.type]]("underlyingTextInteraction", parsed),
        f.getElementAs[LanguageMapContentId]("exerciseText"),
        f.getElementsAs[LanguageMapContentId]("scaffoldingHints"),
        f.getElementsAs[LanguageMapContentId]("gradingCriteria"))
    }
  }

}

case class GptInteractionElement(
    override val elementId: ElementId,
    underlyingTextInteraction: WorkbookInteractionElement[TextInteractionFormat.type],
    exerciseText: LanguageMapContentId,
    scaffoldingHints: Seq[LanguageMapContentId],
    gradingCriteria: Seq[LanguageMapContentId]
) extends WorkbookDisplayElement {
  override val associatedFactory = GptInteractionElement.factory

  private val allContentIds: Set[LanguageMapContentId] = scaffoldingHints.toSet ++ gradingCriteria.toSet ++ List(exerciseText)
  private val scaffoldingInteraction: MessagingInteraction = MessagingInteraction(ElementId(elementId.text + "_scaffoldingMessenger"))
  lazy val scaffoldingInteractionOp: Option[MessagingInteraction] = if (scaffoldingHints.nonEmpty) Some(scaffoldingInteraction) else None
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = scaffoldingInteractionOp.toList

  //  lazy val serialized: SerializedGptInteractionElement = SerializedGptInteractionElement.fromElement(this)

  /** Starts the hint chat from the task and current answer in `texts`, unless it already has messages; whether the
    * assistant should answer the chat now ([[ScaffoldingChat.awaitsReply]]).
    */
  def initScaffoldingIfEmpty(answers: InteractionController, curUser: ChatParticipant, texts: LanguageTexts): Boolean = {
    val chat = answers.currentValue(scaffoldingInteraction).messengerModel
    if (chat.orderedMessages.nonEmpty) ScaffoldingChat.awaitsReply(chat)
    else initScaffoldingIfEmpty(answers, curUser, allContentIds.toSeq.flatMap(id => texts.contentOption(id).map(id -> _.asString)).toMap, texts.human)
  }

  def initScaffoldingIfEmpty(answers: InteractionController, curUser: ChatParticipant, resolvedIds: Map[LanguageMapContentId, String], resolvedLanguage: HumanLanguage): Boolean =
    if (answers.currentValue(scaffoldingInteraction).messengerModel.orderedMessages.nonEmpty) false else {
      val exText: String = resolvedIds.getOrElse(exerciseText, "[unresolved: " + exerciseText.fullId + "]")
      val scaffHints: Seq[String] = scaffoldingHints.map(id => resolvedIds.getOrElse(id, s"[unresolved: $id]"))
      val curInput: String = answers.currentValue(underlyingTextInteraction)
      val msg: MessengerModel = MessengerModel.getScaffoldingInitMessage(curUser, exText, curInput, scaffHints, resolvedLanguage)
      val msgSc: MessengerModelScaffolding = MessengerModelScaffolding(msg)
      answers.setStateFromUserInteraction(scaffoldingInteraction, msgSc, MAJOR, Instant.now())
      msg.messages.exists(_.author.role == USER)
    }

}

