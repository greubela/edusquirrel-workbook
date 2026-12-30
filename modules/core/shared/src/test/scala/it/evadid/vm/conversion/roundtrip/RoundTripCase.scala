package it.evadid.vm.conversion.roundtrip

/** A short program of the round-trip corpus and what reading it must give.
  *
  * `Supported` programs read without placeholders and without unknown dependencies. `Unsupported` programs keep each
  * listed fragment as a [[it.evadid.vm.code.errors.BeExpressionUnsupported]] part (its source contains the fragment), the
  * rest converting; `Unparsable` programs keep each fragment as a
  * [[it.evadid.vm.code.errors.BeExpressionUnparsable]] part. `external` says whether the real language runs the source as
  * it is (false for programs that rely on the shared helpers, such as Python's `index_of`, draw with the turtle or read input).
  */
final case class RoundTripCase(name: String, source: String, expected: RoundTripCase.Expected, external: Boolean = true, normalizedThroughJava: Option[String] = None)

object RoundTripCase {
  enum Expected {
    case Supported
    case Unsupported(fragments: Seq[String])
    case Unparsable(fragments: Seq[String])
  }

  def supported(name: String, source: String): RoundTripCase = RoundTripCase(name, source, Expected.Supported)

  /** A supported program that only runs with the shared helpers or the turtle, not as plain source. */
  def supportedInternal(name: String, source: String): RoundTripCase = RoundTripCase(name, source, Expected.Supported, external = false)

  def unsupported(name: String, source: String, fragments: String*): RoundTripCase =
    RoundTripCase(name, source, Expected.Unsupported(fragments), external = false)

  def unparsable(name: String, source: String, fragments: String*): RoundTripCase =
    RoundTripCase(name, source, Expected.Unparsable(fragments), external = false)
}
