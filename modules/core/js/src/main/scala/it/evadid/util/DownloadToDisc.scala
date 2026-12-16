package it.evadid.util

import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import org.scalajs.dom
import org.scalajs.dom.{Blob, URL}

import scala.scalajs.js
import scala.scalajs.js.typedarray.*

object DownloadToDisc {
  val instance = DownloadToDisc(Logger.withNameAndPrefixes(Some("DownloadToDiskSingletonLogger"), PrintToStdLogger.printWarnAndError))
}

case class DownloadToDisc(logger: Logger) {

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

  /** Downloads `parts` as one file of media type `mimeType` through a temporary object URL. */
  private def downloadBlob(desiredFilename: String, mimeType: String, parts: js.Array[dom.BlobPart]): Unit = {
    val url = URL.createObjectURL(new Blob(parts, new dom.BlobPropertyBag { `type` = mimeType }))
    // Revoked after the click has been handled, so the download can still read the blob.
    try triggerDownload(url, desiredFilename)
    finally js.timers.setTimeout(0)(URL.revokeObjectURL(url))
  }

  def downloadFile(desiredFilename: String, bytes: Array[Byte], mimeType: String = "application/octet-stream"): Unit =
    downloadBlob(desiredFilename, mimeType, js.Array(bytes.toTypedArray.buffer))

  def downloadFile(desiredFilename: String, content: String): Unit =
    downloadBlob(desiredFilename, "text/plain;charset=utf-8", js.Array(content))

  def downloadSvg(desiredFilename: String, svgContent: String): Unit =
    downloadBlob(desiredFilename, "image/svg+xml;charset=utf-8", js.Array(svgContent))
}
