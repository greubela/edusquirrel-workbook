package it.evadid.vm.conversion.neutral

import it.evadid.vm.conversion.layer.SameTypePattern

/** The shared patterns every language's neutral program passes before binding, in order ([[it.evadid.vm.conversion.Pipelines]]). */
object NeutralPatterns {
  val all: Seq[SameTypePattern[NeutralProgram]] = Seq(WhileToCountingFor)
}
