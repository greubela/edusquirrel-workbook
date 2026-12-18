package it.evadid.core.util.io

import java.nio.charset.StandardCharsets

/** Hands a file to the user independently of the platform: the browser downloads it ([[DownloadToDisc]] in
  * core/js), a JVM implementation will save it its own way.
  */
trait DownloadTo {

  /** Offers `bytes` as a file named `desiredFilename` of media type `mimeType`. */
  def downloadFile(desiredFilename: String, bytes: Array[Byte], mimeType: String = "application/octet-stream"): Unit

  def downloadFile(desiredFilename: String, content: String): Unit =
    downloadFile(desiredFilename, content.getBytes(StandardCharsets.UTF_8), "text/plain;charset=utf-8")

  def downloadSvg(desiredFilename: String, svgContent: String): Unit =
    downloadFile(desiredFilename, svgContent.getBytes(StandardCharsets.UTF_8), "image/svg+xml;charset=utf-8")

}
