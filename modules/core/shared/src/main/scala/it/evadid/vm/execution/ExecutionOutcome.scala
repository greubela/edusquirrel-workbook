package it.evadid.vm.execution

import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.io.JsonText
import upickle.default.{ReadWriter, readwriter, writeJs}
import upickle.implicits.key

/** How a run of a program ended, whatever engine ran it ([[ProgramExecutionRecord]]). Every outcome is the answer's
  * result: a run that ends in any of them completes its annotation. Only a failure of the execution itself (no worker, a
  * harness that answers nonsense) fails the annotation instead, so that a forced request runs it again. Reasons are
  * texts core names ([[MessageText]]); a program's own error is as it raised it.
  */
enum ExecutionOutcome {
  @key("Completed") case Completed
  /** The program cannot be read or started here, e.g. at a main method it does not have. */
  @key("Unrunnable") case Unrunnable(reason: MessageText)
  /** The program raised an error. */
  @key("Failed") case Failed(message: String)
  /** The run exceeded the interpreter's limits ([[ExecutionLimits]]) and was stopped. */
  @key("LimitExceeded") case LimitExceeded
  /** The run did not finish within its engine's time limit and was stopped; `reason` says which. */
  @key("TimedOut") case TimedOut(reason: MessageText)
  @key("Cancelled") case Cancelled
}

object ExecutionOutcome {
  /** Outcomes are stored with the runs that unit-test results keep ([[it.evadid.vm.execution.unittest.TestFailure.Program]]):
    * a reason stored before reasons were texts is English words, read as untranslated.
    */
  given ReadWriter[ExecutionOutcome] = {
    given ReadWriter[MessageText] = readwriter[ujson.Value].bimap[MessageText](writeJs(_)(using MessageText.derived$ReadWriter), {
      case ujson.Str(words) => MessageText.Untranslated(words)
      case json => JsonText.read[MessageText](json)(using MessageText.derived$ReadWriter)
    })
    ReadWriter.derived
  }
}

/** All bounds of a run, part of what a run request asks ([[ProgramRunRequest]]), whatever engine runs it. A limit is a
  * permission, not a point of stopping: once a run exceeds one, its engine may stop it, and once it exceeds all, the
  * engine must. Each engine watches those it can measure without slowing the run down, possibly a single one, and stops
  * the run when it notices; so no caller may rely on where exactly a run stops. The static interpreter
  * ([[BeProgramInterpreter]]) counts its steps, turtle commands, call depth, loop iterations and list operations, and
  * measures no time. Pyodide ([[it.evadid.vm.execution.python.PythonRuntime]]) counts the characters a run writes, the
  * turtle commands it records and the calls of the program's own functions (`maxCalls`); its worker stops it after
  * `maxSeconds` from its start; a run that traces each line anyway (the debugger's, a unit test's) also counts its lines
  * against `maxSteps`, and the debugger's records at most `maxRecordedSteps` steps. Exceeding a count is
  * [[ExecutionOutcome.LimitExceeded]], the time [[ExecutionOutcome.TimedOut]].
  */
final case class ExecutionLimits(
    maxSteps: Int = 100000,
    maxCommands: Int = 10000,
    maxCallDepth: Int = 64,
    maxLoopIterations: Int = 10000,
    maxDataCommands: Int = 200000,
    maxRecordedSteps: Int = ExecutionLimits.defaultRecordedSteps,
    maxSeconds: Int = 120,
    maxOutput: Int = 65536,
    maxCalls: Int = 100000) derives ReadWriter {
  require(maxSteps > 0 && maxOutput > 0 && maxCommands >= 0 && maxCallDepth > 0 && maxLoopIterations > 0 && maxDataCommands >= 0
    && maxRecordedSteps > 0 && maxSeconds > 0 && maxCalls > 0, "Execution limits must be positive (the command limits may be zero).")
}

object ExecutionLimits {
  /** How many steps a stepped run records unless its exercise says otherwise
    * ([[it.evadid.workbook.interactions.programming.ProgrammingEditorConfig.debugSteps]]).
    */
  val defaultRecordedSteps = 1000

  /** The limits of a run on the page's shared worker ([[ProgramStop.Limits]]): its worker is stopped, and replaced, after
    * `maxSeconds`, as nobody else can stop it.
    */
  val shared: ExecutionLimits = ExecutionLimits(maxSeconds = 10)

  /** The budgets of a unit-test run ([[it.evadid.vm.execution.unittest.ProgrammingTestRunner]]) on the shared worker, per
    * run of the program: executed lines, characters written, turtle commands.
    */
  val unitTest: ExecutionLimits = shared.copy(maxSteps = 250000, maxOutput = 4096, maxCommands = 10000)
}
