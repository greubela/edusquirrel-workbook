package it.evadid.vm.state.snap

import it.evadid.core.datastructures.color.RGBColor

/** Snap's color text `r,g,b[,a]`, as in `<color>` slots and the `color` attribute of stages and sprites; it is read
  * as every color text is read ([[RGBColor.parse]]).
  */
object SnapColor {

  /** `r,g,b,a` with alpha 0–1, as Snap writes it. */
  def format(color: RGBColor): String = {
    val alpha =
      if color.alpha >= 255 then "1"
      else if color.alpha <= 0 then "0"
      else BigDecimal(color.alpha / 255.0).bigDecimal.stripTrailingZeros.toPlainString
    s"${color.red},${color.green},${color.blue},$alpha"
  }
}
