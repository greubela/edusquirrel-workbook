package it.evadid.vm.state.snap

import it.evadid.core.datastructures.color.RGBColor

/** Snap's color text `r,g,b[,a]`, as in `<color>` slots and the `color` attribute of stages and sprites. */
object SnapColor {

  /** Channels are 0–255 and may carry fractions, which are rounded. Alpha is 0–1 as Snap writes it; a value above 1
    * is read as 0–255. Without alpha the color is opaque.
    */
  def parse(text: String): Option[RGBColor] = {
    val parts = text.split(",", -1).toVector.map(_.trim.toDoubleOption)
    if (parts.length != 3 && parts.length != 4) || parts.exists(_.isEmpty) then None
    else
      val nums = parts.flatten
      val Vector(red, green, blue) = nums.take(3).map(n => math.round(n).toInt)
      val alpha = nums.lift(3).fold(255)(a => if a <= 1.0 then math.round(a * 255.0).toInt else math.round(a).toInt)
      Option.when(Vector(red, green, blue, alpha).forall(c => c >= 0 && c <= 255))(RGBColor(red, green, blue, alpha))
  }

  /** `r,g,b,a` with alpha 0–1, as Snap writes it. */
  def format(color: RGBColor): String = {
    val alpha =
      if color.alpha >= 255 then "1"
      else if color.alpha <= 0 then "0"
      else BigDecimal(color.alpha / 255.0).bigDecimal.stripTrailingZeros.toPlainString
    s"${color.red},${color.green},${color.blue},$alpha"
  }
}
