package it.evadid.vm.conversion.cfamily

import it.evadid.vm.conversion.layer.BehaviorDifference

/** Where a C-family language's whole numbers compute otherwise in the shared tree, which follows Python's number model:
  * its whole numbers never overflow, and a whole division is the truncated true quotient. The reading reports the
  * difference ([[BehaviorDifference]]) rather than refusing the source; a division or remainder whose operands may be
  * decimals the source does not show stays unsupported. Java's and Arduino C's `int` are both 32 bits (decision C5), so
  * the differences are the same, each named in its language's words.
  *
  * @param intQuotientOverflow silent: a whole division of two `int`s neither of which is a constant that rules out an
  *                            overflow (`n / d`) differs only for the smallest `int` divided by -1.
  * @param intWithoutOverflow  silent: a whole division or remainder of `int` arithmetic that may overflow
  *                            (`(a + b) / 2`, `-n % 3`) computes without the overflow; it differs only where the `int`
  *                            overflows.
  * @param longWithoutOverflow shown: a whole division or remainder of `long`s computes without overflow, as Python's
  *                            whole numbers do, and through decimals, which hold whole numbers exactly only up to 2^53.
  */
private[conversion] abstract class WholeNumberModel(val intQuotientOverflow: BehaviorDifference,
    val intWithoutOverflow: BehaviorDifference, val longWithoutOverflow: BehaviorDifference) {

  /** Every difference the reading may report, in this order. */
  val differences: Vector[BehaviorDifference] = Vector(intQuotientOverflow, intWithoutOverflow, longWithoutOverflow)

  /** The difference a whole division or remainder of operands of `widths` (none of them decimal or unknown) has, beyond
    * that of two `int`s ([[intQuotientOverflow]], which only the division has): that of `long`s, else that of `int`
    * arithmetic that may overflow, else none.
    */
  def wholeNumbers(widths: Seq[NumericWidth]): Option[BehaviorDifference] =
    NumericWidth.overflowLeftOut(widths).map(width => if width == NumericWidth.Int64 then longWithoutOverflow else intWithoutOverflow)
}
