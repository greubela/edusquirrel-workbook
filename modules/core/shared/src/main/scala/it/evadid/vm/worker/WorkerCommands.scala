package it.evadid.vm.worker

import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.execution.python.{PythonConsoleProgram, PythonTurtleCalls}
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramFile, ProgramLogEvent, ProgramLogKind}
import upickle.default.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.ProgrammingState
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.execution.{ModuleInputs, ProgramEntry, ProgramRecording, ProgramRunRequest, RunnableProgram}

/** DOM-independent program jobs supported by the workbook worker. */
object WorkerCommands {
  case class HealthRequest() derives ReadWriter

  case class HealthResult(service: String, commands: Seq[String]) derives ReadWriter

  /** Asks the worker to load its Python interpreter now, while the page is idle, rather than for its first job. */
  case class LoadPythonRequest() derives ReadWriter

  case class ParseSnapXmlRequest(xml: String, tag: String) derives ReadWriter

  /** A program to analyse; its library calls bind to its own dependencies. `run` is the run it carries, by
    * default the one from the program's first main method ([[it.evadid.vm.analysis.ProgramAnalysis.of]]).
    */
  case class ProgramAnalysisRequest(state: ProgrammingState,
      run: ProgramRunRequest = ProgramRunRequest()) derives ReadWriter

  /** A program and the languages whose conversion of it to analyse; with `normalize`, also what normalizing it changes. */
  case class ConversionAnalysisRequest(state: ProgrammingState,
      targets: Seq[AppLanguage.ProgrammingLanguage], normalize: Boolean = false) derives ReadWriter

  /** A source to chart in a language, read as a program depending on `dependencies` ([[FlowchartGutter.of]]). */
  case class FlowchartRequest(language: AppLanguage.ProgrammingLanguage, source: String,
      dependencies: Set[BeDependency] = Set.empty) derives ReadWriter

  /** A Python job in fresh globals holding `context`; modules it imports stay loaded for later jobs. With native
    * turtle calls it runs `code`. With traced turtle calls it runs a program's `files` within `limits` after `prelude`,
    * the binding of its recording stubs ([[it.evadid.vm.conversion.ExecutionModule]]), then the `call` of a run that
    * starts at one, its function named as the files call it; the job's value is how it ended; a run also logs the states its `recording` asks for
    * ([[it.evadid.vm.execution.python.PythonConsoleProgram.wrap]]); its modules' reads answer from `inputs`.
    */
  case class RunPythonRequest(code: String = "", context: Map[String, ujson.Value] = Map.empty, packages: Seq[String] = Nil,
      captureStdout: Boolean = true, captureStderr: Boolean = true,
      turtleCalls: PythonTurtleCalls = PythonTurtleCalls.Native, files: Vector[ProgramFile] = Vector.empty,
      recording: ProgramRecording = ProgramRecording.Log, prelude: String = "",
      limits: ExecutionLimits = ExecutionLimits(), recordCalls: Boolean = false, inputs: ModuleInputs = ModuleInputs.none,
      randomSeed: Option[Int] = None, call: Option[ProgramEntry.Call] = None) derives ReadWriter {
    /** The Python that runs: `code` as written for native turtle calls, else the files wrapped ([[PythonConsoleProgram.wrap]]). */
    def program: String = turtleCalls match {
      case PythonTurtleCalls.Native => code
      case PythonTurtleCalls.Traced => PythonConsoleProgram.wrap(files, prelude, limits, recording, recordCalls, inputs, randomSeed, call)
    }

    /** The Python as written whose imports the job loads packages for: `code`, or the program's files. */
    def written: Seq[String] = turtleCalls match {
      case PythonTurtleCalls.Native => Seq(code)
      case PythonTurtleCalls.Traced => files.map(_.text)
    }
  }

  /** A program to run in Pyodide as `run` asks, with traced turtle calls, recording the states the
    * request asks for ([[PythonConsoleProgram.wrap]]).
    */
  case class RunProgramRequest(state: ProgrammingState, run: ProgramRunRequest) derives ReadWriter {
    /** The Python job that runs it: the program prepared from `run`'s entry as execution Python
      * ([[RunnableProgram.execution]]), or why it cannot run.
      */
    def python: Either[String, RunPythonRequest] = {
      val runnable = RunnableProgram.of(state, run.entry)
      for {
        module <- runnable.execution
        call <- runnable.pythonCall
      } yield RunPythonRequest(files = module.files, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced,
        recording = run.recording, limits = run.limits, recordCalls = run.recordCalls,
        inputs = run.inputs, randomSeed = run.randomSeed, call = call)
    }
  }

  /** How a [[RunProgramRequest]] ran: it could not start, or it ran with `log` and ended with `outcome`, a program's
    * error as the traceback Python prints ([[PythonConsoleProgram.outcome]]).
    */
  enum RunProgramResult derives ReadWriter {
    case Unrunnable(reason: String)
    case Ran(log: Seq[ProgramLogEvent], outcome: ExecutionOutcome)
  }

  /** `log` holds the run's console entries in order: what it printed, its error stream and traced calls. */
  case class RunPythonResult(value: ujson.Value, log: Seq[ProgramLogEvent]) derives ReadWriter {
    def stdout: String = ProgramLogEvent.text(log, ProgramLogKind.Output)

    def stderr: String = ProgramLogEvent.text(log, ProgramLogKind.Error)
  }

  lazy val health = ExecutionCommandFactory[HealthRequest, HealthResult]("worker.health")
  lazy val parseSnapXml = ExecutionCommandFactory[ParseSnapXmlRequest, Seq[SnapScalaModel.Element]]("worker.parseSnapXml")
  /** Static analysis of a program through the shared BeExpression, off the page thread. */
  lazy val programAnalysis = ExecutionCommandFactory[ProgramAnalysisRequest, ProgramAnalysis]("worker.programAnalysis")
  /** What converting a program to other languages changes ([[it.evadid.vm.conversion.ProgrammingStateConverter.conversionAnalysis]]),
    * off the page thread.
    */
  lazy val conversionAnalysis = ExecutionCommandFactory[ConversionAnalysisRequest, ConversionAnalysis](
    "worker.conversionAnalysis")
  /** The flowchart gutter of a source in a language ([[FlowchartGutter.of]]). */
  lazy val flowchart = ExecutionCommandFactory[FlowchartRequest, FlowchartGutter.Chart]("worker.flowchart")
  /** A Python job on a shared worker, which is stopped after [[ExecutionLimits.shared]]; a run of its own brings its
    * own worker and limit ([[it.evadid.workbook.interactions.programming.forms.ProgramWorkers.isolated]]).
    */
  lazy val runPython = ExecutionCommandFactory[RunPythonRequest, RunPythonResult]("worker.runPython", timeLimit = sharedRunLimit,
    privacyFilter = Some { payload =>
      val fields = payload.objOpt
      val length = fields.flatMap(_.get("code")).flatMap(_.strOpt).filter(_ != null).map(_.length)
        .orElse(fields.filter(_.get("redacted").contains(ujson.Bool(true)))
          .flatMap(_.get("codeLength")).flatMap(_.numOpt).filter(n => n >= 0 && n <= Int.MaxValue && n % 1 == 0).map(_.toInt))
      ujson.Obj("redacted" -> true, "codeLength" -> length.fold[ujson.Value](ujson.Null)(ujson.Num(_)))
    })

  /** Loads the worker's Python interpreter ([[LoadPythonRequest]]); it answers whether it loaded. */
  lazy val loadPython = ExecutionCommandFactory[LoadPythonRequest, Boolean]("worker.loadPython")

  /** A program run in Pyodide from its state ([[RunProgramRequest]]): prepared and run on the worker in one job. */
  lazy val runProgram = ExecutionCommandFactory[RunProgramRequest, RunProgramResult]("worker.runProgram", timeLimit = sharedRunLimit)

  private def sharedRunLimit: FiniteDuration = ExecutionLimits.shared.maxSeconds.seconds

  /** Runs `request` with `python`, which runs a Python job: the one way a [[runProgram]] job runs. */
  def runningProgram(request: RunProgramRequest)(python: RunPythonRequest => Future[RunPythonResult])
    (using ExecutionContext): Future[RunProgramResult] =
    request.python.fold(reason => Future.successful(RunProgramResult.Unrunnable(reason)),
      job => python(job).map(result => RunProgramResult.Ran(result.log, PythonConsoleProgram.outcome(result.value))))

  /** The program jobs; the worker also calculates QR codes ([[it.evadid.workbook.registry.Commands.worker]]). */
  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(health, parseSnapXml, flowchart, programAnalysis, conversionAnalysis) ++ python

  /** The jobs that need Pyodide: only workers that load it take them ([[it.evadid.workbook.registry.WorkerConfig]]). */
  lazy val python: Seq[ExecutionCommandFactory[?, ?]] = Seq(loadPython, runPython, runProgram)
}
