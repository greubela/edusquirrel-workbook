package it.evadid.homepage.webElements.editor.evacuation.html.elements

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.evacuation.core.graphic.model.EvaImage
import it.evadid.evacuation.core.graphic.model.EvaImage.{DataBasedEvaImage, PathBasedEvaImage}
import org.scalajs.dom
import org.scalajs.dom.html.Image

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.Success

/** Loads images for canvases, and draws the evacuation editor's own images on its canvases, each loaded once. Canvases
  * only paint an image's element and never insert it into the page, so one element serves all of them.
  */
object ImageDrawer {
  private given ExecutionContext = ExecutionContext.global

  /** Each image's loaded element; an image that cannot be loaded stays failed and is never drawn. */
  private val loaded = EvaDataCache[EvaImage, Image](ConsoleLogger("Evacuation images"), AsyncCacheFunction(image => load(source(image))),
    retryFailedOnNextFetch = false)

  /** The image at `url`, once it has loaded; it is not kept, as uploaded pictures are large data URLs. */
  def load(url: String): Future[Image] = {
    val element = dom.document.createElement("img").asInstanceOf[Image]
    val result = Promise[Image]()
    element.addEventListener("load", (_: dom.Event) => result.trySuccess(element))
    element.addEventListener("error", (_: dom.Event) => result.tryFailure(IllegalArgumentException(s"The image ${url.take(80)} did not load")))
    element.src = url
    result.future
  }

  private def source(image: EvaImage): String = image match {
    case PathBasedEvaImage(fullFilePath) => fullFilePath
    case DataBasedEvaImage(_, fileType, fileData) => FileDescription.dataUrl("image/" + fileType, fileData)
  }

  /** Draws `image` at once if it has loaded, so that it keeps its place among the canvas's drawings, else once it has. */
  def drawImage(canvas: EvaWebCanvas, image: EvaImage, x: Double, y: Double, width: Double, height: Double, alpha: Double): Unit = {
    def draw(element: Image): Unit = canvas.drawLoadedImage(element, x, y, width, height, alpha)
    loaded.tryLoadingSync(image).fold(_ => loaded.loadAsFuture(image).foreach(draw), draw)
  }

  /** Starts loading `images`; completes once each has loaded or failed, so that a redraw then draws in order. */
  def preload(images: Seq[EvaImage]): Future[Unit] =
    Future.sequence(images.map(image => loaded.loadAsFuture(image).transform(_ => Success(())))).map(_ => ())
}
