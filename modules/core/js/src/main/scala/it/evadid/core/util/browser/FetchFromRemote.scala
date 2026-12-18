package it.evadid.core.util.browser

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.browser.FileFactory.{InternetResourceFileDescription, UploadedResourceFileDescription}
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import org.scalajs.dom

import java.io.IOException
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js.typedarray.ArrayBuffer
import scala.scalajs.js.Thenable.Implicits.*
import it.evadid.core.util.io.FetchFrom

object FetchFromRemote {
  lazy val singleton = FetchFromRemote(
    Logger.withNameAndPrefixes(Some("FetchFromRemoteLogger"), PrintToStdLogger.printWarnAndError),
    ExecutionContext.global
  )
}

/** The browser's [[FetchFrom]]: fetches URLs and reads files the user chose or dropped. */
case class FetchFromRemote(logger: Logger, ec: ExecutionContext) extends FetchFrom {

  given ExecutionContext = ec

  override def fetch(fileDescription: FileDescription, forceReload: Boolean): Future[LoadedFile] = cache.loadAsFuture(fileDescription, forceReload)

  private val cache: EvaDataCache[FileDescription, LoadedFile] = EvaDataCache(logger, AsyncCacheFunction(file => file.match {
  case u: UploadedResourceFileDescription => readFile(u.file).map(LoadedFile(file, _))
  case i: InternetResourceFileDescription => fetchBytes(i.url.href).map(LoadedFile(file, _))
  case _ => file.loadData()
  }))


  override def fetchBytes(url: String): Future[Array[Byte]] = {
    dom.fetch(url).toFuture
      .recoverWith { case err =>
        Future.failed(new IOException(s"Unknown Error while fetching '$url': ${err.toString}"))
      }(using ec)
      .flatMap { response =>
        if (!response.ok)
          Future.failed(new IOException(s"IO Error while fetching '$url': response status ${response.status}"))
        else
          response.arrayBuffer().toFuture.map(JsHelpers.decodeArrayBuffer).recoverWith { case err =>
            Future.failed(new IOException(s"Error loading buffer after fetching '$url': ${err.toString}"))
          }
      }
  }

  /** The bytes of a file the user chose or dropped, read by the browser's file reader. */
  def readFile(file: dom.File): Future[Array[Byte]] = {
    val p = Promise[Array[Byte]]()
    val reader = new dom.FileReader()
    reader.onload = (_: dom.Event) => p.trySuccess(JsHelpers.decodeArrayBuffer(reader.result.asInstanceOf[ArrayBuffer]))
    reader.onerror = (event: dom.Event) => p.tryFailure(new Exception(s"Could not read '${file.name}': ${event.toString}"))
    reader.readAsArrayBuffer(file)
    p.future
  }
}
