package it.evadid.workbook.interactions.sorting.sortingReasonExercise

import it.evadid.workbook.interactions.sorting.SortingAttempt
import upickle.default.*

case class SortingReasonInteractionState(
    placedFieldIndexByItem: Seq[Option[Int]],
    reasonsByItem: Seq[String],
    reasonConfirmedByItem: Seq[Boolean],
    sessionErrorCount: Int = 0,
    lastSessionErrorCount: Int = 0,

    /** Temporary wrong drop shown in a field before the item returns to the source list. */
    wrongPlacementPreview: Option[(Int, Int)] = None
) extends SortingAttempt[SortingReasonInteractionState] derives ReadWriter {

  override protected def withAttempt(
      placedFieldIndexByItem: Seq[Option[Int]],
      sessionErrorCount: Int,
      lastSessionErrorCount: Int,
      wrongPlacementPreview: Option[(Int, Int)]
  ): SortingReasonInteractionState =
    copy(
      placedFieldIndexByItem = placedFieldIndexByItem,
      sessionErrorCount = sessionErrorCount,
      lastSessionErrorCount = lastSessionErrorCount,
      wrongPlacementPreview = wrongPlacementPreview
    )

  override protected def sanitizedExtras(itemCount: Int): SortingReasonInteractionState =
    copy(
      reasonsByItem = reasonsByItem.take(itemCount).padTo(itemCount, ""),
      reasonConfirmedByItem = reasonConfirmedByItem.take(itemCount).padTo(itemCount, false)
    )

  override protected def resetExtras(itemCount: Int): SortingReasonInteractionState =
    copy(reasonsByItem = List.fill(itemCount)(""), reasonConfirmedByItem = List.fill(itemCount)(false))

  /** An item can only be dropped once its reason is confirmed. */
  override protected def canPlace(itemIndex: Int, itemCount: Int, fieldCount: Int): Boolean =
    isReasonConfirmed(itemIndex, itemCount, fieldCount)

  def isReasonConfirmed(itemIndex: Int, itemCount: Int, fieldCount: Int): Boolean =
    sanitized(itemCount, fieldCount).reasonConfirmedByItem.lift(itemIndex).contains(true)

  def canDragActiveItem(itemCount: Int, fieldCount: Int): Boolean =
    activeItemIndex(itemCount, fieldCount).exists(isReasonConfirmed(_, itemCount, fieldCount))

  def withReasonDraft(itemIndex: Int, reason: String, itemCount: Int, fieldCount: Int): SortingReasonInteractionState = {
    val clean = sanitized(itemCount, fieldCount)
    if itemIndex < 0 || itemIndex >= itemCount then clean
    else clean.copy(reasonsByItem = clean.reasonsByItem.updated(itemIndex, reason))
  }

  def confirmReason(itemIndex: Int, itemCount: Int, fieldCount: Int): SortingReasonInteractionState = {
    val clean = sanitized(itemCount, fieldCount)
    if itemIndex < 0 || itemIndex >= itemCount then clean
    else if clean.reasonsByItem(itemIndex).trim.isEmpty then clean
    else clean.copy(reasonConfirmedByItem = clean.reasonConfirmedByItem.updated(itemIndex, true))
  }
}

object SortingReasonInteractionState {
  def initial(itemCount: Int): SortingReasonInteractionState =
    SortingReasonInteractionState(
      List.fill(itemCount)(None),
      List.fill(itemCount)(""),
      List.fill(itemCount)(false)
    )

}
