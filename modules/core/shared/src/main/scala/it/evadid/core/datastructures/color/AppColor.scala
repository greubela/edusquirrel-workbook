package it.evadid.core.datastructures.color

trait AppColor {
  def toRGB: RGBColor

  def toHSB: HSBColor

  def toWebColor: WebColor

  /** The CSS `rgb(…)` form, alpha included. */
  def webStyleRgbString: String = {
    val rgb = toRGB
    val alpha = rgb.alpha / 255.0
    // Whole numbers without a fraction, as Scala.js prints them, so JVM and browser write the same text.
    val alphaText = if (alpha.isWhole) alpha.toLong.toString else alpha.toString
    "rgb(" + rgb.red + ", " + rgb.green + ", " + rgb.blue + ", " + alphaText + ")"
  }
}
