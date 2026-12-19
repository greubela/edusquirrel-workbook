package it.evadid.server.database.history

import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import munit.FunSuite
import upickle.default.*

class HistoryFormatSpec extends FunSuite {
  test("both current storage formats roundtrip with their table sets") {
    List(DatabaseHistoryFormat.BlobFormat, DatabaseHistoryFormat.RelationalFormat).foreach { format =>
      assertEquals(read[DatabaseHistoryFormat](write[DatabaseHistoryFormat](format)), format)
    }
    assertEquals(DatabaseHistoryFormat.BlobFormat.tables.map(_.name), Seq("blob_history"))
    assertEquals(DatabaseHistoryFormat.RelationalFormat.tables.map(_.name).toSet, Set("sync_context_id", "answer_event", "grading_event", "scaffolding_event", "annotation_event"))
    assertEquals(SyncDestinationDefinition.defaultDatabase.format, DatabaseHistoryFormat.RelationalFormat)
    intercept[Exception](read[DatabaseHistoryFormat]("{\"$type\":\"DatabaseFormatV2\"}"))
  }
}
