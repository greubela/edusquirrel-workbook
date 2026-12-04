package it.evadid.vm.conversion.neutral

import it.evadid.vm.conversion.layer.{LayerPatterns, PipelineLayer, SameTypePattern}

/** The shared patterns every language's neutral program passes before binding, in order ([[it.evadid.vm.conversion.Pipelines]]). */
private[conversion] object NeutralPatterns {
  val all: Vector[SameTypePattern[NeutralProgram]] = Vector(WhileToCountingFor)

  /** The patterns as the language-independent layer lists them. */
  val patterns: LayerPatterns = LayerPatterns(PipelineLayer.LanguageIndependent, all.map(_.info))
}
