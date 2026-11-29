# Program analysis and execution

Programs are handled in two ways, independently of the editor language:

| | Static | Dynamic |
| --- | --- | --- |
| Engine | shared BeExpression (bounded interpreter, no side effects) | Pyodide in the workbook worker |
| Provides | turtle run, called libraries, unknown dependencies and unsupported source (located Java/Python `warnings`), the Python form of the program | console log (output, errors, traced turtle calls), network access, real Python semantics |
| Entry point | [`ProgramAnalysis.of`](../modules/core/shared/src/main/scala/it/evadid/vm/analysis/ProgramAnalysis.scala)`(state, environment)` (core), `worker.programAnalysis` | `worker.runPython` with `PythonTurtleCalls.Traced` |
| Client | [`ProgramAnalyzer`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramAnalyzer.scala) | [`ProgramRunner`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramRunner.scala) |

Drawings are always static: previews, step panels, graders and
`StaticTurtleDrawing` use the BeExpression turtle commands of every language,
Java classes and Snap projects included. No client component executes a program
to obtain a drawing; previews, step panels and the run card read the worker's `ProgramAnalysis.turtle`
(`completedCommands` as graders compare them; `drawing` also refuses unsupported source). Console runs are always dynamic: Python runs as written; other
languages run as the Python their BeExpression prints. When no Python form exists,
`ProgramAnalysis.python` is a `Left` with the reason, and the console disables
Run and shows it.

Static work is bounded, so the whole page shares one lazily created analysis worker
([`SharedWorker.analysis`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/worker/SharedWorker.scala)):
`ProgramAnalyzer.shared` and the CodeMirror flowchart gutter use it through a
`SharedWorkerCache` (an `AsyncDataCache` with a capacity), which shares identical requests,
keeps recent results and retries failures. A stopped worker is replaced on the next request. Consumers ignore
results for outdated states. Runs may not end, so each mounted console's `ProgramRunner`
starts its own worker on Run through `LatestWorkerRequest`: a newer run, Stop or an
edit terminates it.

```scala
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunner}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

def consoleOutput(answer: Signal[ProgrammingState]): Element = {
  val analyzer = ProgramAnalyzer.shared
  val runner = ProgramRunner()
  val output = Var("")
  div(
    onUnmountCallback(_ => runner.close()),
    button("Run", onClick.compose(_.sample(analyzer.statusOf(answer))) --> {
      case ProgramAnalyzer.Status.Ready(analysis) =>
        analysis.python.foreach(code => runner.run(code).foreach(log => output.set(log.map(_.message).mkString)))
      case _ => ()
    }),
    pre(child.text <-- output.signal))
}
```

`ProgrammingExecutionPanel` is this console in Eva's program output side tab, with Stop,
localized states and one read-only console filling the tab. Specs replace `worker.js` with
`LocalWorker`, which answers the same protocol through local execution clients.

## Console log

A run's result carries one ordered log of
[`ProgramLogEvent`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramLogEvent.scala)s
(`at`, `kind`, `message`); `RunPythonResult.stdout` and `stderr` are derived from it. The worker's
`PyodideCommandRuntime` is the one writer: Pyodide's standard output and error stream add `Output` and `Error`
entries as text arrives, and with `PythonTurtleCalls.Traced` the turtle stub of
[`PythonConsoleProgram`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/PythonConsoleProgram.scala)
adds a `Call` entry such as `Turtle -> forward(100)` through a JavaScript module, flushing both streams first so
the order holds. Calls stop entering the log after `JobOutput.maxCalls`, marked once.

The log streams while the program runs: the runtime sends new entries as `ExecutionProgress` of the request
(`ProgramRunner.run(code, live)`). Python blocks the worker's event loop, so entries are sent as they are recorded
rather than on a timer: up to `JobOutput.reportsPerWindow` messages per window go out at once, so lines printed
before a long computation appear, and a printing loop sends batches. Live entries are a prefix of the final log,
which replaces them; a failed run keeps them and adds its reason. The console shows output in its ink colour,
errors in red and calls in light grey, each call on its own line, keeps elements for only the latest
`ProgrammingExecutionPanel.maxShown` entries, and keeps the log on Stop (an edit clears it).
