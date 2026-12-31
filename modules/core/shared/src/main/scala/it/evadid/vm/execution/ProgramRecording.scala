package it.evadid.vm.execution

import upickle.default.ReadWriter
import upickle.implicits.key

/** Which states of a program's variables a run records besides its log ([[ProgramRunRequest.recording]]); a run that
  * records any is a [[ProgramRunRecord.Stepped]].
  */
enum ProgramRecording derives ReadWriter {
  /** None: a console run. */
  @key("log") case Log

  /** Before each line it runs, with the program's calls, and the final state (the debugger). It runs several times
    * slower and stops after [[ExecutionLimits.maxRecordedSteps]] lines.
    */
  @key("steps") case Steps

  /** Only the final state, as the run's one step ([[it.evadid.vm.execution.python.ProgramStep.ended]]), at the speed of
    * a console run (the live mode).
    */
  @key("end") case End
}
