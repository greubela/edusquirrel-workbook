package it.evadid.core.util.browser

import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import org.scalajs.dom
import org.scalajs.dom.{Blob, URL}

import scala.scalajs.js
import scala.scalajs.js.typedarray.*
import it.evadid.core.util.io.DownloadTo

object DownloadToDisc {
  val instance = DownloadToDisc(Logger.withNameAndPrefixes(Some("DownloadToDiskSingletonLogger"), PrintToStdLogger.printWarnAndError))
}

/** The browser's download of a file. */
case class DownloadToDisc(logger: Logger) extends DownloadTo {

  private def triggerDownload(url: String, filename: String): Unit = {
    val anchor = dom.document.createElement("a").asInstanceOf[dom.html.Anchor]
    anchor.href = url
    anchor.download = filename
    anchor.style.display = "none"

    dom.document.body.appendChild(anchor)
    try anchor.click()
    finally anchor.remove()
  }

  def downloadFromUrl(desiredName: String, url: URL): Unit = {
    triggerDownload(url.toString, desiredName)
  }

  override def downloadFile(desiredFilename: String, bytes: Array[Byte], mimeType: String): Unit = {
    val url = URL.createObjectURL(new Blob(js.Array(bytes.toTypedArray.buffer), new dom.BlobPropertyBag {
      `type` = mimeType
    }))
    // Revoked after the click has been handled, so the download can still read the blob.
    try triggerDownload(url, desiredFilename)
    finally js.timers.setTimeout(0)(URL.revokeObjectURL(url))
  }
}
