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

object AppColor {



  /*
    def getStyle(): CSSStyleDeclaration = {
    val appDiv = document.getElementById("app")
    val style = window.getComputedStyle(appDiv)
    style
  }
  
*/
  /*
  lazy val cssBackgroundDark: RGBColor = readColorFromCSS("--color-background-dark")
  lazy val cssBackgroundDarkLighter: RGBColor = readColorFromCSS("--color-background-dark-lighter")
  lazy val cssBackgroundLightInput: RGBColor = readColorFromCSS("--color-input-light")
  
    lazy val cssBackgroundDark: RGBColor = RGBColor.red
    lazy val cssBackgroundDarkLighter: RGBColor = RGBColor.yellow
    lazy val cssBackgroundLightInput: RGBColor = RGBColor.green
  
  lazy val cssContrastColorMain: RGBColor = readColorFromCSS("--color-main-contrast")
  lazy val cssContrastColorMainLighter: RGBColor = readColorFromCSS("--color-main-contrast-lighter")*/
}
