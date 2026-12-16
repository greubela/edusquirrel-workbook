package it.evadid.workbook.interactions.sorting

import it.evadid.workbook.interactions.sorting.sortingExercise.AssignmentResult

/** The placement attempt shared by sorting exercises, so one board can render either state.
  * Placement, error counting and the wrong-drop preview live here once; a state adds only its own extra data
  * through `withAttempt`, `sanitizedExtras`, `resetExtras` and `canPlace`. */
trait SortingAttempt[S <: SortingAttempt[S]] {
  self: S =>
  def placedFieldIndexByItem: Seq[Option[Int]]

  def sessionErrorCount: Int

  def lastSessionErrorCount: Int

  /** Temporary wrong drop (item, field) shown before the item returns to the source list. */
  def wrongPlacementPreview: Option[(Int, Int)]

  /** Copies this state with the shared attempt fields replaced. */
  protected def withAttempt(
      placedFieldIndexByItem: Seq[Option[Int]] = placedFieldIndexByItem,
      sessionErrorCount: Int = sessionErrorCount,
      lastSessionErrorCount: Int = lastSessionErrorCount,
      wrongPlacementPreview: Option[(Int, Int)] = wrongPlacementPreview
  ): S

  /** Brings the state's own per-item data to `itemCount` entries. */
  protected def sanitizedExtras(itemCount: Int): S = self

  /** Clears the state's own per-item data for a new attempt. */
  protected def resetExtras(itemCount: Int): S = self

  /** Whether the item may be dropped at all, checked on the sanitized state. */
  protected def canPlace(itemIndex: Int, itemCount: Int, fieldCount: Int): Boolean = true

  def sanitized(itemCount: Int, fieldCount: Int): S =
    sanitizedExtras(itemCount).withAttempt(
      placedFieldIndexByItem = placedFieldIndexByItem.take(itemCount).padTo(itemCount, None)
        .map(_.filter(index => index >= 0 && index < fieldCount)),
      sessionErrorCount = sessionErrorCount.max(0),
      lastSessionErrorCount = lastSessionErrorCount.max(0)
    )

  def activeItemIndex(itemCount: Int, fieldCount: Int): Option[Int] =
    sanitized(itemCount, fieldCount).placedFieldIndexByItem.zipWithIndex.collectFirst {
      case (None, index) => index
    }

  def isComplete(itemCount: Int, fieldCount: Int): Boolean =
    sanitized(itemCount, fieldCount).placedFieldIndexByItem.forall(_.nonEmpty)

  def finalizeAttempt(): S =
    withAttempt(
      lastSessionErrorCount = sessionErrorCount.max(0),
      sessionErrorCount = 0,
      wrongPlacementPreview = None
    )

  def resetAttempt(itemCount: Int): S =
    resetExtras(itemCount).withAttempt(
      placedFieldIndexByItem = List.fill(itemCount)(None),
      sessionErrorCount = 0,
      wrongPlacementPreview = None
    )

  def recordWrongAttempt(): S =
    withAttempt(sessionErrorCount = sessionErrorCount + 1)

  def recordWrongPlacement(itemIndex: Int, fieldIndex: Int): S =
    withAttempt(sessionErrorCount = sessionErrorCount + 1, wrongPlacementPreview = Some((itemIndex, fieldIndex)))

  def clearWrongPlacementPreview(): S =
    withAttempt(wrongPlacementPreview = None)

  def tryAssign(
      itemIndex: Int,
      fieldIndex: Int,
      itemCount: Int,
      fieldCount: Int,
      correctFieldIndex: Int
  ): (S, AssignmentResult) = {
    val clean = sanitized(itemCount, fieldCount)
    val placeable =
      itemIndex >= 0 && itemIndex < itemCount && fieldIndex >= 0 && fieldIndex < fieldCount &&
        clean.canPlace(itemIndex, itemCount, fieldCount) &&
        clean.activeItemIndex(itemCount, fieldCount).contains(itemIndex)
    if placeable && fieldIndex == correctFieldIndex then
      (clean.withAttempt(placedFieldIndexByItem = clean.placedFieldIndexByItem.updated(itemIndex, Some(fieldIndex))), AssignmentResult.Correct)
    else
      (clean, AssignmentResult.Wrong)
  }
}
