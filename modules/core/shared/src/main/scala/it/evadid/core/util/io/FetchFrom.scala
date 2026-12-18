package it.evadid.core.util.io

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}

import scala.concurrent.Future

/** Loads files independently of the platform: the browser fetches them ([[FetchFromRemote]] in core/js), a JVM
  * implementation will read them its own way.
  */
trait FetchFrom {

  /** The file's content, cached unless `forceReload`. */
  def fetch(fileDescription: FileDescription, forceReload: Boolean = false): Future[LoadedFile]

  /** The bytes found at `url`; fails with an `IOException` when they cannot be loaded. */
  def fetchBytes(url: String): Future[Array[Byte]]

}
