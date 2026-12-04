package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.StepResult
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}

/** The layers a language's syntax tree passes through ([LAYERED_PIPELINE.md](../../../../../../../../../../tmp/pipeline-refactor/LAYERED_PIPELINE.md)),
  * as the type index of its node family: a node that only one layer may hold extends the family at that phase, so the
  * compiler rejects it elsewhere and matches on a phase need no case for it.
  *
  *  - `Parsed`: the language's full grammar as written.
  *  - `Normalized`: the canonical form with unchanged behaviour; sugar such as `x += 1` cannot occur.
  *  - `Adjusted`: only what the shared tree can represent, plus unsupported parts with their reasons.
  */
private[conversion] object Phase {
  sealed trait Parsed
  sealed trait Normalized
  sealed trait Adjusted
}

/** Nodes the adjusting step removes: they exist while reading and normalizing. */
private[conversion] type UpToNormalized = Phase.Parsed | Phase.Normalized

/** Nodes normalizing introduces. */
private[conversion] type FromNormalized = Phase.Normalized | Phase.Adjusted

/** The only kind of step that changes a tree's phase: a total rewrite of a program, whose matches the compiler checks
  * for every node the target phase drops. It reports each change as an [[AppliedPattern]] of one of its
  * [[patterns]], one per kind of change, and the nodes it creates name that pattern ([[Origin.Replaced]]).
  */
private[conversion] trait PhaseRewrite[From <: GenericAstElement, To <: GenericAstElement] {
  def id: String
  def description: LanguageMap[HumanLanguage]

  /** The layer the rewrite produces. */
  def layer: PipelineLayer

  /** The kinds of change the rewrite reports, in the order its documentation lists them. */
  def patterns: Vector[PatternInfo]

  /** The rewritten program; the module texts are for rewrites that recognize code by its text (library classes). */
  def rewrite(read: SourceProgram[From]): StepResult[Program[To]]
}

/** A same-layer pattern on a read program's trees, as a layer lists it; `of` gives the pattern for the program's
  * module texts, which most patterns ignore ([[ProgramPattern.apply]]).
  */
private[conversion] final case class ProgramPattern[T <: GenericAstElement](info: PatternInfo, of: Map[it.evadid.vm.conversion.project.ModuleId, String] => SameTypePattern[Program[T]])

private[conversion] object ProgramPattern {
  /** A pattern that needs no module texts. */
  def apply[T <: GenericAstElement](pattern: SameTypePattern[Program[T]]): ProgramPattern[T] = ProgramPattern(pattern.info, _ => pattern)
}

/** One layer of a text frontend as one ordered list: the same-layer patterns on the previous layer's trees
  * (`before`), the phase rewrite into the layer, then the same-layer patterns on its trees (`after`). Its [[step]]
  * applies them in this order, each pattern its own step of the layer; [[patterns]] lists them, the rewrite's kinds of
  * change included, for documentation and the UI.
  */
private[conversion] final case class LayerRewrites[From <: GenericAstElement, To <: GenericAstElement](before: Vector[ProgramPattern[From]],
    rewrite: PhaseRewrite[From, To], after: Vector[ProgramPattern[To]]) {
  def layer: PipelineLayer = rewrite.layer

  def patterns: LayerPatterns = LayerPatterns(layer, before.map(_.info) ++ rewrite.patterns ++ after.map(_.info))

  def step: SyncPipeline[SourceProgram[From], SourceProgram[To]] =
    before.map(PipelineSteps.onProgram(layer)).foldRight(after.map(PipelineSteps.onProgram(layer)).foldLeft(PipelineSteps.phase(rewrite))(_.andThen(_)))(
      _.andThen(_))
}
