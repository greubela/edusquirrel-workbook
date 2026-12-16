package it.evadid.util

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.util.FileFactory.{InternetResourceFileDescription, UploadedResourceFileDescription}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import org.scalajs.dom

import java.io.IOException
import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js.Thenable.Implicits.*

object FetchFromRemote {
  lazy val singleton = FetchFromRemote(
    Logger.withNameAndPrefixes(Some("FetchFromRemoteLogger"), PrintToStdLogger.printWarnAndError),
    ExecutionContext.global
  )
}

case class FetchFromRemote(logger: Logger, ec: ExecutionContext) {

  given ExecutionContext = ec

  private[util] def fetch(fileDescription: FileDescription, forceReload: Boolean = false): Future[LoadedFile] = cache.loadAsFuture(fileDescription, forceReload)

  private val cache: EvaDataCache[FileDescription, LoadedFile] = EvaDataCache(logger, AsyncCacheFunction(file => file.match {
    case u: UploadedResourceFileDescription => JsHelpers.fileBytes(u.file).map(LoadedFile(file, _))
    case i: InternetResourceFileDescription => executeFetch(i.url.href).map(LoadedFile(file, _))
    case _ => file.loadData()
  }))


  private[util] def executeFetch(url: String): Future[Array[Byte]] = {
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
}


