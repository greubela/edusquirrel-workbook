package it.evadid.vm.execution

import upickle.default.ReadWriter
import upickle.implicits.key

/** How a run executes ([[ProgramRunRequest.engine]]): statically on Eva's interpreter, which needs no worker and runs
  * everywhere (also on the server and in JVM tests) but nothing dynamic (e.g. reading a URL); in Pyodide on a worker of
  * its own; or in Pyodide where a worker is available and Pyodide can run the request, else statically. A request that
  * an engine cannot run ends as [[ExecutionOutcome.Unrunnable]]; only [[PyodideOrStatic]] then runs it statically, and
  * so it does where no worker is available. A program's error or exceeded limit is the run's result in every engine.
  */
enum ProgramEngine derives ReadWriter {
  @key("static") case Static
  @key("pyodide") case Pyodide
  @key("pyodideOrStatic") case PyodideOrStatic
}
