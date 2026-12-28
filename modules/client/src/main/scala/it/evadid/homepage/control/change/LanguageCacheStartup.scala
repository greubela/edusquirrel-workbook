package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Failure, Success, Try}
import scala.util.control.NonFatal

/** Restores the cached language maps, then refreshes them from the site. The injected scheduler yields a browser task
  * after a cache hit, so that the refresh cannot delay rendering the cached texts; without a usable cache the refresh
  * starts at once. The page never waits for it: its signals follow the maps. The returned future ends with the first
  * refresh, failed if it failed (`reportFailure` has reported it), so that a caller can wait for the loaded maps.
  */
private[homepage] object LanguageCacheStartup {
  def run(readLocal: () => Future[ParsedTriples],
      installLocal: ParsedTriples => Unit,
      refresh: () => Future[?],
      scheduleRefresh: (() => Unit) => Unit,
      reportFailure: Throwable => Unit)(using ExecutionContext): Future[Unit] = {
    val refreshed = Promise[Unit]()

    def refreshRemote(): Unit =
      Try(refresh()).fold(Future.failed, identity).onComplete {
        case Success(_) => refreshed.trySuccess(())
        case Failure(error) =>
          reportFailure(error)
          refreshed.tryFailure(error)
      }

    Try(readLocal()).fold(Future.failed, identity).onComplete {
      case Success(triples) if triples.size > 0 =>
        try {
          installLocal(triples)
          scheduleRefresh(() => refreshRemote())
        } catch {
          case NonFatal(error) => reportFailure(error); refreshRemote()
        }
      case Success(_) => refreshRemote()
      case Failure(error) => reportFailure(error); refreshRemote()
    }
    refreshed.future
  }
}
