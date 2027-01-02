package it.evadid.vm.blocks.snap

/** What a Snap program shows, in the order it is drawn in ([[SnapBlockDrawing]]).
  *
  * @param started     the green-flag scripts
  * @param definitions the program's own blocks, whose comments are not shown
  * @param loose       the other scripts and the comments beside the scripts, from top to bottom
  */
final case class SnapProgram(started: Vector[Vector[SnapBlock]], definitions: Vector[Vector[SnapBlock]], loose: Vector[Vector[SnapBlock] | SnapComment])

/** The category of a block, which gives it its color. */
final case class SnapCategory(name: String, private[snap] val color: SnapShade)

/** A block of a Snap program as data: what Snap shows on it, without places and sizes ([[SnapBlockLayout]]).
  *
  * @param parts    the parts of its label in order: words, symbols and slots
  * @param isLocal  a call of a sprite's own block, which shows a pin
  * @param isRule   a hat block that fires as a rule, which shows an infinity sign
  * @param isLast   nothing can follow the command, so it has no bump
  * @param number   the number a comment of a numbered program gives it ([[it.evadid.vm.state.snap.SnapBlockMarks]])
  */
final case class SnapBlock(shape: SnapBlock.Shape, category: SnapCategory, parts: Vector[SnapPart], isLocal: Boolean = false, isRule: Boolean = false,
    isLast: Boolean = false, comment: Option[SnapComment] = None, number: Option[Int] = None)

object SnapBlock {
  enum Shape {
    case Command, Hat, Reporter, Predicate
  }
}

/** A part of a block's label, named by what it shows. */
enum SnapPart {
  /** Words of the label. */
  case Label(text: String)

  /** A symbol `size` pixels high. `color` is its own; without one it takes the label's. */
  case Icon(symbol: SnapSymbol, size: Double, color: Option[SnapShade] = None)

  case LineBreak

  /** A slot for a text or number, or for a choice of a menu. A `constant` is a choice Snap translates. */
  case Input(text: String, isNumeric: Boolean = false, isReadOnly: Boolean = false, hasMenu: Boolean = false, isConstant: Boolean = false,
      symbol: Option[Icon] = None)

  /** A slot for a text of several lines. */
  case Lines(text: String, isCode: Boolean)

  /** A slot for true or false. */
  case Truth(value: Option[Boolean], isStatic: Boolean)

  case ColorInput(color: SnapShade)

  /** An empty slot for a list, an object or a process, named by its symbol. */
  case Data(kind: SnapPart.DataKind)

  /** A C-shaped slot and the commands in it. */
  case Slot(script: Vector[SnapBlock], isLoop: Boolean)

  /** The name of a variable that the block declares, as a small variable block. */
  case Name(variable: SnapBlock)

  /** A slot that grows: its inputs with the labels between them, then the arrows.
    *
    * @param label     shown before the inputs while there are some
    * @param collapsed shown while there are none
    * @param holdsSlots whether it takes C-shaped slots
    */
  case Variadic(contents: Vector[SnapPart], inputCount: Int, label: Option[SnapPart] = None, collapsed: Option[SnapPart] = None,
      minimum: Int = 0, maximum: Int = 0, isStatic: Boolean = false, holdsSlots: Boolean = false)

  /** A reporter in the place of a growing slot, after its `label`. */
  case Labelled(label: SnapPart, block: SnapBlock)

  case Nested(block: SnapBlock)

  /** The place between two parts of a definition's label where the editor can add another one. */
  case Gap
}

object SnapPart {
  enum DataKind {
    case List, Object, Process
  }
}

/** A comment of `text`, its lines broken at `width`. */
final case class SnapComment(text: String, width: Double, isCollapsed: Boolean = false)
