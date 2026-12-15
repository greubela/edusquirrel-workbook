package it.evadid.homepage.workbook.syncDestination

import it.evadid.homepage.control.RecordingLoggers.recovered
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.util.logging.BasicLogger
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, InteractionEvent, InteractionEvents}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.LocalIndexedDbSyncDefinition
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import scala.concurrent.ExecutionContext
import scala.scalajs.js

/** Records in the browser's IndexedDB that this handler did not write are ignored with a warning, without hiding or
  * changing the others.
  */
class LocalIndexedDbStorageSyncHandlerSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global
  private val definition = LocalIndexedDbSyncDefinition("SpecDb", "store", 1)
  private def record(key: String, value: js.Any): js.Any = js.Dynamic.literal(id = key, value = value)

  /** Records of other layouts: no value, values that are no strings, no object at all. */
  private val malformed: Seq[(String, js.Any)] = Seq(
    "noValue" -> js.Dynamic.literal(id = "noValue"),
    "number" -> record("number", 42),
    "object" -> record("object", js.Dynamic.literal(user = "x")),
    "nullValue" -> record("nullValue", null),
    "nullRecord" -> null,
    "text" -> "just text")

  private def withMalformed(db: InMemoryIndexedDb): Unit = {
    db.put(definition.dbName, definition.storeName, "good", record("good", "kept"))
    malformed.foreach((key, value) => db.put(definition.dbName, definition.storeName, key, value))
  }

  test("full and keyed reads skip records of another layout with a warning and return the others unchanged") {
    InMemoryIndexedDb.installedDuring { db =>
      withMalformed(db)
      db.put(definition.dbName, definition.storeName, "unrequested", record("unrequested", "left"))
      val handler = LocalIndexedDbStorageSyncHandler(definition)
      def warnings(logger: BasicLogger): Int =
        logger.getOut().split("Recovered from exception by: Ignored an unreadable IndexedDB record", -1).length - 1
      val fullLogger = BasicLogger()
      val keyedLogger = BasicLogger()
      for {
        full <- handler.readDestinationRaw(SyncLogger(fullLogger))
        keyed <- handler.readElementsRaw(SyncLogger(keyedLogger), malformed.map(_._1).toSet + "good" + "absent")
      } yield {
        assertEquals(full, Map("good" -> "kept", "unrequested" -> "left"))
        assertEquals(warnings(fullLogger), malformed.size, fullLogger.getOut())
        assertEquals(keyed, Map("good" -> "kept"))
        assertEquals(warnings(keyedLogger), malformed.size, keyedLogger.getOut())
        assertEquals(db.records(definition.dbName, definition.storeName).size, malformed.size + 2, "reading deletes nothing")
      }
    }
  }

  test("reading one record of another layout fails instead of returning undefined; an absent one is reported as such") {
    InMemoryIndexedDb.installedDuring { db =>
      withMalformed(db)
      val handler = LocalIndexedDbStorageSyncHandler(definition)
      val logger = SyncLogger(BasicLogger())
      for {
        errors <- scala.concurrent.Future.traverse(malformed.map(_._1))(key => handler.readElementRaw(logger, key).failed)
        absent <- handler.readElementRaw(logger, "absent").failed
        good <- handler.readElementRaw(logger, "good")
      } yield {
        errors.foreach(error => assert(error.isInstanceOf[IllegalArgumentException], error.toString))
        assert(absent.isInstanceOf[NoSuchElementException], absent.toString)
        assertEquals(good, "kept")
      }
    }
  }

  test("an update replaces a record of another layout like an absent one, with a warning") {
    InMemoryIndexedDb.installedDuring { db =>
      withMalformed(db)
      val handler = LocalIndexedDbStorageSyncHandler(definition)
      val logger = BasicLogger()
      handler.updateElementRaw(SyncLogger(logger), "number", previous => "new" -> previous).map { previous =>
        assertEquals(previous, None)
        assert(recovered(logger, "Replaced the unreadable IndexedDB record of number"), logger.getOut())
        val records = db.records(definition.dbName, definition.storeName)
        assertEquals(records("number").asInstanceOf[js.Dynamic].value.asInstanceOf[String], "new")
        assertEquals(records("good").asInstanceOf[js.Dynamic].value.asInstanceOf[String], "kept")
      }
    }
  }

  test("histories read from IndexedDB leave out records of another layout and unreadable histories") {
    InMemoryIndexedDb.installedDuring { db =>
      val usage = UsageContext("program", "workbook", "student")
      def key(name: String) = SyncContext.serializer.serialize(usage.toSyncContext(name))
      val at = Instant.parse("2026-03-01T09:00:00Z")
      val history = InteractionHistory(TextInteractionFormat, InteractionEvents(Set(
        AnswerChangedEvent[TextInteractionFormat.type]("saved", at, UpdateImportance.MAJOR): InteractionEvent[TextInteractionFormat.type])))
      db.put(definition.dbName, definition.storeName, key("good"), record(key("good"), InteractionHistoryJson.fromHistory(TextInteractionFormat, history).serialized))
      db.put(definition.dbName, definition.storeName, key("noValue"), js.Dynamic.literal(id = key("noValue")))
      db.put(definition.dbName, definition.storeName, key("brokenJson"), record(key("brokenJson"), "{not json"))
      db.put(definition.dbName, definition.storeName, key("otherSchema"), record(key("otherSchema"), """{"format": "no such format", "historyJson": 1}"""))
      db.put(definition.dbName, definition.storeName, "not a sync context", record("not a sync context", "x"))
      val logger = BasicLogger()
      LocalIndexedDbStorageSyncHandler(definition).forHistory(SyncLogger(logger)).readHistoryInformation(
          it.evadid.core.datastructures.storage.remote.HistoryRequest(Seq(it.evadid.core.datastructures.storage.remote.HistoryQuery.AllKnown(
            Set("good", "noValue", "brokenJson", "otherSchema").map(usage.toSyncContext))), Map.empty), EventSyncStrategy.SYNC_EVERYTHING).map { response =>
        assertEquals(response.full.keySet.map(_.keyForSerialisation), Set("good"))
        assertEquals(response.full.values.head.typedAs(TextInteractionFormat), history)
        assert(recovered(logger, "Ignored an unreadable IndexedDB record"), logger.getOut())
        assert(logger.getOut().contains("Recovered from exception by:") && logger.getErr().isEmpty, logger.getErr())
      }
    }
  }
}
