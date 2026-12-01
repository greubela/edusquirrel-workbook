package it.evadid.vm.pipeline.neutral

import it.evadid.vm.pipeline.patterns.SameTypePattern

/** The shared patterns every language's neutral program passes before binding, in order. */
object NeutralPatterns {
  val all: Seq[SameTypePattern[NeutralProgram]] = Seq(WhileToCountingFor)

  def applied(program: NeutralProgram): NeutralProgram = all.foldLeft(program)((current, pattern) => pattern.applyTo(current)._1)
}
