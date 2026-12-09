package it.evadid.distribution.commandTypes

import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.core.datastructures.vectorShapes.renderer.FlowchartGutter
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.workbook.interactions.qr.{QrCode, QrErrorCorrection}
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind}
import upickle.default.*

/** DOM-independent jobs supported by the workbook worker. */
object WorkerCommands {
  case class HealthRequest() derives ReadWriter
  case class HealthResult(service: String, commands: Seq[String]) derives ReadWriter
  case class ParseSnapXmlRequest(xml: String, tag: String) derives ReadWriter
  /** A program to analyse; its library calls bind to its own dependencies. `main` names the main method a run starts
    * at, by default the program's first one ([[it.evadid.vm.conversion.ProgrammingStateConverter.withEntry]]).
    */
  case class ProgramAnalysisRequest(state: it.evadid.workbook.interactions.programming.state.ProgrammingState,
      main: Option[it.evadid.vm.conversion.layer.StructurePath] = None) derives ReadWriter
  /** A program and the languages whose conversion of it to analyse. */
  case class ConversionAnalysisRequest(state: it.evadid.workbook.interactions.programming.state.ProgrammingState,
      targets: Seq[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage]) derives ReadWriter
  /** A source to chart in a language, read as a program depending on `dependencies` ([[FlowchartGutter.of]]). */
  case class FlowchartRequest(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage, source: String,
      dependencies: Set[BeDependency] = Set.empty) derives ReadWriter
  case class CalculateQrCodeRequest(text: String, errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
                                    version: Option[Int] = None, mask: Option[Int] = None) derives ReadWriter
  case class CalculateQrCodeResult(code: QrCode, modules: Vector[Vector[Boolean]]) derives ReadWriter
  case class RunPythonRequest(code: String, context: Map[String, ujson.Value] = Map.empty,
      callbacks: Map[String, Seq[String]] = Map.empty, packages: Seq[String] = Nil,
      resetGlobals: Boolean = true, captureStdout: Boolean = true, captureStderr: Boolean = true,
      turtleCalls: it.evadid.vm.simulation.python.PythonTurtleCalls = it.evadid.vm.simulation.python.PythonTurtleCalls.Native) derives ReadWriter
  case class PythonCallback(module: String, method: String, args: Seq[ujson.Value]) derives ReadWriter
  /** `log` holds the run's console entries in order: what it printed, its error stream and traced calls. */
  case class RunPythonResult(value: ujson.Value, log: Seq[ProgramLogEvent],
      callbackOps: Seq[PythonCallback]) derives ReadWriter {
    def stdout: String = ProgramLogEvent.text(log, ProgramLogKind.Output)
    def stderr: String = ProgramLogEvent.text(log, ProgramLogKind.Error)
  }
  lazy val health = ExecutionCommandFactory[HealthRequest, HealthResult]("worker.health")
  lazy val parseSnapXml = ExecutionCommandFactory[ParseSnapXmlRequest, Seq[SnapScalaModel.Element]]("worker.parseSnapXml")
  /** Static analysis of a program through the shared BeExpression, off the page thread. */
  lazy val programAnalysis = ExecutionCommandFactory[ProgramAnalysisRequest, it.evadid.vm.analysis.ProgramAnalysis]("worker.programAnalysis")
  /** What converting a program to other languages changes ([[it.evadid.vm.conversion.ProgrammingStateConverter.conversionAnalysis]]),
    * off the page thread.
    */
  lazy val conversionAnalysis = ExecutionCommandFactory[ConversionAnalysisRequest, it.evadid.vm.conversion.ConversionAnalysis](
    "worker.conversionAnalysis")
  /** The flowchart gutter of a source in a language ([[FlowchartGutter.of]]). */
  lazy val flowchart = ExecutionCommandFactory[FlowchartRequest, FlowchartGutter.Chart]("worker.flowchart")
  lazy val calculateQrCode = ExecutionCommandFactory[CalculateQrCodeRequest, CalculateQrCodeResult]("worker.calculateQrCode")
  lazy val runPython = ExecutionCommandFactory[RunPythonRequest, RunPythonResult]("worker.runPython",
    privacyFilter = Some { payload =>
      val fields = payload.objOpt
      val length = fields.flatMap(_.get("code")).flatMap(_.strOpt).filter(_ != null).map(_.length)
        .orElse(fields.filter(_.get("redacted").contains(ujson.Bool(true)))
          .flatMap(_.get("codeLength")).flatMap(_.numOpt).filter(n => n >= 0 && n <= Int.MaxValue && n % 1 == 0).map(_.toInt))
      ujson.Obj("redacted" -> true, "codeLength" -> length.fold[ujson.Value](ujson.Null)(ujson.Num(_)))
    })
  lazy val supportedCommands: Set[String] = Set(health.name, parseSnapXml.name, flowchart.name, programAnalysis.name,
    conversionAnalysis.name, calculateQrCode.name, runPython.name)
}
