package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.GradedPart

/** Workbook-scoped shared reporters of one interaction. */
final class InteractionReporters[F <: InteractionFormat](val interaction: WorkbookInteractionElement[F], interactions: InteractionController) {
  val grading: GradingReporter = GradingReporter(GradedPart.whole(interaction), interactions)
  val sync: SyncReporter = new SyncReporter(interactions.reportSignal(interaction))
}
