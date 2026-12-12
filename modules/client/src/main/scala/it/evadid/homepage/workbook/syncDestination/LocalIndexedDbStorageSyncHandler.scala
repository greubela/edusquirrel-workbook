package it.evadid.homepage.workbook.syncDestination

import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.LocalIndexedDbSyncDefinition
import org.scalajs.dom
import org.scalajs.dom.{IDBDatabase, IDBObjectStore, IDBTransaction, IDBTransactionMode}

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.util.{Failure, Success, Try}

object LocalIndexedDbStorageSyncHandler {
  val instanceForCaching = LocalIndexedDbSyncDefinition("EvaDidCacheDb", "cache", 1)
}

case class LocalIndexedDbStorageSyncHandler(definition: LocalIndexedDbSyncDefinition) extends SyncDestinationHandler {

  override def clearAll(logger: SyncLogger)(using ec: ExecutionContext): Future[SyncSuccess[String]] =
    inTransaction(IDBTransactionMode.readwrite, "IndexedDB clear transaction aborted") { (_, store) =>
      val keys = store.getAllKeys()
      onResult(keys) { all =>
        store.clear()
        SyncSuccess.removed(all.toSet.map(_.toString))
      }
    }

  override def removeKeyRaw(logger: SyncLogger, key: String)(using ec: ExecutionContext): Future[SyncSuccess[String]] =
    inTransaction(IDBTransactionMode.readwrite, "IndexedDB delete transaction aborted") { (_, store) =>
      val request = store.get(key)
      onResult(request) { result =>
        store.delete(key)
        SyncSuccess.removed(Set(key).filterNot(_ => js.isUndefined(result)))
      }
    }

  override def updateElementRaw[R](logger: SyncLogger, key: String, update: Option[String] => (String, R))(using ec: ExecutionContext): Future[R] =
    inTransaction(IDBTransactionMode.readwrite, s"IndexedDB update aborted for $key") { (transaction, store) =>
      val request = store.get(key)
      onResult(request) { result =>
        // A record this handler did not write is replaced like an absent one.
        val previous = if js.isUndefined(result) then None else readRecord(result).fold(error => {
          logger.logExceptionWarn(s"Replaced the unreadable IndexedDB record of $key", error)
          None
        }, (_, value) => Some(value))
        val (value, outcome) = try update(previous)
        catch case scala.util.control.NonFatal(error) =>
          transaction.abort()
          throw error
        store.put(record(key, value))
        outcome
      }
    }

  override def readElementRaw(logger: SyncLogger, key: String)(using ec: ExecutionContext): Future[String] =
    inTransaction(IDBTransactionMode.readonly, s"IndexedDB read aborted: $key") { (_, store) =>
      val request = store.get(key)
      onResult(request) { result =>
        if js.isUndefined(result) then throw new NoSuchElementException(s"No IndexedDB value for $key")
        readRecord(result).get._2
      }
    }

  /** One transaction looks up every key; unreadable records are left out like absent ones. */
  override def readElementsRaw(logger: SyncLogger, keys: Set[String])(using ec: ExecutionContext): Future[Map[String, String]] =
    if keys.isEmpty then Future.successful(Map.empty) else
      inTransaction(IDBTransactionMode.readonly, "IndexedDB read transaction aborted") { (_, store) =>
        Future.sequence(keys.toSeq.map(key => onResult(store.get(key)) { result =>
          if js.isUndefined(result) then None else readRecord(result).fold(error => {
            logger.logExceptionWarn("Ignored an unreadable IndexedDB record", error)
            None
          }, Some(_))
        })).map(_.flatten.toMap)
      }

  override def underlyingDefinition: SyncDestinationDefinition = definition

  override def readDestinationRaw(logger: SyncLogger)(implicit ec: ExecutionContext): Future[Map[String, String]] =
    inTransaction(IDBTransactionMode.readonly, "IndexedDB cursor transaction aborted") { (_, store) =>
      val promise = Promise[Map[String, String]]()
      // Use a cursor to step through the records asynchronously; each step installs the handler for the next one.
      val request = store.openCursor()
      def collect(entries: Map[String, String]): Unit =
        request.onsuccess = (_: dom.Event) => {
          Try {
            val cursor = request.result.asInstanceOf[dom.IDBCursorWithValue[js.Any]]
            if (cursor != null) {
              // A record this handler did not write is left out, so that it cannot hide the others.
              collect(readRecord(cursor.value).fold(error => {
                logger.logExceptionWarn("Ignored an unreadable IndexedDB record", error)
                entries
              }, entries + _))
              cursor.continue()
            }
            else {
              promise.trySuccess(entries)
            }
          }.failed.foreach(promise.tryFailure)
        }
      collect(Map.empty)

      request.onerror = (_: dom.Event) => {
        promise.tryFailure(new RuntimeException(s"Cursor parsing failed: ${request.error.name}"))
      }
      promise.future
    }

  /** Our store layout: 'id' (string key) -> 'value' (stringified data). */
  private def record(key: String, value: String): js.Dynamic = js.Dynamic.literal(id = key, value = value)

  /** The key and value of a stored record; JS values are checked before they become Scala strings, so a record of
    * another layout (no `value`, a value that is no string, no object at all) fails here instead of reaching readers
    * as `undefined`.
    */
  private def readRecord(stored: Any): Try[(String, String)] = Try {
    def text(value: js.Any, name: String): String =
      if js.typeOf(value) == "string" then value.asInstanceOf[String]
      else throw new IllegalArgumentException(s"IndexedDB record field '$name' is ${js.typeOf(value)}, not a string")
    if js.typeOf(stored) != "object" || stored == null then
      throw new IllegalArgumentException(s"IndexedDB record is ${if stored == null then "null" else js.typeOf(stored)}, not an object")
    val record = stored.asInstanceOf[js.Dynamic]
    text(record.id, "id") -> text(record.value, "value")
  }

  /** Completes with `handle(result)` inside the request's success callback, while the transaction is still active. */
  private def onResult[T, A](request: dom.IDBRequest[?, T])(handle: T => A): Future[A] = {
    val promise = Promise[A]()
    request.onsuccess = (_: dom.Event) => promise.tryComplete(Try(handle(request.result)))
    request.onerror = (_: dom.Event) => promise.tryFailure(new RuntimeException(s"IndexedDB request failed: ${request.error.name}"))
    promise.future
  }

  /** Runs one transaction on the store. `start` issues its requests and yields their outcome, which is reported only
    * once the transaction has committed; an abort fails with the outcome's error, else with `abortMessage`.
    */
  private def inTransaction[A](mode: IDBTransactionMode, abortMessage: => String)(
      start: (IDBTransaction, IDBObjectStore) => Future[A])(using ExecutionContext): Future[A] =
    openDatabase().flatMap { db =>
      val committed = Promise[A]()
      val transaction = db.transaction(js.Array(definition.storeName), mode)
      val outcome = Try(start(transaction, transaction.objectStore(definition.storeName))).fold(Future.failed, identity)
      transaction.oncomplete = (_: dom.Event) => {
        db.close()
        committed.tryComplete(outcome.value.getOrElse(Failure(new IllegalStateException(s"$abortMessage: committed without a result"))))
      }
      transaction.onabort = (_: dom.Event) => {
        db.close()
        committed.tryComplete(outcome.value.filter(_.isFailure).getOrElse(Failure(new RuntimeException(abortMessage))))
      }
      committed.future
    }

  // --- Helper: Open DB Connection wrapped in a Scala Future ---
  private def openDatabase(): Future[IDBDatabase] =
    Try(dom.window.indexedDB.get.open(definition.dbName, definition.dbVersion)) match {
      case Failure(error) => Future.failed(error)
      case Success(request) =>
        val promise = Promise[IDBDatabase]()

        def ensureStore(db: IDBDatabase): Unit = {
          if (!db.objectStoreNames.contains(definition.storeName)) {
            // FIX: Cast js.Dynamic.literal to structural option trait to bypass read-only fields
            db.createObjectStore(definition.storeName, js.Dynamic.literal(keyPath = "id").asInstanceOf[dom.IDBCreateObjectStoreOptions])
          }
        }

        request.onupgradeneeded = (_: dom.IDBVersionChangeEvent) => ensureStore(request.result.asInstanceOf[IDBDatabase])

        request.onsuccess = (_: dom.Event) => {
          val db = request.result.asInstanceOf[IDBDatabase]
          db.onversionchange = (_: dom.IDBVersionChangeEvent) => db.close()
          if (!promise.trySuccess(db)) db.close()
        }

        request.onerror = (_: dom.Event) => {
          promise.tryFailure(new RuntimeException(s"Failed to open IndexedDB: ${request.error.name}"))
        }
        request.onblocked = (_: dom.Event) => {
          promise.tryFailure(new RuntimeException(s"IndexedDB opening blocked: ${definition.dbName}/${definition.storeName}"))
        }

        promise.future
    }
}
