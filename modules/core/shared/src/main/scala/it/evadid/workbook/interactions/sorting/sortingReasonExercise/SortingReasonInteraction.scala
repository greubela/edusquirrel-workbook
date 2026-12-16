package it.evadid.workbook.interactions.sorting.sortingReasonExercise

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.Serializer
import it.evadid.core.util.io.serializer.{DefaultSerializer}
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.InteractionFormat.SortingReasonInteractionFormat
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement, *}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.matching.MatchingContent
import upickle.default.*

/** Sorts items into fields after the student has given a reason for each. Fields and items hold any matching content. */
case class SortingReasonInteraction(
                                     override val elementId: String,
                                     fields: Seq[MatchingContent],
                                     items: Seq[SortingReasonItem],
                                     openButtonLabel: LanguageMapContentId = InteractionEditorLabel.SortingReasonEditor("Start")
                                   ) extends WorkbookInteractionElement[SortingReasonInteractionFormat.type] {

  override val associatedFactory = SortingReasonInteraction.factory

  override val defaultValue: SortingReasonInteractionState =
    SortingReasonInteractionState.initial(items.size)

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

}

case class SortingReasonItem(
                              content: MatchingContent,
                              correctFieldIndex: Int,
                              wrongFeedback: LanguageMapContentId,
                              reasonPrompt: LanguageMapContentId
                            ) derives ReadWriter

object SortingReasonInteraction  {

   val factory = new SimpleWorkbookElementFactory[SortingReasonInteraction]() {
    override protected val constructorFieldOrder = List("elementId", "fields", "items", "openButtonLabel")
    override def finishSerialization(baseElement: WorkbookElementSerializable, e: SortingReasonInteraction): WorkbookElementSerializable = {
      baseElement
        .withElementsAddedAs[MatchingContent]("fields", e.fields)
        .withElementsAddedAs[SortingReasonItem]("items", e.items)
        .withElementAddedAs[LanguageMapContentId]("openButtonLabel", e.openButtonLabel)
    }

    override def finishDeserialization(f: WorkbookElementSerializable): SortingReasonInteraction = {
      SortingReasonInteraction(
        f.elementId,
        f.getElementsAs[MatchingContent]("fields"),
        f.getElementsAs[SortingReasonItem]("items"),
        f.getElementAs[LanguageMapContentId]("openButtonLabel")
      )

    }
  }
}
