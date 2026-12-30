package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import upickle.default.ReadWriter
import upickle.implicits.key

/** How a recreate-shape test compares a drawing with its target ([[TurtleGradingLogic.assess]]): how lines are matched,
  * and whether colors count. With `colors`, a target line must be drawn in the color its program set before it
  * ([[TurtleGradingLogic.colorMatches]]); lines drawn before any color call may have any color.
  */
final case class ShapeComparison(matching: LineMatching = LineMatching.Exact(), colors: Boolean = false) derives ReadWriter

enum LineMatching derives ReadWriter {
  /** Each target piece is matched by a drawn piece, however the lines are split ([[TurtleGradingLogic.compareLines]]).
    * `travel`: pen-up travel is compared like drawn lines. `repeats`: a piece drawn again over a matched one is an error
    * (drawn twice); otherwise it matches again. `tolerance` (absolute): the distance within which two points count as one.
    */
  @key("Exact") case Exact(travel: Boolean = false, repeats: Boolean = false, tolerance: Double = LineMatching.exactTolerance)

  /** Each target line is covered by drawn lines within `tolerance` (absolute), however and how often it is drawn;
    * pen-up travel is not compared.
    */
  @key("Covered") case Covered(tolerance: Double = LineMatching.coverageTolerance)

  /** Whether the tolerance is a distance this matching can compare with: [[Covered]] samples lines at half of it, so
    * it must be positive; [[Exact]] may also join only identical points.
    */
  def toleranceUsable: Boolean = this match {
    case Exact(_, _, tolerance) => tolerance.isFinite && tolerance >= 0
    case Covered(tolerance) => tolerance.isFinite && tolerance > 0
  }

  /** Whether pen-up travel is compared. */
  def comparesTravel: Boolean = this match {
    case Exact(travel, _, _) => travel
    case Covered(_) => false
  }
}

object LineMatching {
  /** The usual distance within which [[Covered]] counts a target line as covered. */
  val coverageTolerance = 0.25

  /** The usual distance within which [[Exact]] counts two points as one. */
  val exactTolerance = 1e-7
}
