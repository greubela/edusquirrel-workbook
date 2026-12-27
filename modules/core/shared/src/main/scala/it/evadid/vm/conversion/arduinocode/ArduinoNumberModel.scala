package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.javacode.NumericWidth
import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where Arduino C's whole numbers compute otherwise in the shared tree, which follows Python's number model: its
  * whole numbers never overflow, and a whole division is the truncated true quotient. Arduino C's `int` is 32 bits, as
  * Java's (decision C5), so the differences are those of Java's reading
  * ([[it.evadid.vm.conversion.javacode.JavaNumberModel]]), reported in Arduino C's words.
  */
private[conversion] object ArduinoNumberModel {
  /** Silent: a whole division of two `int`s neither of which is a constant that rules out an overflow (`n / d`). */
  val intQuotientOverflow: BehaviorDifference = BehaviorDifference("arduino-int-division-overflow", silent = true)

  /** Silent: a whole division or remainder of `int` arithmetic that may overflow (`(a + b) / 2`) computes without it. */
  val intWithoutOverflow: BehaviorDifference = BehaviorDifference("arduino-int-without-overflow", silent = true)

  /** Shown: a whole division or remainder of `long`s computes without overflow, through decimals exact up to 2^53. */
  val longWithoutOverflow: BehaviorDifference = BehaviorDifference("arduino-long-as-python-number", silent = false)

  /** Every difference Arduino C's reading may report, in this order. */
  val differences: Vector[BehaviorDifference] = Vector(intQuotientOverflow, intWithoutOverflow, longWithoutOverflow)

  /** The difference a whole division or remainder of operands of `widths` (none decimal or unknown) has, beyond that
    * of two `int`s.
    */
  def wholeNumbers(widths: Seq[NumericWidth]): Option[BehaviorDifference] =
    NumericWidth.overflowLeftOut(widths).map(width => if width == NumericWidth.Int64 then longWithoutOverflow else intWithoutOverflow)
}
