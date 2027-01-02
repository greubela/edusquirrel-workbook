package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.font.AppFont
import it.evadid.vm.blocks.snap.SnapBlock.Shape
import it.evadid.vm.blocks.snap.SnapFigure.{Direction, Look, Relief, Tone}

/** Arranges blocks as Snap does (`blocks.js`, the `fixLayout` of each kind of part): a label runs from left to right and
  * breaks before a C-shaped slot, at a line break and where it gets too wide; each line's parts are centered on it; a
  * block is as large as its lines and its outline need. All measures are Snap's at its normal size.
  */
private[snap] object SnapBlockLayout {
  val Corner = 3.0
  val Rounding = 9.0
  val Edge = 1.0
  val Inset = 6.0
  val HatHeight = 12.0
  val HatWidth = 70.0
  val Dent = 8.0
  private val BottomPadding = 3.0
  private val SlotPadding = 4.0
  private val FieldPadding = 1.0
  val LabelPadding = 4.0
  private val LongestLine = 450.0
  private val FontSize = 10.0
  /** The height of a line of text, and the gap after a part of a label. */
  private val LineHeight = fontHeight(FontSize)
  private val Gap = math.floor(LineHeight / 3)
  private val GapInDefinition = 1.0
  private val ArrowPadding = 1.0
  /** The pin of a sprite's own block. */
  val PinWidth: Double = FontSize * 1.2 * 0.66
  val PinHeight: Double = FontSize * 1.2

  private val LabelFont = AppFont("Verdana", FontSize, bold = true, fallbacks = Seq("sans-serif"))
  private val FieldFont = AppFont("Helvetica", FontSize, fallbacks = Seq("Arial", "sans-serif"))
  private val CodeFont = AppFont("Courier New", FontSize, fallbacks = Seq("monospace"))
  private val TitleFont = FieldFont.copy(bold = true)

  private def fontHeight(size: Double): Double = size * 1.2

  /** `blocks` attached to each other, in slots of a block of tone `around`. */
  def script(blocks: Vector[SnapBlock], around: Option[Tone], translated: String => String): SnapFigure = {
    val placed = blocks.foldLeft(Vector.empty[SnapFigure]) { (above, next) =>
      above :+ block(next, around, translated).at(0, above.lastOption.fold(0.0)(_.bottom - Corner))
    }
    SnapFigure(Look.Plain, placed.map(_.width).maxOption.getOrElse(0), placed.lastOption.fold(0.0)(_.bottom), placed)
  }

  /** `block` in the color that sets it off from the block `around` it. */
  private def block(block: SnapBlock, around: Option[Tone], translated: String => String): SnapFigure = {
    val tone = Tone(block.category, isLight = around.contains(Tone(block.category, isLight = false)))
    val isDefinition = block.parts.contains(SnapPart.Gap)
    val parts = block.parts.map(part => figure(part, tone, block.shape == Shape.Predicate, isDefinition, translated))
    arranged(Frame.Block(block, tone), parts, if isDefinition then GapInDefinition else Gap)
  }

  /** What the parts of a label are arranged in. */
  private enum Frame {
    case Block(block: SnapBlock, tone: Tone)
    /** A growing slot, whose last part, the arrows, is `arrows` wide. */
    case Growing(arrows: Double, holdsSlots: Boolean)
    /** A reporter after a label. */
    case Labelled

    def is(shapes: Shape*): Boolean = this match {
      case Block(block, _) => shapes.contains(block.shape)
      case _ => false
    }
  }

  private def isSlot(part: SnapFigure): Boolean = part.look.isInstanceOf[Look.Slot]

  private def isGrowing(part: SnapFigure): Boolean = part.look.isInstanceOf[Look.Growing]

  /** Whether a growing slot takes C-shaped slots, as the `else if` of Snap's `if` does. */
  private def growsSlots(part: SnapFigure): Boolean = part.look == Look.Growing(holdsSlots = true)

  private def isBreak(part: SnapFigure): Boolean = part.look == Look.Plain && part.width == 0

  /** The lines of a label. A C-shaped slot is a line of its own. */
  private def lines(parts: Vector[SnapFigure], gap: Double): Vector[Vector[SnapFigure]] = {
    final case class Broken(done: Vector[Vector[SnapFigure]], line: Vector[SnapFigure], width: Double) {
      def ended: Vector[Vector[SnapFigure]] = if line.isEmpty then done else done :+ line
    }
    parts.foldLeft(Broken(Vector.empty, Vector.empty, 0)) { (broken, part) =>
      if isSlot(part) || growsSlots(part) then Broken(broken.ended :+ Vector(part), Vector.empty, 0)
      else {
        val own = part.reach._1 + gap
        val starts = (broken.width + own > LongestLine || isBreak(part)) && broken.line.nonEmpty
        val begun = if starts then Broken(broken.ended, Vector.empty, 0) else broken
        begun.copy(line = begun.line :+ part, width = if isBreak(part) then 0 else begun.width + own)
      }
    }.ended
  }

  private def arranged(frame: Frame, parts: Vector[SnapFigure], gap: Double): SnapFigure = {
    val isPredicate = frame.is(Shape.Predicate)
    val isReporter = isPredicate || frame.is(Shape.Reporter)
    val isHat = frame.is(Shape.Hat)
    val isCommand = isHat || frame.is(Shape.Command)
    val isBlock = isReporter || isCommand
    val pin = frame match {
      case Frame.Block(block, _) if block.isLocal => PinWidth + gap
      case _ => 0.0
    }
    val broken = lines(parts, gap)
    val left = if isPredicate then pin + Rounding else if isBlock then pin + Edge + LabelPadding else 0.0
    val top = if isHat then Corner + Edge + HatHeight else if isCommand then Corner + Edge else if isReporter then Edge * 2 else 0.0

    /** The parts placed so far, the widest line's end, where the next line starts, and whether it lies below a slot that loops. */
    final case class Placing(placed: Vector[SnapFigure], across: Double, y: Double, belowLoop: Boolean)

    val placing = broken.foldLeft(Placing(Vector.empty, 0, top, belowLoop = false)) { (done, line) =>
      line match {
        case Vector(slot) if isSlot(slot) =>
          val x = if isPredicate then left else left - LabelPadding
          done.copy(placed = done.placed :+ slot.at(x, done.y), y = done.y + slot.height, belowLoop = slot.look match {
            case Look.Slot(isLoop, _) => isLoop
            case _ => false
          })
        case Vector(growing) if growsSlots(growing) =>
          val x = if isPredicate then left + Corner else left
          val inner = growing.parts.filterNot(isSlot).map(x + _.right).maxOption.getOrElse(0.0)
          Placing(done.placed :+ growing.at(x, done.y), math.max(done.across, inner), done.y + growing.height, belowLoop = false)
        case _ =>
          val height = line.map(part => part.look match {
            case _: Look.Words => part.height / 1.2
            case _ => part.height
          }).max
          val (placed, end) = line.foldLeft((Vector.empty[SnapFigure], left)) { case ((before, x), part) =>
            (before :+ part.at(x, done.y + math.floor((height - part.height) / 2)), if isBreak(part) then x else x + part.reach._1 + gap)
          }
          // A line below a loop's slot leaves room for the loop arrow.
          Placing(done.placed ++ placed, math.max(done.across, if done.belowLoop then end + FontSize * 1.5 else end), done.y + height, belowLoop = false)
      }
    }

    val slotBottom = if !parts.exists(isSlot) then 0.0
    else if isReporter && !isPredicate then math.max(BottomPadding, Rounding - BottomPadding)
    else parts.filterNot(part => isBreak(part) || part.look.isInstanceOf[Look.Words] || part.look.isInstanceOf[Look.Sign]).lastOption match {
      case Some(growing) if growsSlots(growing) => if growing.parts.exists(isSlot) then -BottomPadding * 2 else -BottomPadding * 0.75
      case Some(growing) if isGrowing(growing) => -BottomPadding
      case _ => BottomPadding
    }
    val height = placing.y + slotBottom + (if isCommand then Corner * 2 else if isReporter then Edge * 2 else 0)
    val narrowest = frame match {
      case Frame.Growing(arrows, _) => arrows
      case _ if isReporter => Rounding * 2 + Edge * 2
      case _ => Corner * 4 + Edge * 2 + Inset * 3 + Dent
    }
    val needed = if isPredicate then placing.across + Rounding else if isBlock then placing.across + LabelPadding - Edge else placing.across - gap
    val endsWithArrows = isBlock && broken.size == 1 && parts.lastOption.exists(isGrowing)
    val width = math.max(math.max(narrowest, needed) - (if endsWithArrows then gap else 0), if isHat then HatWidth * 1.5 else 0)

    val placed = placing.placed.map { part =>
      val (own, inner) = if isPredicate then (width - pin - Rounding - Inset - Corner, Corner) else (width - Edge - pin, Corner + Edge)
      if isSlot(part) then slotOfWidth(part, own)
      else if growsSlots(part) then part.copy(width = own, parts = part.parts.map(slot => if isSlot(slot) then slotOfWidth(slot, own - slot.x - inner) else slot))
      else part
    }
    SnapFigure(frame match {
      case Frame.Block(block, tone) => Look.Block(block, tone)
      case Frame.Growing(_, holdsSlots) => Look.Growing(holdsSlots)
      case Frame.Labelled => Look.Plain
    }, width, height, placed)
  }

  /** A C-shaped slot over `width`, a loop's arrow at its lower right. */
  private def slotOfWidth(slot: SnapFigure, width: Double): SnapFigure = slot.copy(width = width, parts = slot.parts.map(part => part.look match {
    case _: Look.Sign => part.at(width - Corner - part.width, slot.height + SlotPadding + Edge - part.height)
    case _ => part
  }))

  private def words(text: String, font: AppFont, color: SnapShade, relief: Option[Relief] = None, showsBlanks: Boolean = false): SnapFigure = {
    val offset = relief.fold(0.0)(shade => math.abs(shade.offset))
    SnapFigure(Look.Words(text, font, color, relief, showsBlanks), math.max(font.measureText(text).width + offset, 1), fontHeight(font.sizeInPx) + offset)
  }

  private def sign(symbol: SnapSymbol, size: Double, color: SnapShade, relief: Option[Relief], alpha: Double = 1): SnapFigure = {
    val offset = relief.fold(0.0)(shade => math.abs(shade.offset))
    SnapFigure(Look.Sign(symbol, size, color, relief, alpha), size * symbol.aspect + offset, size + offset)
  }

  private def arrow(direction: Direction, size: Double = LineHeight, padding: Double = ArrowPadding): SnapFigure =
    SnapFigure(Look.Arrow(direction, padding), size, size)

  private def figure(part: SnapPart, tone: Tone, inPredicate: Boolean, inDefinition: Boolean, translated: String => String): SnapFigure = part match {
    case SnapPart.Label(text) =>
      val label = words(text, LabelFont, tone.letters, Some(tone.relief))
      // The editor wraps a definition's words, so that they are placed by their whole height.
      if inDefinition then SnapFigure(Look.Plain, label.width, label.height, Vector(label)) else label
    case SnapPart.Icon(symbol, size, color) =>
      color.fold(sign(symbol, size, tone.letters, Some(tone.relief)))(own => sign(symbol, size, own, Some(tone.signRelief)))
    case SnapPart.LineBreak => SnapFigure(Look.Plain, 0, 0)
    case input: SnapPart.Input => field(input, tone)
    case SnapPart.Lines(text, isCode) =>
      val font = if isCode then CodeFont else FieldFont
      val content = textLines(text, font, None)
      val (across, down) = content.reach
      SnapFigure(Look.Field(isRound = false, isReadOnly = false, tone), math.max(across + Edge * 2 + FieldPadding * 2, LineHeight / 1.3), down + Edge * 2,
        Vector(content.at(Edge + FieldPadding, Edge)))
    case SnapPart.Truth(value, isStatic) => truth(value, isWide = isStatic && inPredicate, tone, translated)
    case SnapPart.ColorInput(color) =>
      val side = FontSize + Edge * 2 + FieldPadding * 2
      SnapFigure(Look.Field(isRound = false, isReadOnly = false, tone, color), side, side)
    case SnapPart.Data(kind) => data(kind, tone)
    case SnapPart.Slot(commands, isLoop) =>
      val loop = Option.when(isLoop)(sign(SnapSymbol.Loop, FontSize * 0.7, tone.letters, Some(tone.relief)))
      val (width, height, inner) = if commands.isEmpty then (Corner * 4 + Inset * 2 + Dent + SlotPadding * 2, Corner * 4 + SlotPadding, None)
      else {
        val nested = script(commands, Some(tone), translated)
        (nested.reach._1 + SlotPadding * 2, nested.reach._2 + Corner, Some(nested.at(Inset, Corner)))
      }
      SnapFigure(Look.Slot(isLoop, tone), width, height, loop.toVector ++ inner)
    case SnapPart.Name(named) =>
      val variable = block(named, Some(tone), translated)
      SnapFigure(Look.Base(tone), variable.width + Edge * 2 + 2, variable.height + Edge * 2 + 2, Vector(variable.at(Edge + 1, Edge + 1)))
    case growing: SnapPart.Variadic =>
      val isEmpty = growing.inputCount < growing.minimum + 1
      val before = if isEmpty then Option.unless(growing.isStatic)(growing.collapsed).flatten else growing.label
      val arrows = arrowsOf(growing, isEmpty)
      arranged(Frame.Growing(arrows.width, growing.holdsSlots), (before ++: growing.contents).map(figure(_, tone, inPredicate = true, inDefinition = false, translated)) :+ arrows, Gap)
    case SnapPart.Labelled(label, reporter) =>
      arranged(Frame.Labelled, Vector(figure(label, tone, inPredicate, inDefinition = false, translated), block(reporter, Some(tone), translated)), Gap)
    case SnapPart.Nested(reporter) => block(reporter, Some(tone), translated)
    case SnapPart.Gap =>
      val height = fontHeight(FontSize * 1.4)
      SnapFigure(Look.Plus, height / 2, height)
  }

  private def field(input: SnapPart.Input, tone: Tone): SnapFigure = {
    val arrows = Option.when(input.hasMenu)(arrow(Direction.Down)).toVector
    val arrowWidth = arrows.map(_.width).sum
    val content = input.symbol match {
      case Some(icon) => figure(icon, tone, inPredicate = false, inDefinition = false, identity)
      case None =>
        val font = FieldFont.copy(italic = input.isConstant && !input.isReadOnly)
        words(input.text, font, if input.isReadOnly then SnapShade.White else SnapShade.Black, Option.when(input.isReadOnly)(tone.relief), showsBlanks = true)
    }
    val (width, height, left, top) =
      if input.symbol.nonEmpty then (content.width + arrowWidth + Edge * 4 + FieldPadding * 2, content.height + Edge * 4, Edge * 2, Edge * 2)
      else {
        val height = content.height + Edge * 2
        if input.isNumeric then (content.width + math.floor(arrowWidth * 0.5) + height + FieldPadding * 2, height, math.floor(height / 2) + FieldPadding, Edge)
        else (math.max(content.width + arrowWidth + Edge * 2 + FieldPadding * 2, content.height / 1.2 + arrowWidth), height, Edge + FieldPadding, Edge)
      }
    SnapFigure(Look.Field(input.isNumeric, input.isReadOnly, tone), width, height,
      content.at(left, top) +: arrows.map(_.at(width - arrowWidth - Edge, height / 2 - arrowWidth * 0.65)))
  }

  /** A switch; a wide one also says its value. */
  private def truth(value: Option[Boolean], isWide: Boolean, tone: Tone, translated: String => String): SnapFigure =
    if !isWide then SnapFigure(Look.Truth(value, None, tone), (FontSize + Edge * 2) * 2, FontSize + Edge * 2)
    else {
      val texts = Seq(true, false).map(each => each -> words(translated(each.toString), TitleFont, SnapShade.White)).toMap
      val widest = texts.values.map(_.width).max
      val height = LineHeight + Edge * 3
      val width = widest + height * 1.5 + Edge * 2
      val label = value.map(chosen => texts(chosen).at(if chosen then height / 2 else width - height / 2 - widest, (height - LineHeight) / 2))
      SnapFigure(Look.Truth(value, label, tone), width, height)
    }

  private def data(kind: SnapPart.DataKind, tone: Tone): SnapFigure = {
    val (symbol, size) = kind match {
      case SnapPart.DataKind.List => (SnapSymbol.List, FontSize)
      case SnapPart.DataKind.Object => (SnapSymbol.Turtle, FontSize * 1.2)
      case SnapPart.DataKind.Process => (SnapSymbol.Gear, FontSize)
    }
    val icon = sign(symbol, size, SnapShade.White, Some(tone.signRelief))
    kind match {
      case SnapPart.DataKind.List => SnapFigure(Look.ListGround, icon.width, icon.height, Vector(icon))
      case SnapPart.DataKind.Object => SnapFigure(Look.Plain, icon.width, icon.height, Vector(icon))
      case SnapPart.DataKind.Process =>
        val height = icon.height + Edge * 4
        val width = height * 1.2
        SnapFigure(Look.Field(isRound = true, isReadOnly = true, tone), width, height, Vector(icon.at((width - icon.width) / 2, (height - icon.height) / 2)))
    }
  }

  /** The arrows of a growing slot, with the three dots that mark the place for a list. */
  private def arrowsOf(growing: SnapPart.Variadic, isEmpty: Boolean): SnapFigure = {
    val half = LineHeight / 2
    val dots = sign(SnapSymbol.VerticalEllipsis, FontSize, SnapShade.Black, None, alpha = 0.5)
    val isFull = growing.maximum > 0 && growing.inputCount > growing.maximum - 1
    val (showsLeft, showsRight) = (!isEmpty, !isFull)
    val width = if showsLeft && showsRight then half * 2.4 + (if growing.isStatic then 0 else dots.width) else if growing.isStatic then half else half * 1.3 + dots.width
    val dotsLeft = if isEmpty then 0.0 else (width - dots.width) / 2
    SnapFigure(Look.Plain, width, LineHeight, Vector(
      Option.when(showsLeft)(arrow(Direction.Left)),
      Option.when(showsRight)(arrow(Direction.Right).at(width - LineHeight, 0)),
      Option.unless(growing.isStatic)(dots.at(dotsLeft, (LineHeight - dots.height) / 2))).flatten)
  }

  /** `text` in lines, which break between words and, in a word longer than `width`, between letters. */
  private def textLines(text: String, font: AppFont, width: Option[Double]): SnapFigure = {
    def fits(line: String) = width.forall(font.measureText(line).width <= _)

    /** The finished lines and the last one, which a further word may join. */
    def brokenWord(word: String): (Vector[String], String) = word.foldLeft((Vector.empty[String], "")) { case ((done, line), letter) =>
      if line.nonEmpty && !fits(line + letter) then (done :+ line, letter.toString) else (done, line + letter)
    }

    val lines = text.split("\n", -1).toVector.flatMap { paragraph =>
      val (done, last) = paragraph.split(" ", -1).foldLeft((Vector.empty[String], "")) { case ((done, line), word) =>
        if fits(line + word + " ") then (done, line + word + " ")
        else if fits(word) then (done :+ line, word + " ")
        else {
          val (pieces, rest) = brokenWord(word)
          ((done :+ line) ++ pieces, rest)
        }
      }
      done :+ last
    }
    val placed = lines.zipWithIndex.map((line, index) => words(line, font, SnapShade.Black).at(0, index * LineHeight))
    SnapFigure(Look.Plain, width.getOrElse(placed.map(_.width).maxOption.getOrElse(0.0)), lines.size * LineHeight, placed)
  }

  /** A comment without its place: a title bar with an arrow and, unless it is collapsed, its text. */
  def comment(comment: SnapComment): SnapFigure = {
    val padding = 5.0
    val width = comment.width + padding * 2
    val barHeight = LineHeight + padding
    val toggle = arrow(if comment.isCollapsed then Direction.Right else Direction.Down, FontSize, padding = 0).at(padding, (barHeight - FontSize) / 2)
    val bar = SnapFigure(Look.TitleBar, width, barHeight)
    if comment.isCollapsed then {
      val title = SnapFigure(Look.Window, width - FontSize - padding * 2 - CommentRounding, LineHeight, Vector(words(comment.text, TitleFont, SnapShade.Black)))
      SnapFigure(Look.Paper, width, barHeight, Vector(bar, toggle, title.at(toggle.right + padding, toggle.y)))
    }
    else {
      val text = textLines(comment.text, FieldFont, Some(comment.width)).at(padding, barHeight + padding)
      val side = 11.0
      SnapFigure(Look.Paper, width, text.bottom + padding, Vector(bar, toggle, text, SnapFigure(Look.Handle, side, side).at(text.right + 2 - side, text.bottom + 2 - side)))
    }
  }

  val CommentRounding = 8.0

  /** `script` with the comments of its blocks beside them: right of all blocks at the comment's height, a line leading to its block. The
    * script alone gives the size.
    */
  def commented(script: SnapFigure): SnapFigure = {
    val blocks = script.copy(x = 0, y = 0).flattened.collect { case (figure @ SnapFigure(Look.Block(block, _), _, _, _, _, _), left, top) => (block, figure, left, top) }
    val comments = blocks.flatMap { (block, figure, left, top) =>
      block.comment.map { text =>
        val note = comment(text)
        val noteTop = top + Corner
        val beside = blocks.filter((_, other, _, y) => y + other.height > noteTop && y < noteTop + note.height)
        val noteLeft = beside.map((_, other, x, _) => x + other.width).max + 5
        val line = SnapFigure(Look.Anchor, noteLeft - left - figure.width, 1).at(left + figure.width - noteLeft, CommentRounding)
        note.copy(parts = line +: note.parts).at(noteLeft, noteTop)
      }
    }
    if comments.isEmpty then script
    else {
      val all = comments.reverse :+ script.copy(x = 0, y = 0)
      SnapFigure(Look.Plain, script.reach._1, script.reach._2, all)
    }
  }
}
