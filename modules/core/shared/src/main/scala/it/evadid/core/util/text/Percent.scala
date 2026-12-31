package it.evadid.core.util.text

/** Shares as whole percent. */
object Percent {
  /** `part` of `total` in whole percent, rounded down, so that anything incomplete never shows 100; 0 for a total of 0. */
  def roundedDown(part: Int, total: Int): Int = if total == 0 then 0 else (part * 100L / total).toInt
}
