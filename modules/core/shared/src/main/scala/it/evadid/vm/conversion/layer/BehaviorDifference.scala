package it.evadid.vm.conversion.layer

import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import upickle.default.ReadWriter

/** A behavior difference's stable identity: a literal, never a class name. */
final case class BehaviorDifferenceId(value: String)

object BehaviorDifferenceId {
  given ReadWriter[BehaviorDifferenceId] = upickle.default.readwriter[String].bimap(_.value, BehaviorDifferenceId(_))
}

/** A construct the shared tree supports, but computes otherwise than the language as written, e.g. Java's whole numbers
  * by Python's number model, which never overflows. Unlike a pattern ([[PatternInfo]]) it changes nothing of the source:
  * the program reads and is written back as it is, and only its behavior may differ. Reading reports where it applies
  * ([[diagnostic]]); editors show it as a warning in the gutter ([[it.evadid.vm.conversion.ConversionAnalysis.differences]]).
  *
  * @param silent whether the difference is rare enough that editors show it only when asked to show every warning (e.g.
  *               a whole division of unknown `int`s, which differs from Java only for `Integer.MIN_VALUE / -1`).
  */
final case class BehaviorDifference(id: BehaviorDifferenceId, description: MessageText, silent: Boolean)

object BehaviorDifference {
  /** A difference described by its entry `Message-Difference-<id>` ([[Messages.difference]]). */
  def apply(id: String, silent: Boolean): BehaviorDifference = BehaviorDifference(BehaviorDifferenceId(id), Messages.difference(id), silent)

  /** The diagnostic reporting `difference` at `location`, unlocated where reading knows none. */
  def diagnostic(difference: BehaviorDifference, location: Option[CodeLocation]): PipelineDiagnostic =
    PipelineDiagnostic(difference.description, location, kind = PipelineDiagnosticKind.Differs(difference.id, difference.silent))
}
