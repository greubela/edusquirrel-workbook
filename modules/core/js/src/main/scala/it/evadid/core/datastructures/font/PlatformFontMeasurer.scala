package it.evadid.core.datastructures.font

import it.evadid.core.datastructures.geometry.Dimension
import org.scalajs.dom

import scala.scalajs.js

/** Measures with a canvas that belongs to no document, so that a worker measures as a page does. */
private[font] object PlatformFontMeasurer extends FontMeasurer {
  private lazy val context: dom.CanvasRenderingContext2D =
    js.Dynamic.newInstance(js.Dynamic.global.OffscreenCanvas)(1, 1).getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]

  override def measureText(font: AppFont, text: String): Dimension[Double] = {
    val metrics = measured(font, text)
    val glyphHeight = metrics.actualBoundingBoxAscent.asInstanceOf[Double] + metrics.actualBoundingBoxDescent.asInstanceOf[Double]
    // A text of spaces has no glyphs.
    Dimension(metrics.width.asInstanceOf[Double], if glyphHeight > 0 then glyphHeight else font.sizeInPx)
  }

  override def descent(font: AppFont): Double = {
    def below(baseline: String): Double = {
      context.textBaseline = baseline
      measured(font, "").fontBoundingBoxDescent.asInstanceOf[Double]
    }

    // In this order the canvas keeps its usual baseline.
    -(below("bottom") - below("alphabetic"))
  }

  private def measured(font: AppFont, text: String): js.Dynamic = {
    context.font = font.toCssString
    context.measureText(text).asInstanceOf[js.Dynamic]
  }
}
