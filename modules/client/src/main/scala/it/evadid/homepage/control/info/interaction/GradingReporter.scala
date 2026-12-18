package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.StateHelper.RichObservableValue
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.InteractionReport

/** One shared report per history update, independent of the number of mounted views. */
final class GradingReporter private(
    val isGradingSupported: Boolean,
    val isScaffoldingSupported: Boolean,
    val report: Signal[InteractionReport[?]],
    val disabled: Signal[Boolean]
) {
  val summary = report.map(_.grading)
  val scaffolding = report.map(_.scaffolding)
  val checks = report.map(_.checks)
}

object GradingReporter {
  /** Capture F here; views receive format-independent reports without casts. A history whose answer cannot be read
    * reports the default answer ([[InteractionReport.of]]), so that the page still renders.
    */
  def apply[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], interactions: InteractionController): GradingReporter = {
    val report = interactions.historySignal(interaction).map { history =>
      val report = InteractionReport.of(interaction, history)
      report.unreadable.foreach(error =>
        interactions.logger.logExceptionWarn(s"Reported the default answer of ${interaction.keyForSerialization}: its history cannot be read", error))
      report: InteractionReport[?]
    }
    new GradingReporter(interaction.gradingElements.nonEmpty, interaction.scaffoldingElement.nonEmpty,
      report, interaction.isDisabledState.observable.toSignal(interaction.isDisabledState.now()))
  }
}
