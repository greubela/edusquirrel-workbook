package it.evadid.worker

import it.evadid.distribution.clients.{ExecutionClient, ExecutionClientPool}
import it.evadid.vm.worker.WorkerCommands.*
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.workbook.interactions.qr.QrCode
import it.evadid.workbook.interactions.qr.QrCommands.*
import it.evadid.workbook.registry.Commands
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.ProgrammingStateConverter

/** Runs only inside worker.js; jobs never access DOM or server credentials. */
object WorkerCommandHandler {
  private given ExecutionContext = ExecutionContext.global

  val executor: ExecutionClient = ExecutionClientPool(List(
    health.toLocalExecutionClient((_, _) => Future.successful(HealthResult("edusquirrel-worker", Commands.worker.map(_.name).sorted))),
    parseSnapXml.toLocalExecutionClient((request, _) => Future {
      require(request.tag.matches("[A-Za-z_][A-Za-z0-9_.:-]*"), "Invalid Snap XML tag")
      // Every element with the tag, nested ones included, in document order.
      val document = ProgrammingStateConverter.snapDocument(request.xml).fold(failure => throw IllegalArgumentException(failure.message), identity)
      (document.root +: document.root.descendants).map(_.element).filter(_.tag == request.tag)
    }),
    flowchart.toLocalExecutionClient((request, _) => Future(FlowchartGutter.of(request.language, request.source, request.dependencies))),
    programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.entry))),
    conversionAnalysis.toLocalExecutionClient((request, _) =>
      Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets, request.normalize))),
    loadPython.toReportingLocalExecutionClient((_, _, _) => PyodideCommandRuntime.prepare()),
    runPython.toReportingLocalExecutionClient((request, logger, progress) => PyodideCommandRuntime.run(request, logger, progress)),
    runProgram.toReportingLocalExecutionClient((request, logger, progress) =>
      runningProgram(request)(job => PyodideCommandRuntime.run(job, logger, progress))),
    calculateQrCode.toLocalExecutionClient((request, _) =>
      QrCode.fromText(request.text, request.errorCorrection, request.version, request.mask).fold(
        problem => Future.failed(IllegalArgumentException(s"The QR code cannot be encoded: $problem")),
        code => Future(CalculateQrCodeResult(code, code.modules))))
  ))
}
