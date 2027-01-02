# Worker execution backend

`client.js` owns the GUI; `worker.js` runs `WebWorkerBackendServer` and dispatches
through `WorkerCommandHandler`. CPU work stays on the worker's event loop;
simultaneous CPU jobs require separate workers.

The shared `WorkerExecutionProtocol` correlates typed commands and responses by request ID, keeping errors, timestamps
and logs; a request first receives `Started` when the worker begins it and may receive `Progress` updates
([progress](execution-clients.md#progress-before-the-result)).
The worker answers every request exactly once: whatever fails while reading, executing or encoding it comes back as
that request's `SerializedException` (`WebWorkerBackendServer.handleMessage`), so callers learn of a failure from the
reply, never by waiting. In `WebWorkerExecutionClient` a reply it cannot accept fails only its request; crashes,
messages naming no request and closure fail all pending requests. A request's time limit counts from its `Started`, so
a request waiting behind others or for Pyodide to load spends none. The limit ends only a worker that no longer answers
(a program that never yields) and terminates it: that request fails with `ExecutionTimedOut`, the others pending with
`ExecutionInterrupted`. A client never falls back to the GUI thread; only `PageWorkers.programForms` lists the page
itself behind its workers, so that a page whose workers cannot be loaded still shows and checks programs
([when](program-analysis-and-execution.md#a-program-in-another-form)).

The page's shared workers (`PageWorkers.page.shared`) are one `ParallelExecutionClient` over `SharedWorkerExecutionClient`s,
configured by [`WorkerConfig.page`](../../modules/core/shared/src/main/scala/it/evadid/workbook/registry/WorkerConfig.scala)
from the lightest to the one that can do everything: a worker without Python (program forms, analyses, Snap parsing,
QR codes), one that loads Pyodide at page start, and one that loads it with its first Python job. Each job goes to the
first free worker that takes it, one job per worker, the others wait in order; so a slow comparison holds up no other
preview, and previews reach the Python workers only while the first worker is busy. Each `SharedWorkerExecutionClient`
holds one worker, created on its first request (`prepare()` creates it ahead, for the preloading one at page start),
replaced on the next request after it stopped, and sends an interrupted request once more, to the replacement. Every
worker claims a preheated worker where one is left ([pool configuration](browser-startup-loading.md#configuration)).
A request's time limit is its command's (`ExecutionCommandFactory.timeLimit`: 30 seconds unless the command names one,
`ExecutionLimits.shared`'s ten seconds for Python jobs); only a worker of one run has the run's. Program forms,
unit tests, graded runs and `FullInfo.executor` (followed by the backend) all use these workers. Without `Worker`
(jsdom tests) the page has none, and graded runs draw statically. Command definitions and backend
selection: [execution clients](execution-clients.md).

```scala
import it.evadid.vm.worker.WorkerCommands
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.state.snap.SnapScalaModel
import scala.concurrent.{ExecutionContext, Future}

def parseBlocks(worker: ExecutionClient, xml: String)
    (using ExecutionContext): Future[Seq[SnapScalaModel.Element]] =
  WorkerCommands.parseSnapXml.sendCommandTo(
    worker, WorkerCommands.ParseSnapXmlRequest(xml, "block")
  ).map(_.result)
```

## Python and supported jobs

Command factories live in `WorkerCommands`, registration in `WorkerCommandHandler`. Jobs include health, Snap XML
parsing, flowchart and static program analysis, QR calculation and Python execution; DOM-dependent work (rendering,
editors, graders) stays on the client. Eva's console and drawings use them as described in
[program analysis and execution](program-analysis-and-execution.md).

A Python request supplies JSON context; its result holds a JSON-compatible value and the ordered console log
(`stdout`/`stderr` derive from it). Packages load before execution, and jobs queue per worker so globals and output
cannot mix. The Pyodide facade can also run on the main thread (`createInstance()`), but CPU-intensive work belongs in
a worker.

```scala
def pythonExample(worker: ExecutionClient)
    (using ExecutionContext): Future[WorkerCommands.RunPythonResult] =
  WorkerCommands.runPython.sendCommandTo(
    worker, WorkerCommands.RunPythonRequest("print('Hello')\n6 * 7")
  ).map(_.result) // value = 42, stdout = "Hello\n"
```

Each job runs in fresh globals, but imported modules remain: it is no fresh process or sandbox. Errors keep captured
output and allow later jobs; closing or timing out the client terminates even an infinite loop.

## Verification

Module tests cover transport failures, correlation and typed dispatch. The
[worker browser test](../../tools/dev/worker-execution.browser.test.mjs) exercises real
Pyodide and verifies GUI responsiveness during CPU work, using local pinned
packages. See the [test guide](../workflow/tests.md) for build and run commands.
