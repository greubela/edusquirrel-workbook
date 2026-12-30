package it.evadid.homepage.control.analysis

import com.raquo.airstream.core.Transaction
import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.distribution.clients.{ExecutionClient, SharedWorkerExecutionClient}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class SharedWorkerExecutionClientSpec extends munit.FunSuite {
  private val request = ConversionAnalysisRequest(ProgrammingState.fromRaw("print(1)\n", Python), Seq(Java))
  private val executor = ExecutionClient(Seq(WorkerCommands.conversionAnalysis.toLocalExecutionClient((request, _) =>
    Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets)))))

  test("requests sent while the page renders share one worker") {
    val workers = LocalWorker.Factory(executor)
    val shared = SharedWorkerExecutionClient(() => workers())
    // Rendering runs inside an Airstream transaction, as every preview of a page asks at once.
    val answers = Promise[Seq[Any]]()
    Transaction(_ => answers.completeWith(Future.sequence(Seq.fill(3)(
      WorkerCommands.conversionAnalysis.sendCommandTo(shared, request).map(_.result)))))
    answers.future.map { results =>
      assertEquals(results.size, 3)
      assertEquals(workers.created.size, 1)
    }
  }
}
