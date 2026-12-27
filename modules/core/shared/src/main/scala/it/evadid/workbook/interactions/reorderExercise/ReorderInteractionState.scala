package it.evadid.workbook.interactions.reorderExercise

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.GdpDeployedData
import upickle.default.*

import scala.util.{Random, Try}

/** A learner's order of a [[ReorderInteraction]]'s items: the item indices from top to bottom. The items and their
  * correct order are the element's, so the answer holds only what the learner chose.
  */
case class ReorderInteractionState(order: Seq[Int]) {

  /** The order of `count` items, or the listed order when the saved one is no permutation of them. */
  def sanitized(count: Int): Seq[Int] =
    if order.length == count && order.toSet == (0 until count).toSet then order else 0 until count

  /** The order after dropping `item` at the insertion point `insertIndex` (as the drag gesture shows: before the item
    * that was there), clamped to the list; unchanged for an unknown item.
    */
  def moved(item: Int, insertIndex: Int, count: Int): ReorderInteractionState = {
    val current = sanitized(count)
    val from = current.indexOf(item)
    if from < 0 then this
    else {
      val rest = current.filterNot(_ == item)
      val (front, back) = rest.splitAt((if insertIndex > from then insertIndex - 1 else insertIndex).max(0).min(rest.length))
      ReorderInteractionState(front ++ Seq(item) ++ back)
    }
  }
}

object ReorderInteractionState {
  private val current: ReadWriter[ReorderInteractionState] = macroRW

  /** The answers the version deployed for the GdP course wrote are read after the current reader failed
    * ([[GdpDeployedData.reorderState]]).
    */
  given ReadWriter[ReorderInteractionState] = readwriter[ujson.Value].bimap[ReorderInteractionState](
    state => writeJs(state)(using current),
    json => Try(JsonText.read[ReorderInteractionState](json)(using current))
      .fold(failure => GdpDeployedData.reorderState(json).getOrElse(throw failure), identity))

  /** `count` items shuffled by `seed`, the same permutation every time. */
  def shuffled(count: Int, seed: Long): ReorderInteractionState = ReorderInteractionState(Random(seed).shuffle((0 until count).toList))
}
