package it.evadid.homepage.webElements.download

import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.util.io.Base64Text
import org.scalajs.dom

import scala.concurrent.{Future, Promise}

/** A drawing on the page as a PNG image to download, looking as the page shows it. */
object SvgImage {
  /** The style properties the drawings take from the page's style sheets. */
  private val Styles = Seq("fill", "fill-opacity", "stroke", "stroke-width", "stroke-linejoin", "opacity", "font-family", "font-size", "font-weight", "text-anchor")

  /** `drawing`, `width` pixels wide on white; fails where the browser cannot draw it. */
  def png(drawing: dom.svg.SVG, width: Int = 1200): Future[Array[Byte]] = {
    val copy = drawing.cloneNode(true).asInstanceOf[dom.svg.SVG]
    val height = (width * drawing.viewBox.baseVal.height / drawing.viewBox.baseVal.width).round.toInt
    val (shown, copied) = (drawing.querySelectorAll("*"), copy.querySelectorAll("*"))
    (0 until shown.length).foreach { i =>
      val computed = dom.window.getComputedStyle(shown(i))
      copied(i).setAttribute("style", Styles.map(name => s"$name:${computed.getPropertyValue(name)}").mkString(";"))
    }
    copy.setAttribute("xmlns", "http://www.w3.org/2000/svg")
    copy.setAttribute("width", width.toString)
    copy.setAttribute("height", height.toString)
    val done = Promise[Array[Byte]]()
    val image = dom.document.createElement("img").asInstanceOf[dom.html.Image]
    image.onload = _ => done.complete(scala.util.Try {
      val canvas = dom.document.createElement("canvas").asInstanceOf[dom.html.Canvas]
      canvas.width = width
      canvas.height = height
      val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
      context.fillStyle = "white"
      context.fillRect(0, 0, width, height)
      context.drawImage(image, 0, 0, width, height)
      Base64Text.read(canvas.toDataURL("image/png").split(',').last)
    })
    image.addEventListener("error", (_: dom.Event) => done.tryFailure(IllegalStateException("The browser cannot draw this image")))
    image.src = FileDescription.dataUrl("image/svg+xml", new dom.XMLSerializer().serializeToString(copy).getBytes("UTF-8"))
    done.future
  }
}
