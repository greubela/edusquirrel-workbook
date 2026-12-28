package it.evadid.homepage.control.info.interaction

import com.raquo.laminar.api.L.*
import it.evadid.workbook.sync.SyncInformationWithContext
import it.evadid.workbook.reports.InteractionSyncReport

/** One summary of where an answer syncs, shared by every view of it. */
final class SyncReporter(source: Signal[InteractionSyncReport[SyncInformationWithContext]]) {
  val report: Signal[InteractionSyncReport.Summary] = source.map(_.summary(_.syncInformation.syncDestination))
}
