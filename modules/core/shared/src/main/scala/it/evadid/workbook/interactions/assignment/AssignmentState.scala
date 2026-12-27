package it.evadid.workbook.interactions.assignment

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.GdpDeployedData
import upickle.default.*

import scala.util.Try

/** An answer of an [[AssignmentInteraction]]: the category of each item (`None` while unassigned) and, where its flow
  * asks for them, the reason given for each item (empty while none). It holds only what the learner chose: no
  * attempts, no verdicts.
  */
case class AssignmentState(categoryByItem: Seq[Option[Int]], reasons: Seq[String] = Nil) {

  /** The answer for `itemCount` items and `categoryCount` categories, with reasons when `withReasons`: missing entries
    * are unassigned or empty, unknown categories unassigned and surplus entries dropped.
    */
  def sanitized(itemCount: Int, categoryCount: Int, withReasons: Boolean): AssignmentState =
    AssignmentState(categoryByItem.take(itemCount).padTo(itemCount, None).map(_.filter((0 until categoryCount).contains)),
      if withReasons then reasons.take(itemCount).padTo(itemCount, "") else Nil)
}

object AssignmentState {
  def empty(itemCount: Int, withReasons: Boolean): AssignmentState =
    AssignmentState(Seq.fill(itemCount)(None), if withReasons then Seq.fill(itemCount)("") else Nil)

  private val current: ReadWriter[AssignmentState] = macroRW

  /** The answers the version deployed for the GdP course wrote are read after the current reader failed
    * ([[GdpDeployedData.assignmentState]]).
    */
  given ReadWriter[AssignmentState] = readwriter[ujson.Value].bimap[AssignmentState](
    state => writeJs(state)(using current),
    json => Try(JsonText.read[AssignmentState](json)(using current))
      .fold(failure => GdpDeployedData.assignmentState(json).getOrElse(throw failure), identity))
}
