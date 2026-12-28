package it.evadid.workbook.reports

import it.evadid.workbook.reports.InteractionSyncReport.Status
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import munit.FunSuite

class InteractionSyncReportSpec extends FunSuite {
  private val places = Map("history" -> SyncDestinationDefinition.defaultBrowserHistory, "latest" -> SyncDestinationDefinition.defaultBrowserLatest,
    "database" -> SyncDestinationDefinition.defaultDatabase, "obsolete" -> SyncDestinationDefinition.defaultBlobDatabase)
  private def summary(all: Set[String], confirmed: Set[String]) = InteractionSyncReport(all, confirmed).summary(places)

  test("the status counts only confirmations of places the answer syncs to") {
    assertEquals(summary(Set.empty, Set("obsolete")).status, Status.Disabled)
    assertEquals(summary(Set("history", "latest"), Set.empty).status, Status.Unsynced)
    assertEquals(summary(Set("history", "latest"), Set("history", "obsolete")).status, Status.Partial)
    assertEquals(summary(Set("history", "latest"), Set("history", "latest")).status, Status.Synced)
  }

  test("places come in the order of the settings with their confirmation") {
    val current = summary(Set("database", "latest", "history"), Set("latest"))
    assertEquals(current.places.map(_.definition), Seq(SyncDestinationDefinition.defaultBrowserHistory,
      SyncDestinationDefinition.defaultBrowserLatest, SyncDestinationDefinition.defaultDatabase))
    assertEquals(current.places.map(_.confirmed), Seq(false, true, false))
    assertEquals((current.confirmed, current.total), (1, 3))
  }
}
