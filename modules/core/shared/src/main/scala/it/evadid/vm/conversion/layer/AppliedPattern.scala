package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import upickle.default.ReadWriter

/** A pattern's stable identity: a literal, never a class name. Applied-pattern diagnostics and the origins of the
  * nodes a pattern creates ([[Origin.Replaced]]) name it; a same-layer pattern's step has the same id.
  */
final case class PatternId(value: String)

object PatternId {
  given ReadWriter[PatternId] = upickle.default.readwriter[String].bimap(_.value, PatternId(_))
}

/** A pattern as documentation and the UI list it: its identity, what it changes and whether that change is relevant. A
  * phase rewrite reports several patterns ([[PhaseRewrite.patterns]]), one per kind of change.
  *
  * @param relevant whether the change alters how the student's source code looks once committed or written back in its
  *                 language. Every pattern declares it. Only relevant applications warn students (the
  *                 [[it.evadid.vm.conversion.ConversionAnalysis]] keeps only them) and hold back automatic commits; every
  *                 application stays a step diagnostic.
  */
final case class PatternInfo(id: PatternId, description: LanguageMap[HumanLanguage], relevant: Boolean)

object PatternInfo {
  /** A pattern with its relevance and its English, German and French description (other languages fall back to English). */
  def apply(id: String, relevant: Boolean, english: String, german: String, french: String): PatternInfo =
    PatternInfo(PatternId(id), PipelineMessage(english, german, french), relevant)
}

/** The patterns one layer of a pipeline may apply, in the order it applies them. */
final case class LayerPatterns(layer: PipelineLayer, patterns: Vector[PatternInfo])

object LayerPatterns {
  /** `layers` with the patterns of equal layers joined, in their order. */
  def joined(layers: Vector[LayerPatterns]): Vector[LayerPatterns] =
    PipelineLayer.values.toVector.flatMap(layer => Option(layers.filter(_.layer == layer).flatMap(_.patterns)).filter(_.nonEmpty)
      .map(LayerPatterns(layer, _)))
}

/** One application of a pattern while reading: the pattern, its description, where the element it replaced stands in
  * the read text, when the step knows it (Snap's blocks have no place in a text), and whether the change is relevant
  * ([[PatternInfo.relevant]]). A step reports them as its diagnostics ([[diagnostic]], [[applied]]); [[from]] reads
  * them back from a reading's diagnostics, so nothing checks the patterns a second time.
  */
final case class AppliedPattern(patternId: PatternId, description: LanguageMap[HumanLanguage], location: Option[PipelineLocation],
    relevant: Boolean) {
  def span: Option[SourceSpan] = location.map(_.span)
}

object AppliedPattern {
  /** The diagnostic reporting that a step applied `pattern` to the element at `location`. */
  def diagnostic(pattern: PatternInfo, location: PipelineLocation): PipelineDiagnostic =
    diagnostic(pattern, pattern.description, location)

  /** The diagnostic reporting that a step applied `pattern` to the element at `location`, as `message` says (for
    * example with the reason a part is unsupported).
    */
  def diagnostic(pattern: PatternInfo, message: LanguageMap[HumanLanguage], location: PipelineLocation): PipelineDiagnostic =
    PipelineDiagnostic(message, Some(location), kind = PipelineDiagnosticKind.AppliedPattern(pattern.id, pattern.relevant))

  /** The diagnostic reporting that a step applied `pattern` to an element without a place in a text, as `message` says. */
  def unlocated(pattern: PatternInfo, message: LanguageMap[HumanLanguage]): PipelineDiagnostic =
    PipelineDiagnostic(message, None, kind = PipelineDiagnosticKind.AppliedPattern(pattern.id, pattern.relevant))

  /** `tree` with `replacement` applied, as a step result reporting each application ([[ReplacementPattern.applications]]). */
  def applied[T <: GenericAstElement](replacement: SameTypePattern[T], tree: T): StepResult[T] = {
    val (after, info) = replacement.applyTo(tree)
    StepResult.Succeeded(after, info.toVector.flatMap(_ => replacement.applications(tree)))
  }

  /** The patterns a reading applied, in order, from its steps' diagnostics. */
  def from(warnings: Seq[StepDiagnostics]): Vector[AppliedPattern] =
    warnings.toVector.flatMap(_.diagnostics.collect {
      case PipelineDiagnostic(description, location, _, _, PipelineDiagnosticKind.AppliedPattern(pattern, relevant)) =>
        AppliedPattern(pattern, description, location, relevant)
    })
}
