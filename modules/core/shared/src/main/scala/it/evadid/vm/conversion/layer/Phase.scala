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
object Phase {
  sealed trait Parsed
  sealed trait Normalized
  sealed trait Adjusted
}

/** Nodes the adjusting step removes: they exist while reading and normalizing. */
type UpToNormalized = Phase.Parsed | Phase.Normalized

/** Nodes normalizing introduces. */
type FromNormalized = Phase.Normalized | Phase.Adjusted

/** The only kind of step that changes a tree's phase: a total rewrite of a program, whose matches the compiler checks
  * for every node the target phase drops. It reports what it rewrote as [[it.evadid.vm.conversion.layer.AppliedPattern]]s.
  */
trait PhaseRewrite[From <: GenericAstElement, To <: GenericAstElement] {
  def id: String
  def description: LanguageMap[HumanLanguage]
  def rewrite(program: Program[From]): StepResult[Program[To]]
}
