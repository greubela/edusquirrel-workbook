package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController

import com.raquo.laminar.api.L.*
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.reports.{GradedPart, InteractionReport, ScaffoldingReport}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.queue
import scala.util.Try

/** One shared report of a graded part ([[GradedPart]]: an interaction, or a stage of a shared exercise) per history
  * update, independent of the number of mounted views; [[requestGrading]] checks the part's current answer on its graders.
  */
final class GradingReporter private(
    val isGradingSupported: Boolean,
    val scaffolders: Seq[ScaffolderReference],
    val report: Signal[InteractionReport[?]],
    val graders: Seq[WorkbookInteractionGrader[?, ?]],
    check: () => Future[?]
) {
  private val checksEnded = new EventBus[Unit]

  /** Checks the part's current answer on its graders on the user's request. */
  def requestGrading(): Future[?] = {
    val running = check()
    running.onComplete(_ => checksEnded.emit(()))(using queue)
    running
  }

  /** The end of each check requested through [[requestGrading]], whatever its outcome; checks that run by themselves
    * after a change are not among them.
    */
  val requestedCheckEnded: EventStream[Unit] = checksEnded.events

  val summary = report.map(_.grading)
  /** Whether the part shows hints. */
  def isScaffoldingSupported: Boolean = scaffolders.nonEmpty
  /** The hints of every scaffolder of the part, in the interaction's order. */
  val scaffoldings: Signal[Seq[(ScaffolderReference, ScaffoldingReport)]] =
    report.map(current => scaffolders.flatMap(reference => current.scaffolding.get(reference).map(reference -> _)))
  /** The scaffolder whose hints the editor's side panel shows: the first, until the side panel shows several. */
  val scaffolder: Option[ScaffolderReference] = scaffolders.headOption
  val scaffolding: Signal[ScaffoldingReport] =
    report.map(current => scaffolder.flatMap(current.scaffolding.get).getOrElse(ScaffoldingReport(FeedbackState.NotRequested)))
  val checks = report.map(_.checks)
}

object GradingReporter {
  /** Capture F here; views receive format-independent reports without casts. A history whose answer cannot be read
    * reports the default answer ([[InteractionReport.of]]), so that the page still renders.
    */
  def apply[F <: InteractionFormat](part: GradedPart[F], interactions: InteractionController): GradingReporter = {
    val interaction = part.interaction
    val report = interactions.historySignal(interaction).map { history =>
      val report = part.report(Try(history))
      report.unreadable.foreach(error =>
        interactions.logger.logExceptionWarn(s"Reported the default answer of ${interaction.keyForSerialization}: its history cannot be read", error))
      report: InteractionReport[?]
    }
    // A stage shows no hints: the history keeps one hint per answer, not one per stage (docs/architecture/programming-exercise-stages.md).
    new GradingReporter(part.graders.nonEmpty,
      interaction.scaffoldingElements.map(_.reference).filter(_ => part.element eq interaction),
      report, part.graders, () => interactions.requestGrading(interaction, part.graders))
  }
}
