package it.evadid.homepage.webElements.download

import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.util.io.Base64Text
import org.scalajs.dom

import scala.concurrent.{Future, Promise}

/** SVG drawings as PNG images to download. */
object SvgImage {
  /** The style properties the drawings take from the page's style sheets. */
  private val Styles = Seq("r", "fill", "fill-opacity", "stroke", "stroke-width", "stroke-linejoin", "stroke-linecap", "opacity", "font-family", "font-size", "font-weight", "text-anchor")

  /** What is behind `drawing` on the page: the nearest background colour among it and the elements around it. */
  private def background(drawing: dom.Element): Option[String] =
    Iterator.iterate(Option(drawing))(_.flatMap(element => Option(element.parentNode)).collect { case parent: dom.Element => parent })
      .takeWhile(_.nonEmpty).flatten
      .map(dom.window.getComputedStyle(_).backgroundColor).find(color => !Seq("", "transparent", "rgba(0, 0, 0, 0)").contains(color))

  /** `drawing`, shown on the page, as the page shows it: `width` pixels wide on its background there; fails where the
    * browser cannot draw it.
    */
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
    png(new dom.XMLSerializer().serializeToString(copy), width, height, background(drawing).getOrElse("white"))
  }

  /** The SVG document `svg`, `width` by `height` pixels on `behind` (a CSS color); fails where the browser cannot draw it. */
  def png(svg: String, width: Int, height: Int, behind: String): Future[Array[Byte]] = {
    val done = Promise[Array[Byte]]()
    val image = dom.document.createElement("img").asInstanceOf[dom.html.Image]
    image.onload = _ => done.complete(scala.util.Try {
      val canvas = dom.document.createElement("canvas").asInstanceOf[dom.html.Canvas]
      canvas.width = width
      canvas.height = height
      val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
      context.fillStyle = behind
      context.fillRect(0, 0, width, height)
      context.drawImage(image, 0, 0, width, height)
      Base64Text.read(canvas.toDataURL("image/png").split(',').last)
    })
    image.addEventListener("error", (_: dom.Event) => done.tryFailure(IllegalStateException("The browser cannot draw this image")))
    image.src = FileDescription.dataUrl("image/svg+xml", svg.getBytes("UTF-8"))
    done.future
  }
}
