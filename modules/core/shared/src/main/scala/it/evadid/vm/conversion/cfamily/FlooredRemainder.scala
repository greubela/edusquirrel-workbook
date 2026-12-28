package it.evadid.vm.conversion.cfamily

/** Python's remainder, whose sign follows the divisor, as Java and Arduino C write it: their `%` (whose sign follows the
  * dividend) shifted by the divisor. Java's reader reads it back as Python's remainder (`JavaToNeutral`).
  */
private[conversion] object FlooredRemainder {
  def written(dividend: String, divisor: String): String = s"(($dividend % $divisor) + $divisor) % $divisor"
}
