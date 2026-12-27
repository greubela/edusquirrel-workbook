package it.evadid.core.datastructures

/** What a workbook opens with, of a dimension it offers choices in (its human and programming languages, its levels). */
object Offering {
  /** The user's `preference` if offered, else the `default`, else `current` if offered, else `global` if offered, else the
    * first offered; with nothing offered, `current` is kept.
    */
  def opening[A](preference: Option[A], default: Option[A], available: Seq[A], current: A, global: A): A =
    if available.isEmpty then current
    else preference.filter(available.contains).orElse(default).orElse(Seq(current, global).find(available.contains)).getOrElse(available.head)
}
