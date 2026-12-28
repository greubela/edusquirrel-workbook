package it.evadid.homepage.workbook.syncDestination

import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js

/** Records in the browser's IndexedDB that this handler did not write are ignored with a warning, without hiding or
  * changing the others.
  */
class LocalIndexedDbStorageSyncHandlerSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val definition = IndexedDbLocation("SpecDb", "store", 1)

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

  test("full and keyed reads skip records of another layout and return the others unchanged") {
    InMemoryIndexedDb.installedDuring { db =>
      withMalformed(db)
      db.put(definition.dbName, definition.storeName, "unrequested", record("unrequested", "left"))
      val handler = LocalIndexedDbStorageSyncHandler(definition)
      val logger = SyncLogger(BasicLogger())
      for {
        full <- handler.readDestinationRaw(logger)
        keyed <- handler.readElementsRaw(logger, malformed.map(_._1).toSet + "good" + "absent")
      } yield {
        assertEquals(full, Map("good" -> "kept", "unrequested" -> "left"))
        assertEquals(keyed, Map("good" -> "kept"))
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
        errors <- Future.traverse(malformed.map(_._1))(key => handler.readElementRaw(logger, key).failed)
        absent <- handler.readElementRaw(logger, "absent").failed
        good <- handler.readElementRaw(logger, "good")
      } yield {
        errors.foreach(error => assert(error.isInstanceOf[IllegalArgumentException], error.toString))
        assert(absent.isInstanceOf[NoSuchElementException], absent.toString)
        assertEquals(good, "kept")
      }
    }
  }

  test("an update replaces a record of another layout like an absent one") {
    InMemoryIndexedDb.installedDuring { db =>
      withMalformed(db)
      val handler = LocalIndexedDbStorageSyncHandler(definition)
      handler.updateElementRaw(SyncLogger(BasicLogger()), "number", previous => "new" -> previous).map { previous =>
        assertEquals(previous, None)
        val records = db.records(definition.dbName, definition.storeName)
        assertEquals(records("number").asInstanceOf[js.Dynamic].value.asInstanceOf[String], "new")
        assertEquals(records("good").asInstanceOf[js.Dynamic].value.asInstanceOf[String], "kept")
      }
    }
  }
}
