package it.evadid.homepage.workbook.syncDestination

import it.evadid.workbook.sync.remote.HistoryRequest
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{EventId, EventMetadata}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.LocalIndexedDbSyncDefinition
import it.evadid.workbook.sync.destination.SyncDestinationHistoryHandler
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UsageContext}
import org.scalajs.dom
import org.scalajs.dom.{IDBDatabase, IDBObjectStore, IDBTransaction, IDBTransactionMode}

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import java.util.UUID
import scala.util.chaining.scalaUtilChainingOps
import scala.util.{Failure, Success, Try}

/** The browser's store of the answers ([[LocalIndexedDbSyncDefinition]]): one record per event, so that a write adds
  * or removes the events it names without reading or rewriting the rest of the history.
  *
  * A record holds its context, the event's ID, the context's format and the event's JSON as the current codecs wrote
  * it. Writes follow [[InteractionHistoryJson.storing]]: the sent format decides, stored events that cannot be read in
  * it are replaced, and a context whose stored events conflict with the sent ones keeps them all and confirms none. The
  * synchronization decides what is kept ([[LocalIndexedDbSyncDefinition.retention]]) and names the events to remove.
  *
  * Events whose write has not committed are also kept synchronously in `localStorage` until it has, so that closing
  * or reloading the page right after a change loses nothing ([[LocalIndexedDbEventStore.Unconfirmed]]).
  *
  * The store replaces the one record per context that the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version wrote: opening it
  * imports their events and deletes that store ([[LocalIndexedDbEventStore.previousStore]]). This is part of the one
  * sanctioned exception to the persisted-data policy (docs/architecture/state-and-serialization.md, "Data written by the
  * DEPLOYED_FOR_GDP_DO_NOT_CHANGE version").
  */
final case class LocalIndexedDbEventStore(definition: LocalIndexedDbSyncDefinition, syncLogger: SyncLogger)
  extends SyncDestinationHistoryHandler {

  import LocalIndexedDbEventStore.*

  override def storeHistories(histories: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
    (using ExecutionContext): Future[SyncSuccess[EventId]] = {
    val keys = histories.keySet ++ removed.filter(_._2.nonEmpty).keySet
    if keys.isEmpty then Future.successful(SyncSuccess.emptyNow()) else
      // The events are written before the transaction starts, so that a history that cannot be written fails alone.
      val sent = histories.flatMap((key, history) => Try(Sent(history)).fold(error => {
        syncLogger.logExceptionWarn(s"Could not store the history of ${key.keyForSerialisation}; the others were stored", error)
        None
      }, written => Some(key -> written)))
      val database = openDatabase()
      // Openings write only earlier pages' unconfirmed events; this write keeps its own only now and removes them once committed.
      val unconfirmed = sent.toSeq.flatMap((key, written) => written.rows(key))
      Unconfirmed.add(unconfirmed, syncLogger)
      writeAll(database, keys, sent, removed).andThen { case Success(_) => Unconfirmed.remove(unconfirmed) }
  }

  /** Writes `sent` and removes `removed` for each of `keys` in one transaction. Each context's metadata records name
    * what it holds; only the stored events the sent history names are read, unless the context holds events of
    * another format, whose records the write replaces.
    */
  private def writeAll(database: Future[IDBDatabase], keys: Set[SyncContext], sent: Map[SyncContext, Sent],
      removed: Map[SyncContext, Set[EventId]])(using ExecutionContext): Future[SyncSuccess[EventId]] =
    IndexedDbAccess.inTransaction(database, stores, IDBTransactionMode.readwrite, "IndexedDB event store transaction aborted") { transaction =>
      val events = transaction.objectStore(storeName)
      val metadata = transaction.objectStore(metadataStore)
      Future.sequence(keys.toSeq.map(key => IndexedDbAccess.onResult(metadata.getAll(rangeOf(key)))(found => readDescriptions(found)).flatMap { stored =>
        val live = stored.filterNot(description => removed.getOrElse(key, Set.empty)(description.eventId))
        val sentIds = sent.get(key).fold(Set.empty[EventId])(_.ids)
        val needed = sent.get(key).fold(Seq.empty[Description])(written =>
          if live.exists(_.format != written.history.format.persistedName) then live else live.filter(description => sentIds(description.eventId)))
        Future.sequence(needed.map(description => IndexedDbAccess.onResult(events.get(description.id))(found => Row.of(found.asInstanceOf[js.Any]).toOption)))
          .map(rows => write(events, metadata, key, stored, rows.flatten, sent.get(key), removed.getOrElse(key, Set.empty)))
      })).map(_.foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_)))
    }

  /** Writes one context's events in the transaction of `events` and `metadata`, with `stored` its metadata records and
    * `contents` the stored events the write reads.
    */
  private def write(events: IDBObjectStore, metadata: IDBObjectStore, key: SyncContext, stored: Seq[Description], contents: Seq[Row],
      sent: Option[Sent], removed: Set[EventId]): SyncSuccess[EventId] = {
    def delete(description: Description): Unit = {
      events.delete(description.id)
      metadata.delete(description.id)
    }

    val gone = stored.filter(description => removed(description.eventId))
    gone.foreach(delete)
    val removal = SyncSuccess.removed(gone.map(_.eventId).toSet)
    sent.fold(removal) { written =>
      val live = stored.filterNot(description => removed(description.eventId))
      val history = written.history
      InteractionHistoryJson.storing(history)(contents.headOption.map(first =>
        InteractionHistoryJson.ofEvents(InteractionFormat.registry.read(first.format), contents.map(_.event)))) match {
        case Failure(error) =>
          syncLogger.logExceptionWarn(s"Kept the stored history of ${key.keyForSerialisation}: it conflicts with the events to store", error)
          removal
        case Success(storing) =>
          storing.report(key.keyForSerialisation, syncLogger.logExceptionWarn)
          val replaced = if storing.replaced.isDefined then live else Nil
          replaced.foreach(delete)
          val keptIds = live.filterNot(replaced.contains).map(_.eventId).toSet
          // A sent event takes the place of an unreadable stored one of its ID (the puts replace its records).
          val added = written.rows(key).zip(written.descriptions(key)).filterNot((row, _) => storing.kept(row.eventId))
          added.foreach { (row, description) =>
            events.put(row.toJs)
            metadata.put(description.toJs)
          }
          removal.combine(SyncSuccess.removed(replaced.map(_.eventId).toSet))
            .combine(SyncSuccess.immutable(written.ids, storing.kept, keptIds ++ added.map(_._1.eventId)))
      }
    }
  }

  /** Answers by [[HistoryInformation.answer]] from the contexts' metadata records; only the events the answer sends in
    * full are read ([[HistoryInformation.contentsNeeded]]). The store keeps only what its synchronization selects, so
    * it reports all it holds.
    */
  override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
    (using ExecutionContext): Future[HistoryInformation] = {
    val keys = request.keys.toSeq
    if keys.isEmpty then Future.successful(HistoryInformation.empty) else
      inTransaction(IDBTransactionMode.readonly, "IndexedDB event read aborted") { transaction =>
        val events = transaction.objectStore(storeName)
        val metadata = transaction.objectStore(metadataStore)
        Future.sequence(keys.map(key => IndexedDbAccess.onResult(metadata.getAll(rangeOf(key)))(found => readDescriptions(found)).flatMap { stored =>
          readable(key, stored).fold(Future.successful(Option.empty[(SyncContext, HistoryInformation.Stored)])) { (format, described) =>
            val listed = described.map(_.metadata)
            val empty = HistoryInformation.Stored.byEventTimeOf(listed, InteractionHistoryJson.fromHistory(format, InteractionHistory.empty(format)))
            val needed = HistoryInformation.contentsNeeded(request, Map(key -> empty)).getOrElse(key, Set.empty)
            Future.sequence(described.filter(description => needed(description.eventId)).map(description =>
              IndexedDbAccess.onResult(events.get(description.id))(found => Row.of(found.asInstanceOf[js.Any]).toOption))).map { rows =>
              InteractionHistoryJson.readable(Seq(key -> rows.flatten))(found => InteractionHistoryJson.ofEvents(format, found.map(_.event)), strategy,
                  (key, error) => syncLogger.logExceptionWarn(s"Left out unreadable data of the history of ${key.keyForSerialisation}", error))
                .get(key).map { contents =>
                  // An event whose content cannot be read is not listed either, so that it is not asked for again.
                  val unreadable = needed -- contents.eventIds
                  key -> HistoryInformation.Stored.byEventTimeOf(listed.filterNot(event => unreadable(event.eventId)), contents)
                }
            }
          }
        }))
      }.map(found => HistoryInformation.answer(request, found.flatten.toMap))
  }

  /** A context's format and its records of that format; records of another format than the first are ignored with a
    * warning. None for a context without records.
    */
  private def readable(key: SyncContext, stored: Seq[Description]): Option[(InteractionFormat, Seq[Description])] =
    stored.headOption.flatMap { first =>
      val (same, other) = stored.partition(_.format == first.format)
      if other.nonEmpty then syncLogger.logExceptionWarn(s"Ignored ${other.size} stored events of another format",
        IllegalStateException(s"The context ${first.context} holds events of ${first.format} and ${other.map(_.format).distinct.mkString(", ")}"))
      Try(InteractionFormat.registry.read(first.format)).fold(error => {
        syncLogger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error)
        None
      }, format => Some(format -> same))
    }

  /** The metadata records of `found`; one of another layout is left out with a warning, so that it cannot hide the others. */
  private def readDescriptions(found: js.Array[dom.IDBValue]): Seq[Description] = found.toSeq.flatMap(record =>
    Description.of(record.asInstanceOf[js.Any]).fold(error => {
      syncLogger.logExceptionWarn("Ignored an unreadable IndexedDB record", error)
      None
    }, Some(_)))

  override def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(Some(rangeOf(context)), Function.const(true))

  override def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(None, _.toUsageContext == context)

  override def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]] =
    clear(None, Function.const(true))

  /** Deletes the records in `range` (all where None) whose context `matches`; the result names those contexts. */
  private def clear(range: Option[dom.IDBKeyRange], matches: SyncContext => Boolean)(using ExecutionContext): Future[SyncSuccess[SyncContext]] =
    inTransaction(IDBTransactionMode.readwrite, "IndexedDB event clear aborted") { transaction =>
      val metadata = transaction.objectStore(metadataStore)
      IndexedDbAccess.onResult(range.fold(metadata.getAll())(metadata.getAll(_))) { found =>
        val described = readDescriptions(found).flatMap(description =>
          SyncContext.serializer.tryDeserialize(description.context).toOption.filter(matches).map(_ -> description))
        described.foreach { (_, description) =>
          transaction.objectStore(storeName).delete(description.id)
          metadata.delete(description.id)
        }
        SyncSuccess.removed(described.map(_._1).toSet)
      }
    }

  private def inTransaction[A](mode: IDBTransactionMode, abortMessage: => String)(start: IDBTransaction => Future[A])(using ExecutionContext): Future[A] =
    IndexedDbAccess.inTransaction(openDatabase(), stores, mode, abortMessage)(start)

  /** Opens the database once the [[Unconfirmed]] events of earlier pages are written, so that every read and write
    * sees them. This page's own unconfirmed events belong to writes still under way and are left to them. The first
    * opening that finds an earlier page's events marks them as this page's before it writes them, so that openings
    * meanwhile do not write them again; a write of them that fails is reported and retried by the next page.
    */
  private def openDatabase()(using ExecutionContext): Future[IDBDatabase] = {
    val unconfirmed = Unconfirmed.takeOverEarlier(syncLogger)
    if unconfirmed.isEmpty then openConnection() else {
      // Unreadable events are reported and not written; every item is removed once the others are written.
      val sent = unconfirmed.groupBy(row => (row.context, row.format)).toSeq.flatMap { case ((context, format), rows) =>
        SyncContext.serializer.tryDeserialize(context).fold(error => {
          syncLogger.logExceptionWarn(s"Dropped unreadable unconfirmed events of $context", error)
          None
        }, key => InteractionHistoryJson.readable(Seq(key -> rows))(of => InteractionHistoryJson.ofEvents(InteractionFormat.registry.read(format), of.map(_.event)),
            EventSyncStrategy.SYNC_EVERYTHING, (_, error) => syncLogger.logExceptionWarn(s"Dropped unreadable unconfirmed events of $context", error))
          .get(key).map(history => key -> Sent(history)))
      }.toMap
      writeAll(openConnection(), sent.keySet, sent, Map.empty).transformWith { outcome =>
        outcome.fold(syncLogger.logExceptionWarn("Could not write the unconfirmed events of an earlier page; they are kept for the next page", _),
          _ => Unconfirmed.remove(unconfirmed))
        openConnection()
      }
    }
  }

  private def openConnection(): Future[IDBDatabase] =
    IndexedDbAccess.open(dbName, dbVersion) { (db, upgrade, _) =>
      if !db.objectStoreNames.contains(storeName) then db.createObjectStore(storeName, IndexedDbAccess.keyPath("id"))
      if !db.objectStoreNames.contains(metadataStore) then {
        db.createObjectStore(metadataStore, IndexedDbAccess.keyPath("id"))
        describeStored(upgrade)
      }
      if db.objectStoreNames.contains(previousStore) then importPrevious(db, upgrade)
    }

  /** Adds the metadata records of the events stored before the store kept them. A context's events are read together,
    * so that its feedback names the answers its history resolves; where they cannot be, each event is read alone, and
    * one that cannot be read is dropped with a warning.
    */
  private def describeStored(upgrade: IDBTransaction): Unit = {
    val events = upgrade.objectStore(storeName)
    val request = events.getAll()
    request.onsuccess = (_: dom.Event) => readRows(request.result).groupBy(row => (row.context, row.format)).foreach { case ((_, format), rows) =>
      def described(of: Seq[Row]): Map[EventId, EventMetadata] =
        InteractionHistoryJson.ofEvents(InteractionFormat.registry.read(format), of.map(_.event)).toTyped.metadata

      val together = Try(described(rows)).toOption
      rows.foreach(row => together.flatMap(_.get(row.eventId)).orElse(Try(described(Seq(row))(row.eventId)).toOption).fold {
        syncLogger.logExceptionWarn("Dropped an unreadable stored event", IllegalArgumentException(s"The event ${row.eventId.value} of ${row.context} cannot be read"))
        events.delete(row.id)
      }(metadata => upgrade.objectStore(metadataStore).put(Description(row.context, row.format, metadata).toJs)))
    }
  }

  /** The records of `found`; one of another layout is left out with a warning, so that it cannot hide the others. */
  private def readRows(found: js.Array[dom.IDBValue]): Seq[Row] = found.toSeq.flatMap(record => Row.of(record.asInstanceOf[js.Any]).fold(error => {
    syncLogger.logExceptionWarn("Ignored an unreadable IndexedDB record", error)
    None
  }, Some(_)))

  /** Splits every readable record of [[previousStore]] into its events with their metadata, then deletes that store; a
    * record that cannot be read is dropped with a warning.
    */
  private def importPrevious(db: IDBDatabase, upgrade: IDBTransaction): Unit = {
    val request = upgrade.objectStore(previousStore).getAll()
    request.onsuccess = (_: dom.Event) => {
      val imported = request.result.toSeq.map(record => Try {
        val stored = fields(record.asInstanceOf[js.Any])
        val context = SyncContext.serializer.tryDeserialize(text(stored.id, "id")).fold(error => throw error, identity)
        val written = Sent(InteractionHistoryJson.deserialize(text(stored.value, "value")))
        written.rows(context).zip(written.descriptions(context))
      })
      imported.foreach(_.fold(error => syncLogger.logExceptionWarn("Dropped an unreadable history of the previous browser store", error),
        _.foreach { (row, description) =>
          upgrade.objectStore(storeName).put(row.toJs)
          upgrade.objectStore(metadataStore).put(description.toJs)
        }))
      db.deleteObjectStore(previousStore)
    }
  }
}

object LocalIndexedDbEventStore {
  private val dbName = "EvaDidInteractionDB"
  /** Version 2 holds [[storeName]] instead of [[previousStore]]; version 3 adds [[metadataStore]]. */
  private val dbVersion = 3
  private val storeName = "events"
  /** One record per event of [[storeName]], under the same key: the event's metadata, so that a listing reads no content. */
  private val metadataStore = "metadata"
  private val stores = Seq(storeName, metadataStore)
  /** The store of earlier versions: one record per context, holding its whole history. */
  private[syncDestination] val previousStore = "variableHistoryStore"

  /** Separates a record's context from its event's ID in its key, so that a context's records form one key range. */
  private val separator = "\u0000"

  private def rangeOf(context: SyncContext): dom.IDBKeyRange = {
    val prefix = SyncContext.serializer.serialize(context)
    dom.IDBKeyRange.bound(prefix + separator, prefix + "\u0001", false, true)
  }

  /** A stored record's fields; JS values are checked before they become Scala values, so that a record of another
    * layout fails here instead of reaching readers as `undefined`.
    */
  private def fields(stored: js.Any): js.Dynamic =
    if js.typeOf(stored) != "object" || stored == null then
      throw new IllegalArgumentException(s"IndexedDB record is ${if stored == null then "null" else js.typeOf(stored)}, not an object")
    else stored.asInstanceOf[js.Dynamic]

  private def text(value: js.Any, name: String): String =
    if js.typeOf(value) == "string" then value.asInstanceOf[String]
    else throw new IllegalArgumentException(s"IndexedDB record field '$name' is ${js.typeOf(value)}, not a string")

  /** The events of writes not yet committed, kept in the browser's `localStorage` (one item per record, under
    * [[unconfirmedPrefix]], with the [[page]] that keeps it): it is written synchronously, so it holds the last events
    * when the page is closed while their write is still under way (opening the database and the transaction take
    * several tasks, which a closed page no longer runs). The next page writes them ([[openDatabase]]); a committed
    * write removes its own.
    */
  private object Unconfirmed {
    private def storage: Option[dom.Storage] = Try(Option(dom.window.localStorage)).toOption.flatten

    private def keep(storage: dom.Storage, row: Row): Unit =
      storage.setItem(unconfirmedPrefix + row.id, js.JSON.stringify(js.Object.assign(row.toJs.asInstanceOf[js.Object],
        js.Dynamic.literal(page = page).asInstanceOf[js.Object])))

    def add(rows: Seq[Row], logger: SyncLogger): Unit = storage.foreach(storage => rows.foreach(row =>
      Try(keep(storage, row)).failed.foreach(logger.logExceptionWarn("Could not keep an event until its write has committed", _))))

    def remove(rows: Seq[Row]): Unit = storage.foreach(storage => rows.foreach(row => Try(storage.removeItem(unconfirmedPrefix + row.id))))

    /** The kept events of earlier pages, from now on kept as this page's; an unreadable item is removed with a warning. */
    def takeOverEarlier(logger: SyncLogger): Seq[Row] = storage.toSeq.flatMap { storage =>
      val keys = (0 until storage.length).flatMap(index => Option(storage.key(index))).filter(_.startsWith(unconfirmedPrefix))
      keys.flatMap(key => Try {
        val item = fields(js.JSON.parse(storage.getItem(key)))
        (text(item.page, "page"), Row.of(item).get)
      }.fold(error => {
        logger.logExceptionWarn("Dropped an unreadable unconfirmed event", error)
        Try(storage.removeItem(key))
        None
      }, (keptBy, row) => Option.when(keptBy != page)(row)))
    }.tap(rows => storage.foreach(storage => rows.foreach(row => Try(keep(storage, row)))))
  }

  /** This page's mark on the [[Unconfirmed]] events it keeps. */
  private[syncDestination] val page: String = UUID.randomUUID().toString

  private val unconfirmedPrefix = s"$dbName.unconfirmed$separator"

  /** A sent history with its events' texts and metadata, derived before the transaction starts. */
  private final case class Sent(history: InteractionHistoryJson) {
    private val texts = history.eventTexts
    private val described = history.toTyped.metadata

    def ids: Set[EventId] = texts.map(_._1).toSet

    def rows(key: SyncContext): Seq[Row] = texts.map((id, text) => Row(key, id, history.format.persistedName, text))

    /** In the order of [[rows]]. */
    def descriptions(key: SyncContext): Seq[Description] =
      texts.map((id, _) => Description(SyncContext.serializer.serialize(key), history.format.persistedName, described(id)))
  }

  /** A record of [[metadataStore]]: an event's metadata, written as JSON text. */
  private final case class Description(context: String, format: String, metadata: EventMetadata) {
    def eventId: EventId = metadata.eventId

    def id: String = context + separator + eventId.value

    def toJs: js.Dynamic = js.Dynamic.literal(id = id, context = context, format = format, metadata = JsonText.write(metadata))
  }

  private object Description {
    /** A record this store wrote. */
    def of(stored: js.Any): Try[Description] = Try {
      val record = fields(stored)
      Description(text(record.context, "context"), text(record.format, "format"), JsonText.read[EventMetadata](text(record.metadata, "metadata")))
    }
  }

  private final case class Row(context: String, eventId: EventId, format: String, event: String) {
    def id: String = context + separator + eventId.value

    def toJs: js.Dynamic = js.Dynamic.literal(id = id, context = context, eventId = eventId.value, format = format, event = event)
  }

  private object Row {
    def apply(context: SyncContext, eventId: EventId, format: String, event: String): Row =
      Row(SyncContext.serializer.serialize(context), eventId, format, event)

    /** A record this store wrote. */
    def of(stored: js.Any): Try[Row] = Try {
      val record = fields(stored)
      Row(text(record.context, "context"), EventId(text(record.eventId, "eventId")), text(record.format, "format"), text(record.event, "event"))
    }
  }
}
