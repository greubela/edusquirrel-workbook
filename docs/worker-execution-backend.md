# Worker execution backend

`client.js` owns the GUI; `worker.js` runs `WebWorkerBackendServer` and dispatches
through `WorkerCommandHandler`. CPU work stays on the worker's event loop;
simultaneous CPU jobs require separate workers.

The shared `WorkerExecutionProtocol` correlates typed commands and responses by request ID, keeping errors, timestamps
and logs; a request may first receive `Progress` updates ([progress](execution-clients.md#progress-before-the-result)).
The worker answers every request exactly once: whatever fails while reading, executing or encoding it comes back as
that request's `SerializedException` (`WebWorkerBackendServer.handleMessage`), so callers learn of a failure from the
reply, never by waiting. In `WebWorkerExecutionClient` a reply it cannot accept fails only its request; crashes,
messages naming no request, closure and timeouts fail all pending requests. The timeout ends only a worker that no
longer answers (a program that never yields) and terminates it, so obtain a new client. Execution never falls back to
the GUI thread.

`fullInfo.defaults.workerExecuter` claims a preheated worker or creates one
([pool configuration](browser-startup-loading.md#configuration)); command definitions and backend selection:
[execution clients](execution-clients.md).

```scala
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import scala.concurrent.{ExecutionContext, Future}

def parseBlocks(fullInfo: FullInfo, xml: String)
    (using ExecutionContext): Future[Seq[SnapScalaModel.Element]] =
  WorkerCommands.parseSnapXml.sendCommandTo(
    fullInfo.defaults.workerExecuter, WorkerCommands.ParseSnapXmlRequest(xml, "block")
  ).map(_.result)
```

## Python and supported jobs

Command factories live in `WorkerCommands`, registration in `WorkerCommandHandler`. Jobs include health, Snap XML
parsing, flowchart and static program analysis, QR calculation and Python execution; DOM-dependent work (rendering,
editors, graders) stays on the client. Eva's console and drawings use them as described in
[program analysis and execution](program-analysis-and-execution.md).

A Python request supplies JSON context and callback method names; its result holds a JSON-compatible value, the ordered
console log (`stdout`/`stderr` derive from it) and the recorded callback operations. Packages load before execution, and
jobs queue per worker so globals, callbacks and output cannot mix. Legacy feedback uses core JS's
`PythonExecutionClient` with its own interpreter; the Pyodide facade can also run on the main thread
(`createInstance()`), but CPU-intensive work belongs in a worker.

```scala
def pythonExample(fullInfo: FullInfo)
    (using ExecutionContext): Future[WorkerCommands.RunPythonResult] =
  WorkerCommands.runPython.sendCommandTo(
    fullInfo.defaults.workerExecuter, WorkerCommands.RunPythonRequest("print('Hello')\n6 * 7")
  ).map(_.result) // value = 42, stdout = "Hello\n"
```

`resetGlobals` (default true) clears variables between jobs, but imported modules remain: it is no fresh process or
sandbox. Errors keep captured output and allow later jobs; closing or timing out the client terminates even an
infinite loop. Turtle and feedback consumers replay the returned callbacks.

## Verification

Module tests cover transport failures, correlation and typed dispatch. The
[worker browser test](../tools/dev/worker-execution.browser.test.mjs) exercises real
Pyodide and verifies GUI responsiveness during CPU work, using local pinned
packages. See the [test guide](core-package-unit-tests.md) for build and run commands.
