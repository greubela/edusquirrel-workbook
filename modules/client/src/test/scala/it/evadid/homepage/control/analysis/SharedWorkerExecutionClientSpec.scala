package it.evadid.homepage.control.analysis

import it.evadid.workbook.registry.WorkerConfig
import com.raquo.airstream.core.Transaction
import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.distribution.clients.{ExecutionClient, SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.ConversionAnalysisRequest
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{Future, Promise}
import org.scalajs.dom
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class SharedWorkerExecutionClientSpec extends munit.FunSuite {
  private val request = ConversionAnalysisRequest(ProgrammingState.fromRaw("print(1)\n", Python), Seq(Java))
  private val executor = ExecutionClient(Seq(WorkerCommands.conversionAnalysis.toLocalExecutionClient((request, _) =>
    Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets)))))

  test("requests sent while the page renders share one worker") {
    val workers = LocalWorker.Factory(executor)
    val shared = SharedWorkerExecutionClient(WorkerConfig.python(preloads = false).commands, () => workers())
    // Rendering runs inside an Airstream transaction, as every preview of a page asks at once.
    val answers = Promise[Seq[Any]]()
    Transaction(_ => answers.completeWith(Future.sequence(Seq.fill(3)(
      WorkerCommands.conversionAnalysis.sendCommandTo(shared, request).map(_.result)))))
    answers.future.map { results =>
      assertEquals(results.size, 3)
      assertEquals(workers.created.size, 1)
    }
  }

  test("where the worker cannot be loaded, the next client answers") {
    val worker = js.Dynamic.literal(terminate = (() => ()): js.Function0[Unit])
    // The browser reports it by a plain event, which has no message.
    worker.postMessage = ((_: js.Any) => js.timers.setTimeout(0)(worker.applyDynamic("onerror")(js.Dynamic.literal()))): js.Function1[js.Any, Any]
    val shared = SharedWorkerExecutionClient(WorkerConfig.python(preloads = false).commands, () => WebWorkerExecutionClient.fromWorker(worker.asInstanceOf[dom.Worker]))
    WorkerCommands.conversionAnalysis.sendCommandTo(ExecutionClient(Seq(shared, executor)), request)
      .map(answer => assertEquals(answer.result, ProgrammingStateConverter.conversionAnalysis(request.state, request.targets)))
  }
}
