package it.evadid.core.datastructures.font

import it.evadid.core.datastructures.geometry.Dimension

import java.awt.Font
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform

private[font] object PlatformFontMeasurer extends FontMeasurer {
  private val renderingContext = new FontRenderContext(new AffineTransform(), true, true)

  override def measureText(font: AppFont, text: String): Dimension[Double] = {
    val bounds = platformFont(font).getStringBounds(text, renderingContext)
    Dimension(bounds.getWidth, bounds.getHeight)
  }

  override def descent(font: AppFont): Double = platformFont(font).getLineMetrics("", renderingContext).getDescent

  private def platformFont(font: AppFont): Font = {
    val style =
      (if (font.bold) Font.BOLD else Font.PLAIN) |
        (if (font.italic) Font.ITALIC else Font.PLAIN)
    new Font(font.name, style, math.max(1, font.sizeInPx.round.toInt))
      .deriveFont(font.sizeInPx.toFloat)
  }
}
