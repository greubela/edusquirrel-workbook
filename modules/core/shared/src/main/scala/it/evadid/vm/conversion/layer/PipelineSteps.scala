package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import it.evadid.vm.conversion.layer.{PhaseRewrite, SourceProgram}
import it.evadid.vm.conversion.layer.{AppliedPattern, SameTypePattern}

/** The ways a function, a pattern or a layer change becomes a pipeline step; frontends build their steps with them. */
object PipelineSteps {
  /** A function that always succeeds, as a step. */
  def step[I, O](id: String, english: String, german: String)(function: I => O): SyncPipeline[I, O] =
    Pipeline.syncFromFunction(PipelineStepInfo(id, english, german))(input => StepResult.Succeeded(function(input)))

  /** A pattern as a step on the part `tree` of its input `R`, reporting what it replaced. */
  def patternOn[R, T <: GenericAstElement](replacement: SameTypePattern[T])(tree: R => T, updated: (R, T) => R): SyncPipeline[R, R] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(replacement.id), replacement.patternDescription))((input: R) =>
      AppliedPattern.applied(replacement, tree(input)) match {
        case StepResult.Succeeded(after, replaced) => StepResult.Succeeded(updated(input, after), replaced)
        case failed: StepResult.Failed => failed
      })

  /** A pattern as a step: the tree with the pattern applied. */
  def pattern[T <: GenericAstElement](replacement: SameTypePattern[T]): SyncPipeline[T, T] =
    patternOn[T, T](replacement)(identity, (_, after) => after)

  /** A pattern on a read program as a step, keeping its text. */
  def onProgram[T <: GenericAstElement](replacement: SameTypePattern[Program[T]]): SyncPipeline[SourceProgram[T], SourceProgram[T]] =
    patternOn[SourceProgram[T], Program[T]](replacement)(_.program, (read, program) => read.copy(program = program))

  /** A layer change ([[PhaseRewrite]]) of a read program as a step, keeping its text. */
  def phase[From <: GenericAstElement, To <: GenericAstElement](rewrite: PhaseRewrite[From, To]): SyncPipeline[SourceProgram[From], SourceProgram[To]] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(rewrite.id), rewrite.description))((read: SourceProgram[From]) =>
      rewrite.rewrite(read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(SourceProgram(read.texts, program), replaced)
        case failed: StepResult.Failed => failed
      })
}
