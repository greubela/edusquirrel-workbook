package it.evadid.workbook.abstractions.grading

import it.evadid.facades.Algebrite

/** Exact calculation with number expressions, by Algebrite once the browser has loaded it. */
object SymbolicMath {
  /** `expression` as simple as Algebrite writes it, if it is loaded. Brackets are not multiplied out, which would take
    * minutes for a high power of a sum. */
  def simplify(expression: String): Option[String] = Algebrite.ifLoaded.map(_.run(s"autoexpand=0\n$expression"))
}
