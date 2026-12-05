# Program analysis and execution

Programs are handled in two ways, independently of the editor language:

| | Static | Dynamic |
| --- | --- | --- |
| Engine | shared BeExpression (bounded interpreter, no side effects) | Pyodide in the workbook worker |
| Provides | turtle run, called libraries, unknown dependencies and unsupported source (located Java/Python `warnings`), the Python form of the program | console log (output, errors, traced turtle and program function calls), network access, real Python semantics |
| Entry point | [`ProgramAnalysis.of`](../modules/core/shared/src/main/scala/it/evadid/vm/analysis/ProgramAnalysis.scala)`(state, main)` (core; library calls bind to the state's dependencies), `worker.programAnalysis` | `worker.runPython` with `PythonTurtleCalls.Traced` |
| Client | [`ProgramAnalyzer`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramAnalyzer.scala) | the trace annotation of the answer, see below |

Drawings are always static: previews, step panels, graders and
`StaticTurtleDrawing` use the BeExpression turtle commands of every language,
Java classes and Snap projects included. No client component executes a program
to obtain a drawing; previews, step panels and the run card read the worker's `ProgramAnalysis.turtle`
(`completedCommands` as graders compare them; `drawing` also refuses unsupported source). Console runs are always dynamic: Python runs as written; other
languages run as the Python their BeExpression prints. When no Python form exists,
`ProgramAnalysis.python` is a `Left` with the reason, which disables Run ([run state](#run-state)).

Static work is bounded, so the whole page shares one lazily created analysis worker
([`SharedWorker.analysis`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/worker/SharedWorker.scala)):
`ProgramAnalyzer.shared` and the CodeMirror flowchart gutter use it through a
`SharedWorkerCache` (an `AsyncDataCache` with a capacity), which shares identical requests,
keeps recent results and retries failures. A stopped worker is replaced on the next request. Consumers ignore
results for outdated states.

Runs may not end, so a run is an [annotation](interaction-format.md#annotations) of the answer: the programming
exercises configure a [`ProgramTraceAnnotator`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala),
which converts and runs the program on a worker of its own (`ExecutionContextInformation.isolatedExecution(timeout)`)
that Stop or the annotator's `timeout` (default two minutes) terminates; a run past its limit is
recorded as failed with a reason saying so. Pyodide blocks its worker, so only terminating the worker can stop a
program. Programs run on request and, by default, after every change of at least MINOR importance; runs of earlier
answers continue and are recorded for them. Like gradings, an answer's completed run is recorded once: Run shows it
again for the unchanged answer and runs anew only after a stop or failure. At most three run at once per exercise;
another stops the oldest. The exercise's `FeedbackControl` owns the run; Eva's
program output tab ([`ProgrammingExecutionPanel`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgrammingExecutionPanel.scala))
only requests, stops and shows it through a
[`ProgramTraceSource`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramTraceSource.scala):

```scala
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.control.InteractionSignals.*

val feedback = fullInfo.interactions.feedback(exercise)
feedback.getOrCalculateAnnotation(ProgramTraceFormat, force = true) // Run: reuses a completed run of the same answer
feedback.getOrCalculateAnnotation(ProgramTraceFormat, force = true, AnnotationRequest.RunMain(entry.path)) // a chosen main
feedback.stopAnnotation(ProgramTraceFormat)                         // Stop
val trace = fullInfo.interactions.annotationSignal(exercise, ProgramTraceFormat) // running parts, else recorded
```

A run starts at a [main method](programming-conversions.md#main-methods): the requested one
(`AnnotationRequest.RunMain`), else the program's first (`ProgramTraceAnnotator.mainToRun`). The annotator passes it
as `ProgramAnalysisRequest.main`, so the Python it runs and the static turtle run start there
(`ProgrammingStateConverter.withEntry`); `ProgramTrace.main` records it, and with several mains the log starts with a
warning naming the one that ran. A recorded run answers only requests of its main, so Run after a chosen main runs the
first one again.

Specs replace `worker.js` with `LocalWorker`, which answers the same protocol through local execution clients.

## Run state

Run, the main methods' green flags and `EvaEditorContext.runMain` follow one
[`ProgramRunState`](../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/EvaEditor/program/ProgramRunState.scala)
of what a run executes: the answer as a forced commit of the editor's drafts writes it
(`EvaCommitControls.forcedAnswer`, computed in a Future), analysed by `ProgramAnalyzer`.

| State | When | Run and flags |
| --- | --- | --- |
| `Pending` | the forced commit is computed or its answer analysed | disabled, no reason |
| `Blocked` | the forced commit leaves drafts (`EvaCommitControls.forcedLeft`), or its answer has no Python form or holds text that cannot be read (Python, which runs as written, has a form even then) | disabled, greyed out; the reason (the definitions left, or the located unreadable/unsupported source by line) as console status, tooltip and description |
| `Runnable` | otherwise | enabled; a warning icon, tooltip and description list what running changes (a program other than Python runs as its Python conversion: `Analysed.running`) |

`ProgramRunState.entry` binds the state to Run and the class diagram's flags (disabled, tooltip `title`, a hidden
description behind `aria-describedby`, warning icon); the gutter flags get the same from `CodeMirrorEditor.RunFlag`
(their description as `aria-description`). All three carry the `run-entry` class, whose greyed-out disabled look is
defined once in `homepage/css/editors.css`.

For example, the console reads «Dieses Programm kann mit dem gemeinsamen Programmiermodell derzeit nicht ausgeführt
werden.» followed by «• Zeile 3: „turtle.forward(“ kann nicht gelesen werden: …», or, for a draft the commit leaves,
«Deine Änderungen können so nicht übernommen und ausgeführt werden, …» followed by «• Main.main(String[])».

## Console log

A run's result carries one ordered log of
[`ProgramLogEvent`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramLogEvent.scala)s
(`at`, `kind`, `message`); `RunPythonResult.stdout` and `stderr` are derived from it. The worker's
`PyodideCommandRuntime` is the one writer: Pyodide's standard output and error stream add `Output` and `Error`
entries as text arrives, and with `PythonTurtleCalls.Traced` the turtle stub of
[`PythonConsoleProgram`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/PythonConsoleProgram.scala)
adds a `Call` entry such as `Turtle -> forward(100)` through a JavaScript module, flushing both streams first so
the order holds. A profile hook also logs each call of a function the program defines, with its arguments: `square(100)`,
a method as `Box -> grow(3)` and a constructor as `Box(2)` (not special methods, generators, lambdas or comprehensions). Calls stop entering the log after `JobOutput.maxCalls`, marked once.

The log streams while the program runs: the runtime sends new entries as `ExecutionProgress` of the request,
which the annotator passes on as parts of its annotation. Python blocks the worker's event loop, so entries are sent as they are recorded
rather than on a timer: up to `JobOutput.reportsPerWindow` messages per window go out at once, so lines printed
before a long computation appear, and a printing loop sends batches. The saved
[`ProgramTrace`](../modules/core/shared/src/main/scala/it/evadid/vm/simulation/python/ProgramTrace.scala) keeps the
latest `ProgramTrace.maxEntries` entries and counts the omitted ones. The console shows output in its ink colour,
errors in red and calls in light grey, each call on its own line, a `…` line for omitted entries, and a failed run's
reason after its entries.

A failed run's reason is the program's error, not the clients that passed it on
([`ProgramTraceAnnotator.failed`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ProgramTraceAnnotator.scala)):
the failure's innermost cause (`SerializedException.rootCauseOf`, beneath the worker's `ExecutionClientPool`), of
which a Python traceback keeps only the frames of the program's code and the error, one per line
(`PythonConsoleProgram.programError`). Python runs as written, so its frames name the student's lines; other languages
run as converted Python, so their error stands alone. The full failure stays the reason's cause and is logged by the
worker.

```
  File "<workbook>", line 11, in <module>
  File "<workbook>", line 10, in main
NameError: name 'my_test' is not defined
```
