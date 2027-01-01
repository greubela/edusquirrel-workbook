package it.evadid.worker

import it.evadid.core.util.io.JsonText
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.vm.worker.WorkerCommands.*
import it.evadid.core.util.logging.Logger
import it.evadid.facades.{Pyodide, PyodideRuntime}
import it.evadid.vm.execution.python.{PythonConsoleProgram, PythonTurtleCalls}
import it.evadid.vm.execution.ProgramLogKind
import it.evadid.vm.execution.robot.RobotBridge
import it.evadid.vm.execution.turtle.TurtleBridge
import java.time.Instant
import it.evadid.worker.PyodideRuntimeState.JobOutput
import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.Try

/** One lazy interpreter per worker; only Python jobs are serialized, including initialization. */
object PyodideCommandRuntime {
  private given ExecutionContext = ExecutionContext.global

  private val state = State(PyodideRuntimeState.initial)
  // Jobs are serialized. Retained Python imports must keep writing into the current job’s output.
  private val output = State(JobOutput.empty)

  /** Runs `request` after earlier jobs; new log entries go to `progress` while it runs, in batches. The worker is
    * single-threaded, so reading and replacing the job chain cannot interleave.
    */
  def run(request: RunPythonRequest, logger: Logger, progress: ExecutionProgress = ExecutionProgress.ignored): Future[RunPythonResult] = {
    val (next, result) = state.now().enqueue(() => execute(request, logger, progress))
    state.set(next)
    result
  }

  /** Loads the interpreter as a job of its own, so that later jobs need not wait for it; whether it loaded. It reports
    * no start ([[ExecutionProgress.started]]): loading is no work a time limit bounds.
    */
  def prepare(): Future[Boolean] = {
    val (next, result) = state.now().enqueue(() => load().map(_ => true))
    state.set(next)
    result
  }

  /** The interpreter, loaded by the first job; jobs run one at a time, so no other job loads meanwhile. Loading registers
    * the robot's and the turtle's bridge ([[RobotBridge]], [[TurtleBridge]]), pure functions every job shares.
    */
  private def load(): Future[PyodideRuntime] = state.now().runtime.fold(
    Pyodide.createInstance().map { runtime =>
      val apply: js.Function2[String, String, String] = (world, operation) => RobotBridge(world, operation)
      runtime.registerJsModule(RobotBridge.module, js.Dictionary[js.Any](RobotBridge.function -> apply))
      val answer: js.Function3[String, String, String, String] = (turtle, calls, query) => TurtleBridge(turtle, calls, query)
      runtime.registerJsModule(TurtleBridge.module, js.Dictionary[js.Any](TurtleBridge.function -> answer))
      state.update(_.copy(runtime = Some(runtime)))
      runtime
    })(Future.successful)

  private def json(value: js.Any): ujson.Value = {
    if (!isDefined(value)) ujson.Null
    else {
      val encoded = js.JSON.stringify(value, ((_: String, item: js.Any) => {
        // Pyodide turns Python None into undefined. Keep it as JSON null so object keys survive.
        if (js.isUndefined(item)) null
        else {
          if (js.typeOf(item) == "number")
            require(item.asInstanceOf[Double].isFinite, "Python result contains a non-finite number")
          if (item != null && js.typeOf(item) == "object") {
            val tag = js.Dynamic.global.Object.prototype.selectDynamic("toString").call(item).asInstanceOf[String]
            require(tag != "[object Set]" && tag != "[object Map]", "Python result must use JSON-compatible objects and lists")
          }
          item
        }
      }): js.Function2[String, js.Any, js.Any])
      require(!js.isUndefined(encoded), "Python result is not JSON serializable")
      JsonText.parse(encoded)
    }
  }

  // Pyodide needs undefined for None and Map for arbitrary dictionary keys.
  private def pythonContextValue(value: ujson.Value): js.Any = value match {
    case ujson.Null => js.undefined
    case ujson.Str(text) => text
    case ujson.Num(number) =>
      require(number.isFinite, "Python context contains a non-finite number")
      number
    case ujson.Bool(flag) => flag
    case ujson.Arr(values) => values.map(pythonContextValue).toJSArray
    case ujson.Obj(fields) =>
      new js.Map[String, js.Any](fields.toList.map { (key, value) =>
        js.Tuple2(key, pythonContextValue(value))
      }.toJSArray)
  }

  private def isDefined(value: js.Any): Boolean = value != null && !js.isUndefined(value)

  /** A Pyodide proxy for a Python object; it must be converted to plain JavaScript and destroyed. */
  private def isPyProxy(value: js.Any): Boolean =
    isDefined(value) && js.typeOf(value.asInstanceOf[js.Dynamic].toJs) == "function"

  private def proxyToJs(value: js.Any): js.Any = value.asInstanceOf[js.Dynamic].toJs(
    js.Dynamic.literal(dict_converter = js.Dynamic.global.Object.fromEntries, create_pyproxies = false))

  private def newDecoder(): js.Dynamic = js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)("utf-8")

  /** Pyodide output stream that streams decoded text to `append` only when `capture` is set. */
  private def outputStream(capture: Boolean, decoder: js.Dynamic)(append: String => Unit): js.Object =
    js.Dynamic.literal(write = ((bytes: js.typedarray.Uint8Array) => {
      if (capture) append(decoder.decode(bytes, js.Dynamic.literal(stream = true)).asInstanceOf[String])
      bytes.length
    }): js.Function1[js.typedarray.Uint8Array, Int])

  /** The module [[PythonConsoleProgram]] traces calls through; each call enters this job's log and progress.
    * Python caches imported modules, so the previous job's module is dropped first: its function reports to that
    * job's request.
    */
  private def registerTraceModule(pyodide: PyodideRuntime, record: (JobOutput => JobOutput) => Unit): Unit = {
    val call: js.Function2[String, String, Unit] = (receiver, text) => record(_.withCall(Instant.now(), receiver, text))
    val module: js.Function1[String, Unit] = json => record(_.withModule(Instant.now(), json))
    val step: js.Function1[String, Unit] = state => record(_.withStep(Instant.now(), state))
    pyodide.runPython(s"import sys; sys.modules.pop('${PythonConsoleProgram.traceModule}', None)")
    pyodide.registerJsModule(PythonConsoleProgram.traceModule, js.Dictionary[js.Any]("call" -> call, "module" -> module, "step" -> step))
  }

  /** Fresh globals holding the request's context; the job destroys them when it ends. */
  private def globalsFor(pyodide: PyodideRuntime, request: RunPythonRequest): js.Dynamic = {
    val globals = pyodide.runPython("dict()").asInstanceOf[js.Dynamic]
    request.context.foreach { (key, value) =>
      val converted = pyodide.toPy(pythonContextValue(value))
      try globals.set(key, converted)
      finally if (isDefined(converted) && js.typeOf(converted.destroy) == "function") converted.destroy()
    }
    globals
  }

  /** Routes Pyodide's streams into the job's log; the returned function flushes both decoders into it. */
  private def captureOutput(pyodide: PyodideRuntime, request: RunPythonRequest, record: (JobOutput => JobOutput) => Unit): () => Unit = {
    val stdoutDecoder = newDecoder()
    val stderrDecoder = newDecoder()
    pyodide.setStdout(outputStream(request.captureStdout, stdoutDecoder)(text => record(_.withStdout(Instant.now(), text))))
    pyodide.setStderr(outputStream(request.captureStderr, stderrDecoder)(text => record(_.withStderr(Instant.now(), text))))
    () => {
      Try(pyodide.runPython("import sys; sys.stdout.flush(); sys.stderr.flush()"))
      val at = Instant.now()
      record(_.withStdout(at, stdoutDecoder.decode().asInstanceOf[String]).withStderr(at, stderrDecoder.decode().asInstanceOf[String]))
    }
  }

  /** Sends the log entries that are due ([[JobOutput.dueReport]]). Python blocks the worker's event loop, so entries
    * are sent as they are recorded, not on a timer; `force` sends the rest when the job ends.
    */
  private def report(progress: ExecutionProgress, force: Boolean): Unit = {
    val now = Instant.now()
    output.now().dueReport(now, force).foreach { entries =>
      output.update(_.markReported(now))
      progress.send(entries)
    }
  }

  private def execute(request: RunPythonRequest, logger: Logger, progress: ExecutionProgress): Future[RunPythonResult] =
    load().flatMap { pyodide =>
      output.set(JobOutput.empty)

      def record(change: JobOutput => JobOutput): Unit = {
        output.update(change)
        report(progress, force = false)
      }

      // The job starts once the interpreter is loaded and earlier jobs are done: its time limit counts from here.
      progress.started()
      val flushOutput = captureOutput(pyodide, request, record)
      val globals = globalsFor(pyodide, request)
      if request.turtleCalls == PythonTurtleCalls.Traced then registerTraceModule(pyodide, record)
      evaluate(pyodide, request, globals)
        .map { value =>
          flushOutput()
          report(progress, force = true)
          result(value, output.now())
        }.recoverWith { case error =>
          flushOutput()
          // A failed job has no result: the receiver keeps the log only from progress.
          report(progress, force = true)
          output.now().log.foreach(event => if event.kind == ProgramLogKind.Error then logger.logError(event.message) else logger.logInfo(event.message))
          Future.failed(error)
        }.andThen(_ => globals.destroy())
    }

  private def evaluate(pyodide: PyodideRuntime, request: RunPythonRequest, globals: js.Dynamic): Future[js.Any] = {
    val prepared = if (request.packages.isEmpty) Future.successful(())
    else pyodide.loadPackage(request.packages.toJSArray).toFuture.map(_ => ())
    request.written.foldLeft(prepared)((loaded, text) => loaded.flatMap(_ => pyodide.loadPackagesFromImports(text).toFuture.map(_ => ())))
      .flatMap(_ => pyodide.runPythonAsync(request.program, js.Dynamic.literal(globals = globals)).toFuture)
  }

  private def result(value: js.Any, output: JobOutput): RunPythonResult = {
    val isProxy = isPyProxy(value)
    try {
      val converted = if (isProxy) proxyToJs(value) else value
      RunPythonResult(json(converted), output.log)
    } finally if (isProxy) value.asInstanceOf[js.Dynamic].destroy()
  }
}
