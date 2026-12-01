package it.evadid.vm.pipeline.neutral

import it.evadid.vm.pipeline.patterns.SameTypePattern

/** The shared patterns every language's neutral program passes before binding, in order ([[it.evadid.vm.pipeline.ControllerPipelines]]). */
object NeutralPatterns {
  val all: Seq[SameTypePattern[NeutralProgram]] = Seq(WhileToCountingFor)
}
