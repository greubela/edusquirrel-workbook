package it.evadid.vm.execution.behaviour

import it.evadid.vm.naming.ErrorKind

/** An error of the running program itself, which it can catch ([[it.evadid.vm.code.controlStructures.BeTry]]): each
  * names its kind where it arises. Whatever else stops a run (its limits, what the shared runtime does not support) is
  * none, and no program catches it.
  */
final class ProgramError(val error: RuntimeValue.Error) extends RuntimeException(error.message)

object ProgramError {
  def raise(kind: ErrorKind, message: String): Nothing = throw ProgramError(RuntimeValue.Error(kind, message))

  /** Raises an error unless `condition` holds. */
  def unless(condition: Boolean)(kind: ErrorKind, message: => String): Unit = if !condition then raise(kind, message)
}
