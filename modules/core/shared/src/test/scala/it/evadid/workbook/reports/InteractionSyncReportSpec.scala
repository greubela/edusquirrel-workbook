package it.evadid.workbook.reports

import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.reports.InteractionSyncReport.{PlaceState, Status}
import it.evadid.workbook.sync.WriteFailure
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import munit.FunSuite

import java.time.Instant

class InteractionSyncReportSpec extends FunSuite {
  private val places = Map("history" -> SyncDestinationDefinition.defaultBrowserHistory, "latest" -> SyncDestinationDefinition.defaultBrowserLatest,
    "database" -> SyncDestinationDefinition.defaultDatabase, "obsolete" -> SyncDestinationDefinition.defaultBlobDatabase)
  private val failure = WriteFailure(Instant.parse("2026-12-28T12:00:00Z"), FailureCause.Unreachable)

  private def summary(all: Set[String], confirmed: Set[String], failed: Set[String] = Set.empty) =
    InteractionSyncReport(all, confirmed, failed.map(_ -> failure).toMap).summary(places)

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

  test("a failed write marks its place until the place confirms the answer, and fails the status only if none did") {
    val current = summary(Set("history", "database"), Set.empty, Set("database"))
    assertEquals(current.places.map(_.state), Seq(PlaceState.Pending, PlaceState.Failed(failure)))
    assertEquals(current.status, Status.Failed)
    assertEquals(summary(Set("history", "database"), Set("history"), Set("database")).status, Status.Partial)
    assertEquals(summary(Set("database"), Set("database"), Set("database")).places.map(_.state), Seq(PlaceState.Confirmed))
  }

  test("two answers kept as one: a place counts once it confirmed both, and names a failure of either") {
    val places = Set("history", "database")
    val both = summary(places, places).and(summary(places, Set("history"), Set("database")))
    assertEquals(both.places.map(_.state), Seq(PlaceState.Confirmed, PlaceState.Failed(failure)))
    assertEquals(summary(places, places).and(summary(places, Set.empty)).status, Status.Unsynced)
  }
}
