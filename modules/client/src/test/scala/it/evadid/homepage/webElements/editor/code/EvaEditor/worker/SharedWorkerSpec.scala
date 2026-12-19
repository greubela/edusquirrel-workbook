package it.evadid.homepage.webElements.editor.code.EvaEditor.worker

import com.raquo.airstream.core.Transaction
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.ConversionAnalysisRequest
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class SharedWorkerSpec extends munit.FunSuite {
  test("requests sent while the page renders share one worker") {
    val executor = ExecutionClient(Seq(WorkerCommands.conversionAnalysis.toLocalExecutionClient((request, _) =>
      Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets)))))
    val workers = LocalWorker.Factory(executor)
    val shared = SharedWorker(() => workers())
    val request = ConversionAnalysisRequest(ProgrammingState.fromRaw("print(1)\n", Python), Seq(Java))
    // Rendering runs inside an Airstream transaction, as every preview of a page asks at once.
    val answers = Promise[Seq[Any]]()
    Transaction(_ => answers.completeWith(Future.sequence(Seq.fill(3)(shared.send(WorkerCommands.conversionAnalysis, request)))))
    answers.future.map { results =>
      assertEquals(results.size, 3)
      assertEquals(workers.created.size, 1)
    }
  }
}
