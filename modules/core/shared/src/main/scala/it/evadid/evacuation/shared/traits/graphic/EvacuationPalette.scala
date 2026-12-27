package it.evadid.evacuation.shared.traits.graphic

import it.evadid.core.datastructures.color.RGBColor

/** The colours of evacuation drawings by role. The values live in `colors.css` (`--color-evacuation-<token>`), like
  * every colour; the client reads them where it draws ([[fromTokens]]).
  */
final case class EvacuationPalette(
    background: RGBColor,
    ink: RGBColor,
    edge: RGBColor,
    exit: RGBColor,
    exitOutline: RGBColor,
    router: RGBColor,
    occupiedRouter: RGBColor,
    selection: RGBColor,
    personsLabel: RGBColor,
    personsLabelOutline: RGBColor,
    waitingLabel: RGBColor,
    safeLabel: RGBColor,
    labelText: RGBColor,
    safeLabelText: RGBColor,
    emptyEdge: RGBColor,
    fullEdge: RGBColor
)

object EvacuationPalette {
  /** The palette whose colour of each role is `color(name)`, the role's name in `colors.css` without
    * `--color-evacuation-`.
    */
  def fromTokens(color: String => RGBColor): EvacuationPalette = EvacuationPalette(
    background = color("background"),
    ink = color("ink"),
    edge = color("edge"),
    exit = color("exit"),
    exitOutline = color("exit-outline"),
    router = color("router"),
    occupiedRouter = color("occupied-router"),
    selection = color("selection"),
    personsLabel = color("persons-label"),
    personsLabelOutline = color("persons-label-outline"),
    waitingLabel = color("waiting-label"),
    safeLabel = color("safe-label"),
    labelText = color("label-text"),
    safeLabelText = color("safe-label-text"),
    emptyEdge = color("empty-edge"),
    fullEdge = color("full-edge"))
}
