package it.evadid.core.datastructures.font

import it.evadid.core.datastructures.geometry.Dimension

/** A platform-independent description of a font used by the application.
  *
  * @param fallbacks the CSS families to take in turn where the font is not installed, such as `sans-serif`
  */
final case class AppFont(
    name: String,
    sizeInPx: Double,
    italic: Boolean = false,
    bold: Boolean = false,
    variant: String = "normal",
    fallbacks: Seq[String] = Nil
) {
  def toCssString: String = {
    val style = if (italic) "italic" else "normal"
    val weight = if (bold) 700 else 400
    s"$style $variant $weight ${sizeInPx}px '$name'${fallbacks.map(", " + _).mkString}"
  }

  /** Measures text using the native font implementation of the current platform. */
  def measureText(text: String): Dimension[Double] =
    PlatformFontMeasurer.measureText(this, text)

  /** How far the font's letters reach below the line they stand on. */
  def descent: Double = PlatformFontMeasurer.descent(this)
}

object AppFont {
  def defaultFont: AppFont = AppFont("Arial", 12)

  def AnonymousPro: AppFont = AppFont("Anonymous Pro", 32)
}

/** Contract implemented by each core platform's native text measuring backend. */
trait FontMeasurer {
  def measureText(font: AppFont, text: String): Dimension[Double]

  def descent(font: AppFont): Double
}
