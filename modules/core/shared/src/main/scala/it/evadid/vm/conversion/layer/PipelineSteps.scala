package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.MessageText

import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.layer.{PhaseRewrite, SourceProgram}
import it.evadid.vm.conversion.layer.{AppliedPattern, SameTypePattern}

/** The ways a function, a pattern or a layer change becomes a pipeline step of a layer; frontends build their steps
  * with them. A pattern's step has the pattern's id.
  */
private[conversion] object PipelineSteps {
  /** What the ids of a language's steps and patterns start with: its name's first word, lower case (`java`, `snap`,
    * `arduino` for Arduino C).
    */
  def languagePrefix(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): String =
    language.name.toLowerCase.split(' ').head

  /** A function of `layer` that always succeeds, as a step. */
  def step[I, O](id: String, layer: PipelineLayer, description: Option[MessageText] = None)(function: I => O): SyncPipeline[I, O] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(id), layer, description.getOrElse(Messages.step(id))))(input => StepResult.Succeeded(function(input)))

  /** The step info of a pattern applied in `layer`. */
  private def patternInfo(pattern: PatternInfo, layer: PipelineLayer): PipelineStepInfo =
    PipelineStepInfo(PipelineStepId(pattern.id.value), layer, pattern.description)

  /** A pattern of `layer` as a step on the part `tree` of its input `R`, reporting what it replaced. */
  def patternOn[R, T <: GenericAstElement](layer: PipelineLayer)(replacement: SameTypePattern[T])(tree: R => T, updated: (R, T) => R): SyncPipeline[R, R] =
    Pipeline.syncFromFunction(patternInfo(replacement.info, layer))((input: R) =>
      AppliedPattern.applied(replacement, tree(input)) match {
        case StepResult.Succeeded(after, replaced) => StepResult.Succeeded(updated(input, after), replaced)
        case failed: StepResult.Failed => failed
      })

  /** A pattern of `layer` as a step: the tree with the pattern applied. */
  def pattern[T <: GenericAstElement](layer: PipelineLayer)(replacement: SameTypePattern[T]): SyncPipeline[T, T] =
    patternOn[T, T](layer)(replacement)(identity, (_, after) => after)

  /** A pattern of `layer` on a read program as a step, keeping its text. */
  def onProgram[T <: GenericAstElement](layer: PipelineLayer)(replacement: ProgramPattern[T]): SyncPipeline[SourceProgram[T], SourceProgram[T]] =
    Pipeline.syncFromFunction(patternInfo(replacement.info, layer))((read: SourceProgram[T]) =>
      AppliedPattern.applied(replacement.pattern, read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(read.copy(program = program), replaced)
        case failed: StepResult.Failed => failed
      })

  /** A layer change ([[PhaseRewrite]]) of a read program as a step of the layer it produces, keeping its text. */
  def phase[From <: GenericAstElement, To <: GenericAstElement](rewrite: PhaseRewrite[From, To]): SyncPipeline[SourceProgram[From], SourceProgram[To]] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(rewrite.id), rewrite.layer, rewrite.description))((read: SourceProgram[From]) =>
      rewrite.rewrite(read) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(SourceProgram(read.texts, program), replaced)
        case failed: StepResult.Failed => failed
      })
}
