package it.evadid.workbook.interactions.text

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.UnicodeComparisonInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

case class UnicodeComparisonAnswer(first: String = "", second: String = "") derives ReadWriter {
  require(first.length <= UnicodeComparisonInteraction.maxTextLength && second.length <= UnicodeComparisonInteraction.maxTextLength)
}

/** Exploration, not a domain-trust verdict or an IDNA/URL parser. */
case class UnicodeComparisonInteraction(elementId: ElementId, title: LanguageMapContentId,
    initial: UnicodeComparisonAnswer = UnicodeComparisonAnswer()) extends WorkbookInteractionElement[UnicodeComparisonInteractionFormat.type] {

  override lazy val childrenOfThisElement = Nil
  override val defaultValue = initial

  override val associatedFactory = UnicodeComparisonInteraction.factory

}

object UnicodeComparisonInteraction {

  val maxTextLength = 256
  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[UnicodeComparisonInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: UnicodeComparisonInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, UnicodeComparisonInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        initial <- e.getElementAs[UnicodeComparisonAnswer]("initial")
      } yield UnicodeComparisonInteraction(e.elementId, title, initial)
  }
}
