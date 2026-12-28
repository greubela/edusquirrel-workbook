package it.evadid.vm.execution.python


import it.evadid.vm.execution.{ProgramLine, ProgramLogEvent}
import upickle.default.ReadWriter

/** A variable of a [[StepFrame]] and its value as Python's `repr` shows it, shortened to
  * [[ProgramStep.maxValueLength]] characters; `parameter` for a parameter of its call. `items` are the parts a reader
  * can unfold, as variables of their own: a list's or tuple's elements (named `[0]`, `[1]`, …), a dictionary's entries
  * (named by their keys' `repr`) and an object's attributes, at most [[ProgramStep.maxItems]] of each value and
  * [[ProgramStep.maxItemDepth]] levels deep; a value met again inside itself has none.
  */
final case class StepVariable(name: String, value: String, parameter: Boolean = false, items: Vector[StepVariable] = Vector.empty)
  derives ReadWriter

/** A call of the program's code that runs at a step: the `function` (none at module level), the line it is `at` and its
  * variables (at module level the program's own, without its functions, classes and modules).
  */
final case class StepFrame(function: Option[String] = None, at: ProgramLine, variables: Vector[StepVariable]) derives ReadWriter

/** One line a stepped run executed: where it was about to run (`at`, the file and line), with the calls it ran in, outermost first, and their
  * variables before it ran; `log` holds what running it logged ([[ProgramLogEvent]]s: output, errors, traced calls).
  * The last step of a run that ended, also by an error, is its final state instead, `ended`: at the line of the step
  * before it, with the calls the error left or the module's variables.
  */
final case class ProgramStep(at: ProgramLine, frames: Vector[StepFrame], log: Vector[ProgramLogEvent] = Vector.empty,
    ended: Boolean = false) derives ReadWriter

/** What a stepped run records of a value. */
object ProgramStep {
  val maxValueLength = 200
  val maxItems = 50
  val maxItemDepth = 3
}
