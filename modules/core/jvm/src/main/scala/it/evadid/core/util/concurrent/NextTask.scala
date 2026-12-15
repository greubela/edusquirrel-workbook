package it.evadid.core.util.concurrent

import scala.concurrent.Future

/** Continues work in a later task of the event loop; on the JVM, which has none, at once. */
object NextTask {
  def apply(): Future[Unit] = Future.unit
}
