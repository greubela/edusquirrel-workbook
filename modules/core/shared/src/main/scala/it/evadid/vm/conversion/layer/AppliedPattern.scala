package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineDiagnosticKind, PipelineLocation, StepDiagnostics, StepResult}
import it.evadid.vm.conversion.layer.GenericAstElement

/** One application of a pattern while reading: the pattern, its description, and where the element it replaced stands
  * in the read text. A pattern step reports them as its diagnostics ([[applied]]); [[from]] reads them back from a
  * reading's diagnostics, so nothing checks the patterns a second time.
  */
final case class AppliedPattern(patternId: String, description: LanguageMap[HumanLanguage], location: PipelineLocation) {
  def span: SourceSpan = location.span
}

object AppliedPattern {
  /** The diagnostic reporting that a step replaced the element at `location` as `description` says. */
  def diagnostic(description: LanguageMap[HumanLanguage], location: PipelineLocation): PipelineDiagnostic =
    PipelineDiagnostic(description, Some(location), kind = PipelineDiagnosticKind.AppliedPattern)

  /** `tree` with `replacement` applied, as a step result reporting the elements it replaced. */
  def applied[T <: GenericAstElement](replacement: SameTypePattern[T], tree: T): StepResult[T] = {
    val (after, info) = replacement.applyTo(tree)
    StepResult.Succeeded(after, info.toVector.flatMap(_ => replacement.replacedLocations(tree)).map(diagnostic(replacement.patternDescription, _)))
  }

  /** The patterns a reading applied, in order, from its steps' diagnostics. */
  def from(warnings: Seq[StepDiagnostics]): Vector[AppliedPattern] =
    warnings.toVector.flatMap(step => step.diagnostics.collect {
      case PipelineDiagnostic(description, Some(location), _, _, PipelineDiagnosticKind.AppliedPattern) =>
        AppliedPattern(step.step.value, description, location)
    })
}
