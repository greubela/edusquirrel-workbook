package it.evadid.workbook.interactions.programming

import it.evadid.vm.code.defining.BeCallableReference

import upickle.default.*

/** Independent upper bounds. Missing commands are unlimited for that measure.
 * Keys identify resolved callables, independently of argument values or source spelling.
 */
case class MaxCommandUsage(
                            occurrencesInCode: Map[BeCallableReference, Int] = Map.empty,
                            callsDuringExecution: Map[BeCallableReference, Int] = Map.empty
                          ) derives ReadWriter {
  (occurrencesInCode.toList ++ callsDuringExecution.toList).foreach { (command, maximum) =>
    require(maximum >= 0, s"The maximum usage of '$command' must not be negative.")
  }
}

object MaxCommandUsage {

  val noBounds = MaxCommandUsage(Map(), Map())

}
