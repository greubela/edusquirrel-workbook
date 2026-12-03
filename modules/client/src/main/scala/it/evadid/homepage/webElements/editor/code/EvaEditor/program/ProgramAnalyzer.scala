package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.{SharedWorker, SharedWorkerCache}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success}

/** Static analyses of programming states, computed asynchronously in the page's shared analysis worker, so parsing,
  * converting and the bounded BeExpression interpreter never block the page: the [[ProgramAnalysis]] (console,
  * previews, warnings) and the [[ConversionAnalysis]] (Eva's language tabs, the structure editors' notes). Results
  * are shared by all consumers and remembered per request.
  */
final class ProgramAnalyzer(worker: SharedWorker) {
  import ProgramAnalyzer.Status

  private val results = SharedWorkerCache(WorkerCommands.programAnalysis, identity[WorkerCommands.ProgramAnalysisRequest], worker)
  private val conversions = SharedWorkerCache(WorkerCommands.conversionAnalysis, identity[WorkerCommands.ConversionAnalysisRequest], worker,
    capacity = 16)

  /** The analysis of `state` in an exercise providing `environment`'s libraries. */
  def analyse(state: ProgrammingState, environment: ProgrammingEnvironment): Future[ProgramAnalysis] =
    results.loadAsFuture(WorkerCommands.ProgramAnalysisRequest(state, environment))

  /** The analysis of `source`'s current state; a result for an earlier state is never shown. */
  def statusOf(source: Signal[ProgrammingState], environment: ProgrammingEnvironment): Signal[Status[ProgramAnalysis]] =
    ProgramAnalyzer.status(source)(analyse(_, environment))

  /** What converting the requested state to the requested languages does
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.conversionAnalysis]]); a result for an earlier request is
    * never shown.
    */
  def conversionStatusOf(requests: Signal[WorkerCommands.ConversionAnalysisRequest]): Signal[Status[ConversionAnalysis]] =
    ProgramAnalyzer.status(requests)(conversions.loadAsFuture(_))
}

object ProgramAnalyzer {
  lazy val shared: ProgramAnalyzer = ProgramAnalyzer(SharedWorker.analysis)

  /** The status of `load`ing the current value of `requests`: pending until its own result arrives, which a newer
    * request supersedes.
    */
  private def status[K, R](requests: Signal[K])(load: K => Future[R]): Signal[Status[R]] =
    requests.flatMapSwitch { request =>
      val completed = load(request).transform(outcome => Success(outcome match {
        case Success(result) => Status.Ready(result)
        case Failure(error) => Status.Failed(Option(error.getMessage).getOrElse(error.toString))
      }))
      Signal.fromFuture(completed, Status.Pending).map(request -> _)
    }.combineWith(requests).map((analysed, status, current) => if analysed == current then status else Status.Pending)

  /** `view` of the latest ready result in `status`: kept while the next one is pending, `empty` after a failure. */
  def latest[R, A](status: Signal[Status[R]], empty: A)(view: R => A): Signal[A] = {
    def step(last: A, next: Status[R]): A = next match {
      case Status.Ready(result) => view(result)
      case Status.Pending => last
      case Status.Failed(_) => empty
    }
    status.scanLeft(step(empty, _))(step)
  }

  enum Status[+R] {
    case Pending extends Status[Nothing]
    case Ready[+R](result: R) extends Status[R]
    case Failed(reason: String) extends Status[Nothing]
  }
}
