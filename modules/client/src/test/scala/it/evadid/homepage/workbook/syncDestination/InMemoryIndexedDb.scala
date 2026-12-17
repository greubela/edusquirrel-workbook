package it.evadid.homepage.workbook.syncDestination

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout
import scala.util.Try

/** The part of the browser's IndexedDB that [[LocalIndexedDbStorageSyncHandler]] and [[LocalIndexedDbEventStore]] use,
  * kept in memory: Node and jsdom have none. Requests answer in later tasks; a transaction completes once its last
  * request has answered and rolls its stores back when aborted. Opening a newer version runs the upgrade in its own
  * transaction before the database opens. Tests may put any record, also one the handlers would never write; a
  * database they put records in has version 1.
  */
final class InMemoryIndexedDb {
  /** Database name -> store name -> key -> record, as the browser would hold them. */
  private val databases = js.Map[String, js.Map[String, js.Map[String, js.Any]]]()
  private val versions = js.Map[String, Int]()
  private val noop: js.Function1[js.Any, Unit] = _ => ()

  private def later(work: => Unit): Unit = {
    setTimeout(0)(work);
    ()
  }

  private def call(handler: js.Dynamic, event: js.Any = js.Dynamic.literal()): Unit =
    if !js.isUndefined(handler) && handler != null then handler.asInstanceOf[js.Function1[js.Any, Any]](event)

  private def storesOf(database: String): js.Map[String, js.Map[String, js.Any]] =
    databases.getOrElse(database, {
      val created = js.Map[String, js.Map[String, js.Any]]();
      databases(database) = created;
      created
    })

  /** Puts `record` under `key` as is, creating the database and store if needed. */
  def put(database: String, store: String, key: String, record: js.Any): Unit = {
    val stores = storesOf(database)
    stores.getOrElseUpdate(store, js.Map[String, js.Any]())(key) = record
  }

  /** The records of `store`, by key. */
  def records(database: String, store: String): Map[String, js.Any] =
    databases.get(database).flatMap(_.get(store)).fold(Map.empty[String, js.Any])(_.toMap)

  val factory: js.Dynamic = js.Dynamic.literal(open = ((name: String, version: Int) => {
    val request = js.Dynamic.literal(result = null, error = null, transaction = null)
    later {
      val oldVersion = if databases.contains(name) then versions.getOrElse(name, 1) else 0
      val stores = storesOf(name)
      request.result = database(stores)
      if oldVersion < version then {
        versions(name) = version
        val upgrade = transaction(stores, stores.keys.toSeq, upgrading = true)
        request.transaction = upgrade
        upgrade.oncomplete = ((_: js.Any) => call(request.onsuccess)): js.Function1[js.Any, Unit]
        call(request.onupgradeneeded, js.Dynamic.literal(oldVersion = oldVersion))
      } else call(request.onsuccess)
    }
    request
  }): js.Function2[String, Int, js.Dynamic])

  private def database(stores: js.Map[String, js.Map[String, js.Any]]): js.Dynamic = js.Dynamic.literal(
    objectStoreNames = js.Dynamic.literal(contains = ((name: String) => stores.contains(name)): js.Function1[String, Boolean]),
    createObjectStore = ((name: String, _: js.Any) => {
      stores(name) = js.Map[String, js.Any]();
      ()
    }): js.Function2[String, js.Any, Unit],
    deleteObjectStore = ((name: String) => {
      stores.remove(name);
      ()
    }): js.Function1[String, Unit],
    close = (() => ()): js.Function0[Unit],
    onversionchange = noop,
    transaction = ((names: js.Array[String], _: String) => transaction(stores, names.toSeq)): js.Function2[js.Array[String], String, js.Dynamic])

  /** An upgrade transaction reaches every store, also those it creates. */
  private def transaction(stores: js.Map[String, js.Map[String, js.Any]], names: Seq[String], upgrading: Boolean = false): js.Dynamic = {
    val snapshot = (if upgrading then Map.empty else names.map(name => name -> stores.get(name).map(_.toMap)).toMap)
    val tx = js.Dynamic.literal(pending = 0, finished = false)

    def finishIfIdle(): Unit = later {
      if !tx.finished.asInstanceOf[Boolean] && tx.pending.asInstanceOf[Int] == 0 then {
        tx.finished = true
        call(tx.oncomplete)
      }
    }

    /** A request whose result `answer` computes when it runs; `again` re-arms it, as a cursor's `continue` does. */
    def request(answer: js.Dynamic => js.Any): js.Dynamic = {
      val created = js.Dynamic.literal(result = null, error = null)

      def run(): Unit = {
        tx.pending = tx.pending.asInstanceOf[Int] + 1
        later {
          if !tx.finished.asInstanceOf[Boolean] then {
            created.result = answer(created)
            tx.pending = tx.pending.asInstanceOf[Int] - 1
            call(created.onsuccess)
            finishIfIdle()
          }
        }
      }

      created.updateDynamic("again")((() => run()): js.Function0[Unit])
      run()
      created
    }

    tx.updateDynamic("abort")((() => if !tx.finished.asInstanceOf[Boolean] then {
      tx.finished = true
      snapshot.foreach((name, records) => records.fold(stores.remove(name))(saved => stores(name) = js.Map(saved.toSeq *)))
      later(call(tx.onabort))
    }): js.Function0[Unit])
    tx.updateDynamic("objectStore")(((name: String) => {
      def store = stores.getOrElse(name, throw js.JavaScriptException(js.Error(s"NotFoundError: $name")))

      js.Dynamic.literal(
        get = ((key: String) => request(_ => store.getOrElse(key, js.undefined))): js.Function1[String, js.Dynamic],
        put = ((record: js.Dynamic) => {
          store(record.id.asInstanceOf[String]) = record;
          request(_ => record.id)
        }): js.Function1[js.Dynamic, js.Dynamic],
        delete = ((key: String) => {
          store.remove(key);
          request(_ => js.undefined)
        }): js.Function1[String, js.Dynamic],
        clear = (() => {
          store.clear();
          request(_ => js.undefined)
        }): js.Function0[js.Dynamic],
        getAllKeys = (() => request(_ => js.Array(store.keys.toSeq *))): js.Function0[js.Dynamic],
        getAll = ((range: js.UndefOr[js.Dynamic]) => request(_ => js.Array(store.toSeq.sortBy(_._1).collect {
          case (key, record) if range.forall(InMemoryIndexedDb.inRange(_, key)) => record
        } *))): js.Function1[js.UndefOr[js.Dynamic], js.Dynamic],
        openCursor = (() => {
          val entries = store.toSeq
          val position = js.Dynamic.literal(index = 0)
          request { self =>
            val index = position.index.asInstanceOf[Int]
            if index >= entries.size then null
            else js.Dynamic.literal(value = entries(index)._2, continue = (() => {
              position.index = index + 1
              self.again()
              ()
            }): js.Function0[Unit])
          }
        }): js.Function0[js.Dynamic])
    }): js.Function1[String, js.Dynamic])
    finishIfIdle()
    tx
  }
}

object InMemoryIndexedDb {
  /** Whether `key` lies in `range`, a key range of strings as [[keyRanges]] makes them. */
  private def inRange(range: js.Dynamic, key: String): Boolean = {
    val lower = range.lower.asInstanceOf[String]
    val upper = range.upper.asInstanceOf[String]
    (if range.lowerOpen.asInstanceOf[Boolean] then key > lower else key >= lower) &&
      (if range.upperOpen.asInstanceOf[Boolean] then key < upper else key <= upper)
  }

  /** The browser's `IDBKeyRange`, for ranges of strings. */
  private val keyRanges: js.Dynamic = js.Dynamic.literal(bound = ((lower: String, upper: String, lowerOpen: js.UndefOr[Boolean],
    upperOpen: js.UndefOr[Boolean]) => js.Dynamic.literal(lower = lower, upper = upper, lowerOpen = lowerOpen.getOrElse(false),
    upperOpen = upperOpen.getOrElse(false))): js.Function4[String, String, js.UndefOr[Boolean], js.UndefOr[Boolean], js.Dynamic])

  /** Installs a fresh, empty IndexedDB as the window's while `body` runs, and restores the previous one after it
    * has settled.
    */
  def installedDuring[T](body: InMemoryIndexedDb => Future[T])(using ExecutionContext): Future[T] = {
    val window = js.Dynamic.global.window
    val previous = js.Object.getOwnPropertyDescriptor(window.asInstanceOf[js.Object], "indexedDB")
    val global = js.Dynamic.global.globalThis
    val previousRanges = js.Object.getOwnPropertyDescriptor(global.asInstanceOf[js.Object], "IDBKeyRange")
    val db = InMemoryIndexedDb()
    window.updateDynamic("indexedDB")(db.factory)
    global.updateDynamic("IDBKeyRange")(keyRanges)

    def restore(): Unit = {
      if js.isUndefined(previous) then js.special.delete(window, "indexedDB")
      else js.Object.defineProperty(window.asInstanceOf[js.Object], "indexedDB", previous)
      if js.isUndefined(previousRanges) then js.special.delete(global, "IDBKeyRange")
      else js.Object.defineProperty(global.asInstanceOf[js.Object], "IDBKeyRange", previousRanges)
    }

    Try(body(db)).fold(Future.failed, identity).transform { result => restore(); result }
  }
}
