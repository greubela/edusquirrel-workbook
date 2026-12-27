package it.evadid.vm.worker

import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.vm.execution.python.{PythonConsoleProgram, PythonTurtleCalls}
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramExecutionRecord, ProgramLogEvent, ProgramLogKind}
import upickle.default.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.datastructures.language.AppLanguage.Python
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.{ModuleInputs, ProgramRunRequest, RunnableProgram}

/** DOM-independent program jobs supported by the workbook worker. */
object WorkerCommands {
  case class HealthRequest() derives ReadWriter

  case class HealthResult(service: String, commands: Seq[String]) derives ReadWriter

  case class ParseSnapXmlRequest(xml: String, tag: String) derives ReadWriter

  /** A program to analyse; its library calls bind to its own dependencies. `main` names the main method a run starts
    * at, by default the program's first one ([[it.evadid.vm.conversion.ProgrammingStateConverter.withEntry]]).
    */
  case class ProgramAnalysisRequest(state: ProgrammingState,
      main: Option[StructurePath] = None) derives ReadWriter

  /** A program and the languages whose conversion of it to analyse; with `normalize`, also what normalizing it changes. */
  case class ConversionAnalysisRequest(state: ProgrammingState,
      targets: Seq[AppLanguage.ProgrammingLanguage], normalize: Boolean = false) derives ReadWriter

  /** A source to chart in a language, read as a program depending on `dependencies` ([[FlowchartGutter.of]]). */
  case class FlowchartRequest(language: AppLanguage.ProgrammingLanguage, source: String,
      dependencies: Set[BeDependency] = Set.empty) derives ReadWriter

  /** `code` runs in fresh globals holding `context`; modules it imports stay loaded for later jobs. With logged or
    * traced turtle calls, it runs as a program within `limits` after `prelude`, the binding of its recording stubs
    * ([[it.evadid.vm.conversion.ExecutionModule]]), and the job's value is how it ended; a run with traced turtle calls
    * and at most `steps` steps also logs each line it runs ([[it.evadid.vm.execution.python.PythonConsoleProgram.wrap]]);
    * its modules' reads answer from `inputs`.
    */
  case class RunPythonRequest(code: String, context: Map[String, ujson.Value] = Map.empty, packages: Seq[String] = Nil,
      captureStdout: Boolean = true, captureStderr: Boolean = true,
      turtleCalls: PythonTurtleCalls = PythonTurtleCalls.Native, steps: Option[Int] = None, prelude: String = "",
      limits: ExecutionLimits = ExecutionLimits(), recordCalls: Boolean = false, inputs: ModuleInputs = ModuleInputs.none) derives ReadWriter {
    /** The Python that runs: `code` as written for native turtle calls, else wrapped ([[PythonConsoleProgram.wrap]]). */
    def program: String = turtleCalls match {
      case PythonTurtleCalls.Native => code
      case calls => PythonConsoleProgram.wrap(code, prelude, calls, limits, steps, recordCalls, inputs)
    }
  }

  /** A program to run in Pyodide as `run` asks, with traced turtle calls, recording each line it runs up to its limit
    * when the request records steps ([[PythonConsoleProgram.wrap]]).
    */
  case class RunProgramRequest(state: ProgrammingState, run: ProgramRunRequest) derives ReadWriter {
    /** The Python job that runs it: the program prepared from `run`'s entry as execution Python
      * ([[RunnableProgram.execution]]), or why it cannot run.
      */
    def python: Either[String, RunPythonRequest] = RunnableProgram.of(state, run.entry).execution
      .map(module => RunPythonRequest(module.source, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced,
        steps = Option.when(run.recordSteps)(run.limits.maxRecordedSteps), limits = run.limits, recordCalls = run.recordCalls,
        inputs = run.inputs))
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
  lazy val runPython = ExecutionCommandFactory[RunPythonRequest, RunPythonResult]("worker.runPython",
    privacyFilter = Some { payload =>
      val fields = payload.objOpt
      val length = fields.flatMap(_.get("code")).flatMap(_.strOpt).filter(_ != null).map(_.length)
        .orElse(fields.filter(_.get("redacted").contains(ujson.Bool(true)))
          .flatMap(_.get("codeLength")).flatMap(_.numOpt).filter(n => n >= 0 && n <= Int.MaxValue && n % 1 == 0).map(_.toInt))
      ujson.Obj("redacted" -> true, "codeLength" -> length.fold[ujson.Value](ujson.Null)(ujson.Num(_)))
    })

  /** A program run in Pyodide from its state ([[RunProgramRequest]]): prepared and run on the worker in one job. */
  lazy val runProgram = ExecutionCommandFactory[RunProgramRequest, RunProgramResult]("worker.runProgram")

  /** Runs `request` with `python`, which runs a Python job: the one way a [[runProgram]] job runs. */
  def runningProgram(request: RunProgramRequest)(python: RunPythonRequest => Future[RunPythonResult])
      (using ExecutionContext): Future[RunProgramResult] =
    request.python.fold(reason => Future.successful(RunProgramResult.Unrunnable(reason)),
      job => python(job).map(result => RunProgramResult.Ran(result.log, PythonConsoleProgram.outcome(result.value))))

  /** Runs a Python program of one module on the supplied worker client, printing its stdout and stderr on the console;
    * another program fails, as the worker runs one Python text, and so does a run that does not complete. Turtle
    * operations print their calls; they do not create a drawing window.
    */
  def runProgram(state: ProgrammingStateTextBased)(using client: ExecutionClient, ec: ExecutionContext): Future[RunPythonResult] =
    state.singleModules match {
      case Vector(only) if only.associatedLanguage == Python =>
        val module = ProgrammingStateConverter.executionModule(only.text).orThrow
        runPython.sendCommandTo(client, RunPythonRequest(module.source, turtleCalls = PythonTurtleCalls.Logged, prelude = module.prelude),
          Some(BasicLogger())).map { reply =>
          print(reply.result.stdout)
          Console.err.print(reply.result.stderr)
          ProgramExecutionRecord.failure(PythonConsoleProgram.outcome(reply.result.value)).foreach(failure => throw IllegalStateException(failure))
          reply.result
        }
      case _ => Future.failed(UnsupportedOperationException("Only a Python program of one module runs directly."))
    }

  /** The program jobs; the worker also calculates QR codes ([[it.evadid.workbook.registry.Commands.worker]]). */
  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(health, parseSnapXml, flowchart, programAnalysis, conversionAnalysis,
    runPython, runProgram)
}
