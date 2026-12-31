package it.evadid.vm.execution

import upickle.default.ReadWriter
import upickle.implicits.key

/** How a run ends besides completing ([[ProgramRunRequest.stop]]), which decides where Pyodide runs it. */
enum ProgramStop derives ReadWriter {
  /** By its limits alone, nobody stops it: it runs on the page's shared worker, which keeps Python loaded, one run at a
    * time, and stops it after [[ExecutionLimits.shared]]'s time (the runs graders and sample solutions ask for, and the
    * live mode's, as each of its clicks waits for one: a worker of its own would load Python at every click).
    */
  @key("limits") case Limits

  /** Also by request (Stop, a closed editor) and after its own time: it runs on a worker of its own, which stopping
    * terminates (the learner's own runs, the debugger's).
    */
  @key("manual") case Manual
}
