package it.evadid.vm.execution.unittest

import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult, runPython}
import it.evadid.vm.execution.python.{PythonConsoleProgram, PythonModuleStubs}
import it.evadid.vm.execution.{ProgramLogEntry, ProgramLogEvent, ProgramLogKind}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/** Runs worker Python requests in a local CPython, as the Pyodide worker does: the request context becomes
  * the globals, the value of a final expression is the result, and the program ([[RunPythonRequest.program]]) logs
  * its output, errors, traced calls, module calls and steps in order through the module the worker provides
  * ([[PythonConsoleProgram.traceModule]]). As in the worker, a failed run sends its log as progress before it fails
  * with the Python traceback. Packages are not supported.
  */
object CPythonRuntime {
  private val harness =
    s"""import ast, io, json, sys, traceback, types
payload = json.load(sys.stdin)
namespace = dict(payload["context"])
events = []
class Stream(io.TextIOBase):
    def __init__(self, kind):
        self.kind = kind
    def writable(self):
        return True
    def write(self, text):
        if text:
            events.append([self.kind, text])
        return len(text)
console = types.ModuleType("${PythonConsoleProgram.traceModule}")
console.call = lambda receiver, text: events.append(["Call", receiver, text])
console.module = lambda call: events.append(["Module", call])
console.step = lambda state: events.append(["Step", state])
sys.modules[console.__name__] = console
output = sys.stdout
sys.stdout, sys.stderr = Stream("Output"), Stream("Error")
value, error = None, None
try:
    tree = ast.parse(payload["code"], "<worker>", "exec")
    last = tree.body.pop() if tree.body and isinstance(tree.body[-1], ast.Expr) else None
    exec(compile(tree, "<worker>", "exec"), namespace)
    value = eval(compile(ast.Expression(last.value), "<worker>", "eval"), namespace) if last else None
except BaseException:
    error = traceback.format_exc()
finally:
    sys.stdout, sys.stderr = output, sys.__stderr__
output.write(json.dumps({"value": value, "events": events, "error": error}, allow_nan=False))
"""

  lazy val available: Boolean = Try(new ProcessBuilder("python3", "--version").start().waitFor() == 0).getOrElse(false)

  /** The result of `request`, or a failure with the Python traceback after its log went to `progress`. */
  def run(request: RunPythonRequest, progress: ExecutionProgress = ExecutionProgress.ignored): RunPythonResult = {
    require(request.packages.isEmpty, "Unsupported worker request")
    val script = Files.createTempFile("worker-harness", ".py")
    try {
      Files.writeString(script, harness)
      val process = new ProcessBuilder("python3", "-I", script.toString).redirectError(ProcessBuilder.Redirect.DISCARD).start()
      val input = ujson.write(ujson.Obj("code" -> request.program, "context" -> ujson.Obj.from(request.context)))
      process.getOutputStream.write(input.getBytes(UTF_8))
      process.getOutputStream.close()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      require(process.waitFor() == 0, "Python execution failed")
      val reply = ujson.read(output)
      val at = Instant.now()
      val log = reply("events").arr.toVector.flatMap(event => event.arr.toList match {
        case ujson.Str("Output") :: ujson.Str(text) :: Nil => Option.when(request.captureStdout)(ProgramLogEvent(at, ProgramLogKind.Output, text))
        case ujson.Str("Error") :: ujson.Str(text) :: Nil => Option.when(request.captureStderr)(ProgramLogEvent(at, ProgramLogKind.Error, text))
        case ujson.Str("Call") :: ujson.Str(receiver) :: ujson.Str(text) :: Nil =>
          Some(ProgramLogEvent(at, ProgramLogKind.Call, ProgramLogEntry.callMessage(receiver, text)))
        case ujson.Str("Module") :: ujson.Str(call) :: Nil => Some(ProgramLogEvent(at, PythonModuleStubs.entry(call)))
        case ujson.Str("Step") :: ujson.Str(state) :: Nil => Some(ProgramLogEvent(at, ProgramLogKind.Step, state))
        case other => throw IllegalStateException(s"Unknown log entry $other")
      })
      reply("error").strOpt match {
        case Some(traceback) =>
          progress.send(log)
          throw IllegalStateException(traceback)
        case None => RunPythonResult(reply("value"), log)
      }
    } finally Files.deleteIfExists(script)
  }

  def client(using ExecutionContext): ExecutionClient =
    runPython.toReportingLocalExecutionClient((request, _, progress) => Future(run(request, progress)))

  /** Runs programs as the worker's [[WorkerCommands.runProgram]] runs them, their Python in this CPython. */
  def programClient(using ExecutionContext): ExecutionClient =
    WorkerCommands.runProgram.toReportingLocalExecutionClient((request, _, progress) =>
      WorkerCommands.runningProgram(request)(job => Future(run(job, progress))))
}
