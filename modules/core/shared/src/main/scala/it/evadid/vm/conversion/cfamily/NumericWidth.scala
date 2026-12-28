package it.evadid.vm.conversion.cfamily

/** How wide a C-family number may be, as far as the source shows: what decides whether `/` and `%` keep their meaning
  * in the shared tree (whole-number division truncates) and which difference of Python's number model, which never
  * overflows, applies ([[WholeNumberModel]]). Java's and Arduino C's readings each find the widths of their operands.
  */
private[conversion] enum NumericWidth {
  /** An `int` (`short`, `byte`) as declared or written, in its range. */
  case Int32
  /** `int` arithmetic that may overflow (`a + b`, `-n`, a cast to a whole number other than `long`). */
  case Int32Overflowing
  /** A `long`, as declared, cast or written. */
  case Int64
  case Floating, Unknown
}

private[conversion] object NumericWidth {
  /** The overflow a whole division or remainder of operands of `widths` (none decimal or unknown) computes without in
    * the shared tree, beyond that of two `int`s: that of a `long` (`Int64`), else that of `int` arithmetic
    * (`Int32Overflowing`), else none.
    */
  def overflowLeftOut(widths: Seq[NumericWidth]): Option[NumericWidth] =
    if widths.contains(Int64) then Some(Int64) else Option.when(widths.contains(Int32Overflowing))(Int32Overflowing)

  /** The width of arithmetic on operands of `kinds`: decimal if any is, unknown if any is, else a `long`'s, else `int`
    * arithmetic that may overflow.
    */
  def promoted(kinds: Seq[NumericWidth]): NumericWidth =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else if kinds.contains(Int64) then Int64
    else Int32Overflowing
}
