package it.evadid.homepage.workbook.syncDestination

import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout

/** The part of the browser's IndexedDB that [[LocalIndexedDbStorageSyncHandler]] uses, kept in memory: Node and jsdom
  * have none. Requests answer in later tasks; a transaction completes once its last request has answered and rolls its
  * stores back when aborted. Tests may put any record, also one the handler would never write.
  */
final class InMemoryIndexedDb {
  /** Database name -> store name -> key -> record, as the browser would hold them. */
  private val databases = js.Map[String, js.Map[String, js.Map[String, js.Any]]]()
  private val noop: js.Function1[js.Any, Unit] = _ => ()

  private def later(work: => Unit): Unit = { setTimeout(0)(work); () }
  private def call(handler: js.Dynamic, event: js.Any = js.Dynamic.literal()): Unit =
    if !js.isUndefined(handler) && handler != null then handler.asInstanceOf[js.Function1[js.Any, Any]](event)

  private def storesOf(database: String): js.Map[String, js.Map[String, js.Any]] =
    databases.getOrElse(database, { val created = js.Map[String, js.Map[String, js.Any]](); databases(database) = created; created })

  /** Puts `record` under `key` as is, creating the database and store if needed. */
  def put(database: String, store: String, key: String, record: js.Any): Unit = {
    val stores = storesOf(database)
    stores.getOrElseUpdate(store, js.Map[String, js.Any]())(key) = record
  }

  /** The records of `store`, by key. */
  def records(database: String, store: String): Map[String, js.Any] =
    databases.get(database).flatMap(_.get(store)).fold(Map.empty[String, js.Any])(_.toMap)

  val factory: js.Dynamic = js.Dynamic.literal(open = ((name: String, _: Int) => {
    val request = js.Dynamic.literal(result = null, error = null)
    later {
      val created = !databases.contains(name)
      request.result = database(storesOf(name))
      if created then call(request.onupgradeneeded)
      call(request.onsuccess)
    }
    request
  }): js.Function2[String, Int, js.Dynamic])

  private def database(stores: js.Map[String, js.Map[String, js.Any]]): js.Dynamic = js.Dynamic.literal(
    objectStoreNames = js.Dynamic.literal(contains = ((name: String) => stores.contains(name)): js.Function1[String, Boolean]),
    createObjectStore = ((name: String, _: js.Any) => { stores(name) = js.Map[String, js.Any](); () }): js.Function2[String, js.Any, Unit],
    close = (() => ()): js.Function0[Unit],
    onversionchange = noop,
    transaction = ((names: js.Array[String], _: String) => transaction(stores, names.toSeq)): js.Function2[js.Array[String], String, js.Dynamic])

  private def transaction(stores: js.Map[String, js.Map[String, js.Any]], names: Seq[String]): js.Dynamic = {
    val snapshot = names.map(name => name -> stores.get(name).map(_.toMap)).toMap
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
      snapshot.foreach((name, records) => records.fold(stores.remove(name))(saved => stores(name) = js.Map(saved.toSeq*)))
      later(call(tx.onabort))
    }): js.Function0[Unit])
    tx.updateDynamic("objectStore")(((name: String) => {
      def store = stores.getOrElse(name, throw js.JavaScriptException(js.Error(s"NotFoundError: $name")))
      js.Dynamic.literal(
        get = ((key: String) => request(_ => store.getOrElse(key, js.undefined))): js.Function1[String, js.Dynamic],
        put = ((record: js.Dynamic) => { store(record.id.asInstanceOf[String]) = record; request(_ => record.id) }): js.Function1[js.Dynamic, js.Dynamic],
        delete = ((key: String) => { store.remove(key); request(_ => js.undefined) }): js.Function1[String, js.Dynamic],
        clear = (() => { store.clear(); request(_ => js.undefined) }): js.Function0[js.Dynamic],
        getAllKeys = (() => request(_ => js.Array(store.keys.toSeq*))): js.Function0[js.Dynamic],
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
  /** Installs a fresh, empty IndexedDB as the window's while `body` runs, and restores the previous one after it
    * has settled.
    */
  def installedDuring[T](body: InMemoryIndexedDb => scala.concurrent.Future[T])(using scala.concurrent.ExecutionContext): scala.concurrent.Future[T] = {
    val window = js.Dynamic.global.window
    val previous = js.Object.getOwnPropertyDescriptor(window.asInstanceOf[js.Object], "indexedDB")
    val db = InMemoryIndexedDb()
    window.updateDynamic("indexedDB")(db.factory)
    def restore(): Unit =
      if js.isUndefined(previous) then js.special.delete(window, "indexedDB")
      else js.Object.defineProperty(window.asInstanceOf[js.Object], "indexedDB", previous)
    scala.util.Try(body(db)).fold(scala.concurrent.Future.failed, identity).transform { result => restore(); result }
  }
}
