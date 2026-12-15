package it.evadid.homepage.workbook.syncDestination

import org.scalajs.dom
import org.scalajs.dom.{IDBDatabase, IDBObjectStore, IDBTransaction, IDBTransactionMode}

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.util.{Failure, Success, Try}

/** Opening the browser's IndexedDB and running transactions on it as Scala futures. Requests are issued in their
  * predecessors' success callbacks, while the transaction is still active.
  */
object IndexedDbAccess {

  /** The options of an object store keyed by the record field `name`. */
  def keyPath(name: String): dom.IDBCreateObjectStoreOptions =
    js.Dynamic.literal(keyPath = name).asInstanceOf[dom.IDBCreateObjectStoreOptions]

  /** Completes with `handle(result)` inside the request's success callback, while the transaction is still active. */
  def onResult[T, A](request: dom.IDBRequest[?, T])(handle: T => A): Future[A] = {
    val promise = Promise[A]()
    request.onsuccess = (_: dom.Event) => promise.tryComplete(Try(handle(request.result)))
    request.onerror = (_: dom.Event) => promise.tryFailure(new RuntimeException(s"IndexedDB request failed: ${request.error.name}"))
    promise.future
  }

  /** Runs one transaction on `storeName`. `start` issues its requests and yields their outcome, which is reported only
    * once the transaction has committed; an abort fails with the outcome's error, else with `abortMessage`.
    */
  def inTransaction[A](database: Future[IDBDatabase], storeName: String, mode: IDBTransactionMode, abortMessage: => String)(
      start: (IDBTransaction, IDBObjectStore) => Future[A])(using ExecutionContext): Future[A] =
    database.flatMap { db =>
      val committed = Promise[A]()
      val transaction = db.transaction(js.Array(storeName), mode)
      val outcome = Try(start(transaction, transaction.objectStore(storeName))).fold(Future.failed, identity)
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

  /** Opens `name` at `version`; `upgrade` gets the database, the upgrade transaction and the version it had (0 when
    * new) where the database is created or older. A connection closes when another page needs a newer version.
    */
  def open(name: String, version: Int)(upgrade: (IDBDatabase, IDBTransaction, Int) => Unit): Future[IDBDatabase] =
    Try(dom.window.indexedDB.get.open(name, version)) match {
      case Failure(error) => Future.failed(error)
      case Success(request) =>
        val promise = Promise[IDBDatabase]()
        request.onupgradeneeded = (event: dom.IDBVersionChangeEvent) => Try(upgrade(request.result.asInstanceOf[IDBDatabase],
          request.transaction, event.oldVersion.toInt)).failed.foreach { error =>
          promise.tryFailure(error)
          request.transaction.abort()
        }
        request.onsuccess = (_: dom.Event) => {
          val db = request.result.asInstanceOf[IDBDatabase]
          db.onversionchange = (_: dom.IDBVersionChangeEvent) => db.close()
          if !promise.trySuccess(db) then db.close()
        }
        request.onerror = (_: dom.Event) => promise.tryFailure(new RuntimeException(s"Failed to open IndexedDB: ${request.error.name}"))
        request.onblocked = (_: dom.Event) => promise.tryFailure(new RuntimeException(s"IndexedDB opening blocked: $name"))
        promise.future
    }
}
