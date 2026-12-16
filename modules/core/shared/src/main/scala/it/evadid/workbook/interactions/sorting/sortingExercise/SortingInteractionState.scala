package it.evadid.workbook.interactions.sorting.sortingExercise

import it.evadid.workbook.interactions.sorting.SortingAttempt
import upickle.default.*
import upickle.implicits.key

enum AssignmentResult derives upickle.default.ReadWriter {
  @key("Correct")
  case Correct
  @key("Wrong")
  case Wrong
}

/** None = unassigned; Some(fieldIndex) = correctly placed and locked in that field. */
case class SortingInteractionState(
    placedFieldIndexByItem: Seq[Option[Int]],
    sessionErrorCount: Int = 0,
    lastSessionErrorCount: Int = 0,

    /** Temporary wrong drop shown in a field before the item returns to the source list. */
    wrongPlacementPreview: Option[(Int, Int)] = None
) extends SortingAttempt[SortingInteractionState] derives ReadWriter {

  override protected def withAttempt(
      placedFieldIndexByItem: Seq[Option[Int]],
      sessionErrorCount: Int,
      lastSessionErrorCount: Int,
      wrongPlacementPreview: Option[(Int, Int)]
  ): SortingInteractionState =
    copy(placedFieldIndexByItem, sessionErrorCount, lastSessionErrorCount, wrongPlacementPreview)
}

object SortingInteractionState {
  def initial(itemCount: Int): SortingInteractionState =
    SortingInteractionState(List.fill(itemCount)(None))
}
