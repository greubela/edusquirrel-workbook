package it.evadid.core.util.browser

import it.evadid.core.datastructures.file.FileDescription
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js.typedarray.ArrayBuffer

/** Reads a file the user chose or dropped: the one place the browser's file reader is used. A [[LoadedFile]] of an
  * upload is made from these bytes ([[FileFactory.fromFile]]). See `docs/architecture/editor-building-blocks.md` (FileChoice).
  */
object BrowserFiles {
  def bytes(file: dom.File): Future[Array[Byte]] = {
    val p = Promise[Array[Byte]]()
    val reader = new dom.FileReader()
    reader.onload = (_: dom.Event) => p.trySuccess(JsHelpers.decodeArrayBuffer(reader.result.asInstanceOf[ArrayBuffer]))
    reader.onerror = (event: dom.Event) => p.tryFailure(new Exception(s"Could not read '${file.name}': ${event.toString}"))
    reader.readAsArrayBuffer(file)
    p.future
  }

  /** The file as a `data:` URL of its type, for an image to show. */
  def dataUrl(file: dom.File)(using ExecutionContext): Future[String] = bytes(file).map(content =>
    FileDescription.dataUrl(Option(file.`type`).filter(_.nonEmpty).getOrElse("application/octet-stream"), content))
}
