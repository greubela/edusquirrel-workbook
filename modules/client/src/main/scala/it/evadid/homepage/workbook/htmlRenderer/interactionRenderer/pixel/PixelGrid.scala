package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import com.raquo.laminar.keys.HtmlAttr
import it.evadid.workbook.interactions.pixel.{BinaryPixelImage, PixelPosition}

/** Pictures of pixels: as a table with numbered rows and columns whose fields the task makes, and small, without. */
object PixelGrid {
  private val headerScope = new HtmlAttr[String]("scope", StringAsIsCodec)

  /** A table of `rows` × `columns` fields under `name`, each the `field` of its place, an element of class `pixel-cell`. */
  def apply(rows: Int, columns: Int, name: Signal[String], field: PixelPosition => HtmlElement): HtmlElement =
    div(cls := "pixel-grid-scroll", table(
      cls := "pixel-grid", caption(text <-- name),
      thead(tr(th(), (0 until columns).map(c => th(headerScope := "col", (c + 1).toString)))),
      tbody((0 until rows).map(r => tr(th(headerScope := "row", (r + 1).toString),
        (0 until columns).map(c => td(field(PixelPosition(r, c)))))))))

  /** What a field shows for its pixel. */
  def digit(on: Boolean): String = if on then "1" else "0"

  /** `image` as a small picture without text. */
  def small(image: BinaryPixelImage): HtmlElement = span(cls := "pixel-picture", aria.hidden := true, styleProp("--columns") := image.columns.toString,
    image.pixels.map(on => span(cls("pixel-picture__on") := on)))
}
