package it.evadid.vm.conversion.neutral

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.layer.{LayerPatterns, PipelineLayer, SameTypePattern}

/** The shared patterns every language's neutral program passes before binding, in order ([[it.evadid.vm.conversion.Pipelines]]):
  * the exercise's names first.
  */
object NeutralPatterns {
  def all(environment: ProgrammingEnvironment): Vector[SameTypePattern[NeutralProgram]] = Vector(UnifyNames(environment), WhileToCountingFor)

  /** The patterns as the language-independent layer lists them. */
  val patterns: LayerPatterns = LayerPatterns(PipelineLayer.LanguageIndependent, all(ProgrammingEnvironment.all).map(_.info))
}
