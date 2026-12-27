package it.evadid.vm.execution.python

import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ModuleInputs}


/** Runs a Python file with console-only turtle methods, restoring the interpreter's module afterward. */
object PythonConsoleProgram {
  /** The JavaScript module through which [[PythonTurtleCalls.Traced]] calls reach the run's log: its
    * `call(receiver, call)` records `receiver -> call` of the program's own code, or only `call` without a receiver;
    * `module(json)` records a call of a module's recording stub ([[PythonModuleStubs.Recorded]]); `step(json)` records
    * a [[it.evadid.vm.execution.ProgramLogKind.Step]] of a stepped run.
    */
  val traceModule = "_edusquirrel_console"

  /** `source` run as the program by the shared runtime ([[PythonRuntime]]) after `prelude`, the execution Python's
    * binding of the recording stubs ([[it.evadid.vm.conversion.ExecutionModule]]), within `limits`: their calls are
    * printed ([[PythonTurtleCalls.Logged]]) or entered into the run's log as typed module calls through [[traceModule]]
    * ([[PythonTurtleCalls.Traced]]). Traced runs that `recordCalls` also log each call of a function the program
    * defines, with its arguments, and stop after `limits.maxCalls` of them: `square(100)`, a method as `Box -> size(2)` (without `self`), a constructor as `Box(1)`. Special
    * methods other than constructors, generators, coroutines, lambdas and comprehensions are not logged. A stepped run
    * (traced only, at most `steps` steps) also logs each line of the program before it runs as a
    * [[it.evadid.vm.execution.ProgramLogKind.Step]] ([[ProgramStep]]: the line and the program's calls with their
    * variables), counts the lines against `limits.maxSteps` and is stopped before a step beyond `steps`. When it ends,
    * also by an error, it logs its final state as a last step ([[ProgramStep.ended]]): at the line of the step before
    * it, with the calls the error left, or the module's variables. Any run counts what it writes and the calls it
    * records against `limits`. Reads of a module answer from `inputs`. The job's value is how the run ended
    * ([[outcome]]).
    */
  def wrap(source: String, prelude: String, calls: PythonTurtleCalls, limits: ExecutionLimits, steps: Option[Int] = None,
      recordCalls: Boolean = false, inputs: ModuleInputs = ModuleInputs.none): String = {
    require(calls != PythonTurtleCalls.Native, "Native turtle calls run the source as written")
    require(steps.isEmpty || calls == PythonTurtleCalls.Traced, "Steps enter the log of traced runs")
    require(steps.forall(_ > 0), "A stepped run runs at least one step")
    val report = if calls == PythonTurtleCalls.Traced then s"runtime.Streamed(__import__(${ujson.Str(traceModule).render()}), ${if recordCalls then "True" else "False"})" else "runtime.Printed()"
    s"""def __edusquirrel_run_program():
       |${PythonRuntime.bound("runtime", "    ")}
       |    run = runtime.Run(${ujson.Str(prelude).render()}, ${PythonRuntime.budget("runtime", limits)}, $report,
       |                      steps=${steps.fold("None")(_.toString)}, lines=False, inputs=${inputs.python})
       |    return run.main(${ujson.Str(source).render()})
       |__edusquirrel_run_program()
       |""".stripMargin
  }

  /** How a [[wrap]]ped run ended, from the job's value: completed, past its limits, or failed with the traceback Python
    * prints ([[programError]] reads what concerns the program).
    */
  def outcome(value: ujson.Value): ExecutionOutcome = value("outcome").str match {
    case "Completed" => ExecutionOutcome.Completed
    case "LimitExceeded" => ExecutionOutcome.LimitExceeded
    case "Failed" => ExecutionOutcome.Failed(value("error").str)
    case other => throw IllegalArgumentException(s"Unknown outcome $other")
  }

  /** What the error of a [[wrap]]ped run, a traceback as Python prints it, says about the program: with `frames`, the
    * frames of the program's code ([[PythonRuntime.programFile]]) with the lines Python prints below them, then the error, one per
    * line. The interpreter's and the wrapper's frames and the traceback headers are dropped; chained errors keep the
    * line Python puts between them. `None` when `traceback` holds no traceback.
    */
  def programError(traceback: String, frames: Boolean): Option[String] = {
    val header = "Traceback (most recent call last):"
    val lines = traceback.linesIterator.toVector
    Option.when(lines.exists(_.contains(header))) {
      val kept = lines.foldLeft((TracebackPart.Before: TracebackPart, Vector.empty[String])) { case ((part, kept), line) =>
        // Tracebacks of exception groups indent their lines behind `|` margins.
        val margin = line.takeWhile(c => c == ' ' || c == '|').length
        val content = line.drop(margin)
        part match {
          case _ if line.contains(header) => (TracebackPart.Frame(shown = false, margin = Int.MaxValue), kept)
          case TracebackPart.Before => (part, kept)
          case _: TracebackPart.Frame if content.startsWith("File \"") =>
            val shown = frames && content.startsWith(s"File \"${PythonRuntime.programFile}\"")
            (TracebackPart.Frame(shown, margin), if shown then kept :+ line else kept)
          case TracebackPart.Frame(shown, frameMargin) if margin > frameMargin || content.startsWith("[Previous line repeated") =>
            (part, if shown then kept :+ line else kept)
          case _ => (TracebackPart.Error, kept :+ line)
        }
      }._2
      kept.dropWhile(_.isBlank).reverse.dropWhile(_.isBlank).reverse.mkString("\n")
    }
  }

  /** Where a line of a traceback is ([[programError]]): before it; in a frame, shown or not, which the lines indented
    * beyond its `margin` belong to; or in the error.
    */
  private enum TracebackPart {
    case Before
    case Frame(shown: Boolean, margin: Int)
    case Error
  }
}
