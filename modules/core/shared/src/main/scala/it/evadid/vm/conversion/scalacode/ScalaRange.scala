package it.evadid.vm.conversion.scalacode

/** A range a `for` counts through, `start to end by step` or `start until end`, as [[NormalizeScala]] leaves it: `end`
  * is counted too (`inclusive`) or not.
  */
private[scalacode] final case class ScalaRange[P](start: ScalaExpression[P], end: ScalaExpression[P], inclusive: Boolean, step: Option[ScalaExpression[P]])

private[scalacode] object ScalaRange {
  /** The methods between a range's values, which the writer writes so too. */
  val words: Set[String] = Set("to", "until", "by")

  def of[P](value: ScalaExpression[P]): Option[ScalaRange[P]] = value match {
    case ScalaParenthesized(_, inner) => of(inner)
    case ScalaCall(_, Some(range), "by", _, Vector(step), _) => of(range).filter(_.step.isEmpty).map(_.copy(step = Some(step)))
    case ScalaCall(_, Some(start), name@("to" | "until"), _, Vector(end), _) => Some(ScalaRange(start, end, name == "to", None))
    case _ => None
  }
}
