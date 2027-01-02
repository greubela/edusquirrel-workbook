package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.font.AppFont

/** A placed part of a drawn program: what it shows, its size and its place in the figure around it. */
private[snap] final case class SnapFigure(look: SnapFigure.Look, width: Double, height: Double, parts: Vector[SnapFigure] = Vector.empty,
    x: Double = 0, y: Double = 0) {
  def right: Double = x + width

  def bottom: Double = y + height

  def at(left: Double, top: Double): SnapFigure = copy(x = left, y = top)

  /** How far it reaches with all its parts (Snap's `fullBounds`), from its own top left corner. */
  lazy val reach: (Double, Double) = parts.foldLeft((width, height)) { case ((across, down), part) =>
    (math.max(across, part.x + part.reach._1), math.max(down, part.y + part.reach._2))
  }

  /** Itself and all figures in it, each with its place from this figure's parent. */
  def flattened: Vector[(SnapFigure, Double, Double)] =
    (this, x, y) +: parts.flatMap(_.flattened.map((figure, left, top) => (figure, x + left, y + top)))
}

private[snap] object SnapFigure {
  /** The color of a block: its category's, or a lighter one on a block of the same category (Snap's zebra coloring). */
  final case class Tone(category: SnapCategory, isLight: Boolean) {
    val color: SnapShade = if isLight then category.color.lighter(40) else category.color
    val bright: SnapShade = color.lighter(Tone.Contrast)
    val dark: SnapShade = color.darker(Tone.Contrast)
    val letters: SnapShade = if isLight then SnapShade.Black else SnapShade.White
    /** The embossing of letters and symbols: above them on a dark block, below them on a light one. */
    val relief: Relief = if isLight then Relief(color.lighter(50), 1) else signRelief

    /** The embossing of symbols with a color of their own. */
    def signRelief: Relief = Relief(color.darker(25), -1)
  }

  object Tone {
    private val Contrast = 65.0
  }

  /** A second drawing of letters or a symbol in `color`, `offset` pixels to the right of them and below. */
  final case class Relief(color: SnapShade, offset: Double)

  enum Look {
    /** Shows only its parts. */
    case Plain
    case Block(block: SnapBlock, tone: Tone)
    /** Words of a label or in a slot, where `showsBlanks` marks the blanks by dots. */
    case Words(text: String, font: AppFont, color: SnapShade, relief: Option[Relief] = None, showsBlanks: Boolean = false)
    case Sign(symbol: SnapSymbol, size: Double, color: SnapShade, relief: Option[Relief], alpha: Double = 1)
    /** An input slot, round for numbers, in a block of `tone`; a read-only one is as dark as the block instead of `color`. */
    case Field(isRound: Boolean, isReadOnly: Boolean, tone: Tone, color: SnapShade = SnapShade.White)
    case Truth(value: Option[Boolean], label: Option[SnapFigure], tone: Tone)
    /** A C-shaped slot; the block around it draws its outline. */
    case Slot(isLoop: Boolean, tone: Tone)
    /** The inputs of a growing slot, some of which may be C-shaped. */
    case Growing(holdsSlots: Boolean)
    /** A variable's name on a base of the block's color. */
    case Base(tone: Tone)
    case ListGround
    case Arrow(direction: Direction, padding: Double)
    case Plus
    case Paper
    case TitleBar
    /** Shows its parts only within itself. */
    case Window
    case Handle
    /** The line from a comment to its block. */
    case Anchor
  }

  enum Direction {
    case Left, Right, Down
  }
}
