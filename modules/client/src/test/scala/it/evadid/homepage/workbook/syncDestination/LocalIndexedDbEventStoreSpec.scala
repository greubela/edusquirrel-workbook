package it.evadid.homepage.workbook.syncDestination

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteHistoryCache}
import it.evadid.homepage.control.RecordingLoggers.recovered
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId, InteractionEvent, InteractionEvents}
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.{LocalIndexedDbSyncDefinition, LocalRetention}
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import java.util.UUID
import scala.concurrent.{ExecutionContext, Future}
import org.scalajs.dom

import scala.scalajs.js

/** The browser's answer store keeps one record per event: it stores and removes the events it is told, keeps a
  * context's format and its events unchanged, takes over the histories of the store of earlier versions and writes
  * the events of a write that leaving the page cut off when the next page opens it.
  */
class LocalIndexedDbEventStoreSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val at = Instant.parse("2026-03-01T09:00:00Z")
  private val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))
  private val text = TextInteractionFormat

  private def answer(value: String, second: Int, importance: UpdateImportance = UpdateImportance.MAJOR): InteractionEvent[text.type] =
    AnswerChangedEvent[text.type](value, at.plusSeconds(second), importance, EventId(new UUID(0L, s"$value/$second".hashCode.toLong).toString))

  private def history(events: InteractionEvent[text.type]*): InteractionHistory[text.type] = InteractionHistory(text, InteractionEvents(events.toSet))

  private def json(events: InteractionEvent[text.type]*): InteractionHistoryJson = InteractionHistoryJson.fromHistory(text, history(events *))

  /** Every stored event of `keys`, by context: listed, then asked for in full. */
  private def stored(store: LocalIndexedDbEventStore, keys: SyncContext*): Future[Map[SyncContext, InteractionHistoryJson]] =
    store.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.AllKnown(keys.toSet)), Map.empty), EventSyncStrategy.SYNC_EVERYTHING).flatMap { listing =>
      val ids = keys.map(key => key -> (listing.metadataOnly.getOrElse(key, Nil).map(_.eventId) ++
        listing.historyOnlyLatest.get(key).toSeq.flatMap(_.eventIds)).toSet).filter(_._2.nonEmpty).toMap
      if ids.isEmpty then Future.successful(Map.empty)
      else store.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.Details(ids)), Map.empty), EventSyncStrategy.SYNC_EVERYTHING)
        .map(answer => answer.full.filter(_._2.eventIds.nonEmpty))
    }

  private def values(history: InteractionHistoryJson): Seq[String] =
    history.typedAs(text).answerEvents.toSeq.sortBy(_.timestamp).map(_.newState)

  test("the store takes over the readable histories of the previous store, then adds, keeps and removes single events") {
    InMemoryIndexedDb.installedDuring { db =>
      val logger = BasicLogger()
      val store = LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), SyncLogger(logger))
      val key = usage.toSyncContext("answer")
      val checkbox = usage.toSyncContext("checkbox")

      def previous(name: String, record: String => js.Any): Unit = {
        val id = SyncContext.serializer.serialize(usage.toSyncContext(name))
        db.put("EvaDidInteractionDB", "variableHistoryStore", id, record(id))
      }

      previous("answer", id => js.Dynamic.literal(id = id, value = json(answer("a", 1), answer("b", 2)).serialized))
      previous("checkbox", id => js.Dynamic.literal(id = id, value = InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat,
        InteractionHistory.empty(LabeledCheckboxInteractionFormat).addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, at,
          UpdateImportance.MAJOR))).serialized))
      previous("broken", id => js.Dynamic.literal(id = id, value = "{not json"))
      previous("noValue", id => js.Dynamic.literal(id = id))
      val conflicting = AnswerChangedEvent[text.type]("other contents", at.plusSeconds(2), UpdateImportance.MAJOR, answer("b", 2).eventId)
      for {
        imported <- stored(store, key, checkbox, usage.toSyncContext("broken"))
        _ = assertEquals(db.records("EvaDidInteractionDB", "variableHistoryStore"), Map.empty, "the previous store is gone")
        _ = assertEquals(db.records("EvaDidInteractionDB", "events").size, 3, "one record per event")
        _ = assert(recovered(logger, "Dropped an unreadable history of the previous browser store"), logger.getOut())
        added <- store.storeHistories(Map(key -> json(answer("b", 2), answer("c", 3))), Map.empty)
        removed <- store.storeHistories(Map.empty, Map(key -> Set(answer("a", 1).eventId, answer("unknown", 9).eventId)))
        // Events of another format replace the stored ones (the sent format is the current one); events that an ID
        // names differently are ignored and the stored ones stay.
        otherFormat <- store.storeHistories(Map(checkbox -> json(answer("x", 4))), Map.empty)
        conflict <- store.storeHistories(Map(key -> InteractionHistoryJson.fromHistory(text, history(conflicting, answer("d", 4)))), Map.empty)
        after <- stored(store, key, checkbox)
      } yield {
        assertEquals(values(imported(key)), Seq("a", "b"))
        assertEquals(imported(checkbox).format, LabeledCheckboxInteractionFormat)
        assertEquals(imported.keySet, Set(key, checkbox), "an unreadable history is dropped alone")
        assertEquals((added.elementsAdded, added.elementsUnchanged), (Set(answer("c", 3).eventId), Set(answer("b", 2).eventId)))
        assertEquals(removed.elementsRemoved, Set(answer("a", 1).eventId))
        assertEquals((otherFormat.elementsAdded, conflict.elementsStored), (Set(answer("x", 4).eventId), Set.empty))
        assert(recovered(logger, "Replaced the stored history of checkbox"), logger.getOut())
        assert(recovered(logger, "Kept the stored history of answer: it conflicts with the events to store"), logger.getOut())
        assertEquals(values(after(key)), Seq("b", "c"))
        assertEquals((after(checkbox).format, values(after(checkbox))), (text, Seq("x")))
      }
    }
  }

  test("events stored before the store kept metadata are described once on opening; a listing then reads only the latest") {
    InMemoryIndexedDb.installedDuring { db =>
      val logger = BasicLogger()
      val store = LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), SyncLogger(logger))
      val key = usage.toSyncContext("answer")
      val context = SyncContext.serializer.serialize(key)
      val events = Seq(answer("a", 1), answer("b", 2), answer("c", 3))
      (json(events *).eventTexts :+ (EventId(new UUID(0L, 9L).toString) -> "{not an event}")).foreach((id, event) =>
        db.put("EvaDidInteractionDB", "events", context + "\u0000" + id.value,
          js.Dynamic.literal(id = context + "\u0000" + id.value, context = context, eventId = id.value, format = text.persistedName, event = event)))
      store.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.AllKnown(Set(key))), Map.empty), EventSyncStrategy.SYNC_EVERYTHING).map { listing =>
        assertEquals(listing.historyOnlyLatest(key).eventIds, Set(answer("c", 3).eventId), "only the latest answer is sent in full")
        assertEquals(listing.metadataOnly(key).map(_.eventId).toSet, Set(answer("a", 1).eventId, answer("b", 2).eventId))
        assert(listing.metadataOnly(key).forall(_.reference.nonEmpty), "the metadata names the answers")
        assertEquals((db.records("EvaDidInteractionDB", "events").size, db.records("EvaDidInteractionDB", "metadata").size), (3, 3),
          "an unreadable event is dropped")
        assert(recovered(logger, "Dropped an unreadable stored event"), logger.getOut())
      }
    }
  }

  test("a browser store keeping the latest answer drops older ones; keeping everything holds the whole history") {
    InMemoryIndexedDb.installedDuring { _ =>
      val logger = SyncLogger(BasicLogger())

      def session(retention: LocalRetention) = {
        val definition = LocalIndexedDbSyncDefinition(retention)
        val information = SyncInformation(definition)
        val target = FormattedSyncDestination(SyncInformationWithContext(information, usage, _ => LocalIndexedDbEventStore(definition, logger)), text)
        target -> RemoteHistoryCache[SyncContext, text.type, FormattedSyncDestination[text.type]](text, logger, Seq(target -> information.strategy))
      }

      def edit(retention: LocalRetention, events: InteractionEvent[text.type]*): Future[Seq[String]] = {
        val key = usage.toSyncContext(retention.toString)
        val (target, cache) = session(retention)
        cache.refresh(Set(key), Instant.MAX)
          .flatMap(_ => cache.requestStore(target, Map(key -> history(events *))))
          .flatMap(_ => stored(LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger), key))
          .map(found => found.get(key).fold(Seq.empty)(values))
      }

      for {
        everything <- edit(LocalRetention.KEEP_ALL, answer("a", 1), answer("b", 2, UpdateImportance.MINOR))
        more <- edit(LocalRetention.KEEP_ALL, answer("c", 3))
        first <- edit(LocalRetention.KEEP_LAST, answer("a", 1), answer("b", 2, UpdateImportance.MINOR))
        latest <- edit(LocalRetention.KEEP_LAST, answer("c", 3))
      } yield {
        assertEquals(everything, Seq("a", "b"))
        assertEquals(more, Seq("a", "b", "c"))
        assertEquals((first, latest), (Seq("b"), Seq("c")), "the older answers are removed at once")
      }
    }
  }

  /** The browser's `localStorage`, by key. */
  private def localItems(): Map[String, String] = {
    val storage = dom.window.localStorage
    (0 until storage.length).map(storage.key).map(key => key -> storage.getItem(key)).toMap
  }

  test("the events of a write cut off by leaving the page are written when the store is next opened") {
    dom.window.localStorage.clear()
    val logger = SyncLogger(BasicLogger())
    val key = usage.toSyncContext("answer")
    for {
      left <- InMemoryIndexedDb.installedDuring { _ =>
        val writing = LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger).storeHistories(Map(key -> json(answer("a", 1), answer("b", 2))), Map.empty)
        // What the browser holds if the page is closed now, before the write can open the database.
        val left = localItems()
        writing.map { _ =>
          assertEquals(localItems(), Map.empty, "a committed write keeps nothing")
          left
        }
      }
      // A new page: the write never reached the database, only what was kept synchronously remains.
      reopened <- InMemoryIndexedDb.installedDuring { _ =>
        asEarlierPage(left).foreach(dom.window.localStorage.setItem)
        val reading = stored(LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger), key)
        assertEquals(keptBy(localItems()), Set(LocalIndexedDbEventStore.page),
          "the opening marks the events it takes over as its page's, so that openings meanwhile leave them to it")
        reading
      }
    } yield {
      assertEquals(values(reopened(key)), Seq("a", "b"))
      assertEquals(localItems(), Map.empty, "the written events are no longer kept")
    }
  }

  test("openings on the page of a write under way leave its events to it") {
    dom.window.localStorage.clear()
    val logger = SyncLogger(BasicLogger())
    val key = usage.toSyncContext("answer")
    // Each write of kept events removes them once it has committed: a reading that wrote them as well would remove them twice.
    val prototype = js.Object.getPrototypeOf(dom.window.localStorage.asInstanceOf[js.Object]).asInstanceOf[js.Dynamic]
    val removeItem = prototype.removeItem
    val removed = js.Array[String]()
    prototype.removeItem = ({ (storage: js.Dynamic, key: String) =>
      removed.push(key)
      removeItem.call(storage, key)
    }: js.ThisFunction1[js.Dynamic, String, js.Any])
    InMemoryIndexedDb.installedDuring { _ =>
      val writing = LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger).storeHistories(Map(key -> json(answer("a", 1))), Map.empty)
      val kept = localItems()
      val reading = stored(LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger), key)
      for {
        _ <- writing
        _ <- reading
        after <- stored(LocalIndexedDbEventStore(LocalIndexedDbSyncDefinition(), logger), key)
      } yield {
        assertEquals(values(after(key)), Seq("a"))
        assertEquals(localItems(), Map.empty)
        assertEquals(removed.toSeq, kept.keys.toSeq, "only the write removes its events: the readings did not write them again")
      }
    }.andThen(_ => prototype.removeItem = removeItem)
  }

  /** `items` as an earlier page kept them. */
  private def asEarlierPage(items: Map[String, String]): Map[String, String] = items.map((key, item) => key -> {
    val parsed = js.JSON.parse(item)
    parsed.updateDynamic("page")("earlier page")
    js.JSON.stringify(parsed)
  })

  /** The pages that keep `items`. */
  private def keptBy(items: Map[String, String]): Set[String] = items.values.map(item => js.JSON.parse(item).page.asInstanceOf[String]).toSet
}
