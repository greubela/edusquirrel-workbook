package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.StateHelper.RichObservableValue
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.{CheckReport, GradingSummary, ScaffoldingReport}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.model.InteractionEntry

import scala.util.Try

/** One shared snapshot per history update, independent of the number of mounted views. */
final class GradingReporter private(
    val isGradingSupported: Boolean,
    val isScaffoldingSupported: Boolean,
    val report: Signal[GradingReporter.Report],
    val disabled: Signal[Boolean]
) {
  val summary = report.map(_.grading)
  val scaffolding = report.map(_.scaffolding)
  val checks = report.map(_.checks)
}

object GradingReporter {
  final case class Report(grading: GradingSummary, scaffolding: ScaffoldingReport, interacted: Boolean, checks: CheckReport) {
    /** Answered, and every authored test of the current answer passed ([[GradingSummary.finished]]). */
    def finished: Boolean = grading.finished(interacted)

    /** The progress the info strip shows: correct once every authored test passed, else interacted once answered. */
    def progress: InteractionProgress =
      if grading.status.isCorrect then (if grading.reliesOnLlm then InteractionProgress.CorrectByAi else InteractionProgress.Correct)
      else if interacted then InteractionProgress.Interacted
      else InteractionProgress.NotInteracted

    /** Check is offered for a changed answer that has no result yet: not for the starting answer, not while grading
      * runs and not once every test has a result for it (until the answer changes). Failed runs may be retried.
      */
    def gradingRequestable: Boolean = interacted && !grading.pending && (grading.notRequested > 0 || grading.errors > 0)
  }

  /** Capture F here; views receive format-independent summaries without casts. */
  def apply[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], interactions: InteractionController): GradingReporter = {
    def reportOf(history: InteractionHistory[F]): Report = {
      val state = history.latestAnswer.fold(interaction.defaultValue)(_.value)
      val feedback = interactions.feedback(interaction)
      Report(
        GradingSummary(interaction.gradingElements, feedback.getCurrentStateOfGrading(state)),
        ScaffoldingReport(feedback.getCurrentStateOfScaffolding(state)),
        history.interacted,
        CheckReport(interaction, history))
    }

    // A history whose answer cannot be read reports its default answer, so that the page still renders.
    val report = interactions.historySignal(interaction).map(history => Try(reportOf(history)).fold(error => {
      interactions.logger.logExceptionWarn(s"Reported the default answer of ${interaction.keyForSerialization}: its history cannot be read", error)
      reportOf(InteractionEntry.defaultHistory(interaction))
    }, identity))
    new GradingReporter(interaction.gradingElements.nonEmpty, interaction.scaffoldingElement.nonEmpty,
      report, interaction.isDisabledState.observable.toSignal(interaction.isDisabledState.now()))
  }
}
