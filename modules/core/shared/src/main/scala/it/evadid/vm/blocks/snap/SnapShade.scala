package it.evadid.vm.blocks.snap

/** A color as Snap calculates with them (`morphic.js`, `Color`): channels from 0 to 255 stay fractions while mixing and
  * are rounded only when painted.
  */
private[snap] final case class SnapShade(red: Double, green: Double, blue: Double) {
  def darker(percent: Double = SnapShade.UsualPercent): SnapShade = mixed(percent, SnapShade.Black)

  def lighter(percent: Double = SnapShade.UsualPercent): SnapShade = mixed(percent, SnapShade.White)

  /** This color with `percent` of `other` in it. */
  private def mixed(percent: Double, other: SnapShade): SnapShade = {
    val own = (100 - percent) / 100
    SnapShade(red * own + other.red * (1 - own), green * own + other.green * (1 - own), blue * own + other.blue * (1 - own))
  }

  def css: String = s"rgb(${math.round(red)},${math.round(green)},${math.round(blue)})"
}

private[snap] object SnapShade {
  /** Snap's `darker()` and `lighter()` without an amount keep 0.8333 of the color. */
  private val UsualPercent = 16.67

  val Black: SnapShade = SnapShade(0, 0, 0)
  val White: SnapShade = SnapShade(255, 255, 255)
}
