package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.GradedPart

/** Workbook-scoped shared reporters of one interaction; `checkRequested` as for [[GradingReporter]]. */
final class InteractionReporters[F <: InteractionFormat](val interaction: WorkbookInteractionElement[F], interactions: InteractionController,
    checkRequested: () => Unit) {
  val grading: GradingReporter = GradingReporter(GradedPart.whole(interaction), interactions, checkRequested)
  val sync: SyncReporter = new SyncReporter(interactions.reportSignal(interaction))
}
