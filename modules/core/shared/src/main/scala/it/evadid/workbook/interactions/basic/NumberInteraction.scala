package it.evadid.workbook.interactions.basic

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, HintCardScaffolder, WorkbookInteractionScaffolder}
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** A number answer, kept as the text the learner wrote and read in the one way numbers are read
  * ([[it.evadid.core.datastructures.number.ReadNumber]]) in its `mode`, whose step the field's spinner takes. An
  * optional `label` stands before the field. With a `check` of numbers, the learner checks it as often as they like
  * ([[TextAnswerGrader]]); its `hintCards` are the author's hints ([[HintCardScaffolder]]).
  */
case class NumberInteraction(override val elementId: ElementId, mode: NumberMode = NumberMode.Integer, check: Option[TextCheck] = None,
    label: Option[LanguageMapContentId] = None, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[TextInteractionFormat.type] {
  require(check.forall(NumberInteraction.numbersOnly), "A number field accepts numbers only")

  override val associatedFactory = NumberInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
  override val defaultValue: String = ""
  override val gradingElements: Seq[WorkbookInteractionGrader[String, MessengerModel]] = check.map(TextAnswerGrader(_, mode)).toSeq
  override val scaffoldingElements: Seq[WorkbookInteractionScaffolder[String, MessengerModel, AdditionalInfoLlmScaffolding]] =
    Option.when(hintCards.nonEmpty)(HintCardScaffolder(hintCards)).toList
}

object NumberInteraction {
  /** The text `prompt`, shown as `<id>-prompt`, followed by its number answer `elementId` in `mode`, checked by `check`. */
  def question(prompt: LanguageMapContentId, elementId: ElementId, mode: NumberMode, check: TextCheck,
      hintCards: Seq[LanguageMapContentId] = Nil): List[WorkbookElement] =
    List(ContentDisplay.text(ElementId(s"${elementId.text}-prompt"), prompt), NumberInteraction(elementId, mode, Some(check), hintCards = hintCards))

  /** Whether `check` accepts numbers only, as a number field's check must. */
  def numbersOnly(check: TextCheck): Boolean = check.accepted.forall(_.isInstanceOf[AcceptedAnswer.Number])

  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[NumberInteraction] = new WorkbookElementFactory.SimpleWorkbookElementFactory[NumberInteraction] {
    override protected val constructorFieldOrder = List("elementId", "mode", "check", "label", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, element: NumberInteraction): WorkbookElementSerializable = {
      val moded = base.withElementAddedAs("mode", element.mode)
      val checked = element.check.fold(moded)(check => moded.withElementAddedAs("check", check))
      val labeled = element.label.fold(checked)(label => checked.withElementAddedAs("label", label))
      if element.hintCards.isEmpty then labeled else labeled.withElementAddedAs("hintCards", element.hintCards)
    }

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, NumberInteraction] =
      for {
        mode <- element.getOptionalElementAs[NumberMode]("mode", NumberMode.Integer)
        check <- element.getOptionalElementAs[Option[TextCheck]]("check", None)
        label <- element.getOptionalElementAs[Option[LanguageMapContentId]]("label", None)
        hintCards <- element.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
        numbers <- Either.cond(check.forall(numbersOnly), check, SerializedException("A number field accepts numbers only"))
      } yield NumberInteraction(element.elementId, mode, numbers, label, hintCards)
  }
}
