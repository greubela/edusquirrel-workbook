package it.evadid.vm.execution.python

import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ModuleInputs, ProgramEntry, ProgramFile, ProgramRecording}


/** Runs a program's Python files with console-only turtle methods, restoring the interpreter's module afterward. */
object PythonConsoleProgram {
  /** The JavaScript module through which [[PythonTurtleCalls.Traced]] calls reach the run's log: its
    * `call(receiver, call)` records `receiver -> call` of the program's own code, or only `call` without a receiver;
    * `module(json)` records a call of a module's recording stub ([[PythonModuleStubs.Recorded]]); `step(json)` records
    * a [[it.evadid.vm.execution.ProgramLogKind.Step]] of a stepped run.
    */
  val traceModule = "_edusquirrel_console"

  /** The program's `files` run in order in one namespace by the shared runtime ([[PythonRuntime]]) after `prelude`, the execution Python's
    * binding of the recording stubs ([[it.evadid.vm.conversion.ExecutionModule]]), within `limits`: their calls are
    * entered into the run's log as typed module calls through [[traceModule]] ([[PythonTurtleCalls.Traced]]). Runs
    * that `recordCalls` also log each call of a function the program
    * defines, with its arguments, and stop after `limits.maxCalls` of them: `square(100)`, a method as `Box -> size(2)` (without `self`), a constructor as `Box(1)`. Special
    * methods other than constructors, generators, coroutines, lambdas and comprehensions are not logged. A run `recording` steps
    * also logs each line of the program before it runs as a
    * [[it.evadid.vm.execution.ProgramLogKind.Step]] ([[ProgramStep]]: the file and line and the program's calls with their
    * variables), counts the lines against `limits.maxSteps` and is stopped before a step beyond `limits.maxRecordedSteps`. When it ends,
    * also by an error, it logs its final state as a last step ([[ProgramStep.ended]]): at the line of the step before
    * it, with the calls the error left, or the module's variables; a run recording only its end logs that step alone, at the program's last line. With a
    * `randomSeed` the program's random numbers are the same in each run. Any run counts what it writes and the calls it
    * records against `limits`. Reads of a module answer from `inputs`. A run with a `call` calls that function after the files. The job's value is how the run ended
    * ([[outcome]]).
    */
  def wrap(files: Vector[ProgramFile], prelude: String, limits: ExecutionLimits, recording: ProgramRecording = ProgramRecording.Log,
      recordCalls: Boolean = false, inputs: ModuleInputs = ModuleInputs.none, randomSeed: Option[Int] = None, call: Option[ProgramEntry.Call] = None): String = {
    val steps = if recording == ProgramRecording.Steps then limits.maxRecordedSteps.toString else "None"
    val report = s"runtime.Streamed(__import__(${ujson.Str(traceModule).render()}), ${if recordCalls then "True" else "False"})"
    s"""def __edusquirrel_run_program():
       |${PythonRuntime.bound("runtime", "    ")}
       |    run = runtime.Run(${ujson.Str(prelude).render()}, ${PythonRuntime.budget("runtime", limits)}, $report,
       |                      steps=$steps, lines=False, inputs=${inputs.python},
       |                      end=${if recording == ProgramRecording.End then "True" else "False"}, seed=${randomSeed.fold("None")(_.toString)})
       |    return run.main(${PythonRuntime.files(files)}, ${PythonRuntime.call(call)})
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

  /** What the error of a [[wrap]]ped run, a traceback as Python prints it, says about the program: the frames of the
    * program's `files` that are the student's ([[it.evadid.vm.execution.RunnableProgram.writtenFiles]], none for a
    * converted program) with the lines Python prints below them, then the error, one per
    * line. The interpreter's and the wrapper's frames and the traceback headers are dropped; chained errors keep the
    * line Python puts between them. `None` when `traceback` holds no traceback.
    */
  def programError(traceback: String, files: Set[String]): Option[String] = {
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
            val shown = files.exists(file => content.startsWith(s"File \"$file\""))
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
