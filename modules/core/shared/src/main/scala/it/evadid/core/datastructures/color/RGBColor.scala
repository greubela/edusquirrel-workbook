package it.evadid.core.datastructures.color

import it.evadid.core.util.text.Hex
import upickle.default.{ReadWriter, readwriter}

case class RGBColor(red: Int, green: Int, blue: Int, alpha: Int = 255) extends AppColor {

  def toRGB: RGBColor = this

  def toHex(prefix: String = "#"): String =
    prefix + Hex.lower(Array(red, green, blue).map(_.toByte))

  /** The web's text of the colour: `#rrggbb`, with its alpha as two more digits where it is not opaque. */
  def webText: String = toHex() + (if alpha == 255 then "" else Hex.lower(Array(alpha.toByte)))

  override def toWebColor: WebColor = WebColorHexString(toHex(""))

  /** After the conversion of `java.awt.Color.RGBtoHSB` (https://developer.classpath.org/doc/java/awt/Color-source.html). */
  def toHSB: HSBColor = {
    val max = red max green max blue
    val min = red min green min blue
    val brightness = max / 255.0
    val saturation = if (max == 0) 0.0 else (max - min).toDouble / max
    val hue =
      if (saturation == 0.0) 0.0
      else {
        val delta = (max - min) * 6.0
        val raw =
          if (red == max) (green - blue) / delta
          else if (green == max) 1.0 / 3 + (blue - red) / delta
          else 2.0 / 3 + (red - green) / delta
        if (raw < 0) raw + 1 else raw
      }
    HSBColor(hue, saturation, brightness)
  }

}

object RGBColor {

  /** Stored as its [[webText]]. */
  given ReadWriter[RGBColor] = readwriter[String].bimap[RGBColor](_.webText,
    text => parse(text).getOrElse(throw new IllegalArgumentException(s"'$text' is no color")))

  /** The one reading of a color text: a channel list `r,g,b[,a]` (channels 0–255, fractions rounded; alpha 0–1 as Snap
    * writes it, a value above 1 read as 0–255, opaque without it) or a web color (a name, `#rgb`, `#rrggbb`,
    * `#rrggbbaa`, `rgb(...)`).
    */
  def parse(text: String): Option[RGBColor] = {
    val value = text.trim
    if value.isEmpty then None
    else channels(value).orElse(hexWithAlpha(value)).orElse(scala.util.Try(WebColor(value).toRGB).toOption)
  }

  private def hexWithAlpha(text: String): Option[RGBColor] =
    Option.when(text.matches("#[0-9a-fA-F]{8}"))(fromPureSixDigitHex(text.slice(1, 7)).copy(alpha = Integer.parseInt(text.drop(7), 16)))

  private def channels(text: String): Option[RGBColor] = {
    val parts = text.split(",", -1).toVector.map(_.trim.toDoubleOption)
    if (parts.length != 3 && parts.length != 4) || parts.exists(_.isEmpty) then None
    else
      val nums = parts.flatten
      val Vector(red, green, blue) = nums.take(3).map(n => math.round(n).toInt)
      val alpha = nums.lift(3).fold(255)(a => if a <= 1.0 then math.round(a * 255.0).toInt else math.round(a).toInt)
      Option.when(Vector(red, green, blue, alpha).forall(c => c >= 0 && c <= 255))(RGBColor(red, green, blue, alpha))
  }

  def fromPureSixDigitHex(sixDigitHex: String): RGBColor = {
    val r = Integer.parseInt(sixDigitHex.substring(0, 2), 16)
    val g = Integer.parseInt(sixDigitHex.substring(2, 4), 16)
    val b = Integer.parseInt(sixDigitHex.substring(4, 6), 16)
    RGBColor(r, g, b)
  }

  val red: RGBColor = new RGBColor(255, 0, 0)
  val green: RGBColor = new RGBColor(0, 128, 0)
  val blue: RGBColor = new RGBColor(0, 0, 255)
  val white: RGBColor = new RGBColor(255, 255, 255)
  val black: RGBColor = new RGBColor(0, 0, 0);
  val yellow: RGBColor = new RGBColor(255, 255, 0)

  val darkGreen: RGBColor = new RGBColor(0, 50, 0)
  val transparent: RGBColor = new RGBColor(0, 0, 0, 0)

  def getColorGradientHSB(startColor: HSBColor, destColor: HSBColor, percent: Double, incHue: Boolean = true): HSBColor = {

    val savePercent = if (percent < 0) 0 else if (percent > 1) 1 else percent

    val destHue =
      if (incHue && destColor.hue < startColor.hue) destColor.hue + 1.0
      else if (!incHue && destColor.hue > startColor.hue) destColor.hue - 1.0
      else destColor.hue

    val hueDiff: Double = destHue - startColor.hue
    val brightDiff = destColor.brightness - startColor.brightness
    val satDiff = destColor.saturation - startColor.saturation

    val curHue: Double = ((startColor.hue + savePercent * hueDiff) % 1 + 1) % 1
    val curSat: Double = startColor.saturation + savePercent * satDiff
    val curBri: Double = startColor.brightness + savePercent * brightDiff

    HSBColor(curHue, curSat, curBri)
  }

  def getColorGradientRGB(startColor: RGBColor, destColor: RGBColor, percent: Double, incHue: Boolean = true): RGBColor = {
    val res = getColorGradientHSB(startColor.toHSB, destColor.toHSB, percent, incHue)
    res.toRGB
  }

}

