package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.GradientShape.{Linear, Radial}
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.{Line, Shadow}
import it.evadid.vm.blocks.snap.SnapBlock.Shape
import it.evadid.vm.blocks.snap.SnapBlockLayout.*
import it.evadid.vm.blocks.snap.SnapFigure.{Direction, Look, Tone}
import it.evadid.vm.state.snap.SnapScalaModel.Document

/** Draws the blocks of a Snap project as Snap draws them: its drawing code (`blocks.js`, `morphic.js`) rewritten as
  * functions from the placed parts ([[SnapBlockLayout]]) to an SVG, without Snap, a canvas or a page.
  */
object SnapBlockDrawing {
  /** The space between scripts. */
  val RowGap = 28.0
  /** The space above the scripts that are neither started by the green flag nor definitions. */
  val StorageGap = 48.0

  /** The scripts of `document` under each other with their labels in `language`: the green-flag scripts, the definitions of
    * the program's own blocks, then the others.
    */
  def image(document: Document, language: HumanLanguage): SnapBlockImage = {
    val reader = SnapBlockReader(document, language)
    val program = reader.program

    def script(blocks: Vector[SnapBlock]) = SnapBlockLayout.script(blocks, None, reader.translated)

    val first = program.started.map(blocks => commented(script(blocks))) ++ program.definitions.map(script)
    val loose = program.loose.map {
      case text: SnapComment => comment(text)
      case blocks: Vector[SnapBlock @unchecked] => commented(script(blocks))
    }
    val placed = (first ++ loose).zipWithIndex.foldLeft(Vector.empty[SnapFigure]) { case (above, (next, index)) =>
      above :+ next.at(0, above.lastOption.fold(0.0)(_.bottom + (if index == first.size then StorageGap else RowGap)))
    }
    val all = SnapFigure(Look.Plain, 0, 0, placed)

    // A sum of fractions that should be whole may lie a trace above.
    def whole(length: Double) = math.max(1, math.ceil(length - 1e-6).toInt)

    val (width, height) = (whole(all.reach._1), whole(all.reach._2))
    SnapBlockImage(drawn(SnapPen(CanvasSvg.empty), all).svg.document(width, height), width, height, all.flattened.collect {
      case (SnapFigure(Look.Block(SnapBlock(number = Some(number)), _), ownWidth, ownHeight, _, _, _), left, top) =>
        SnapBlockRegion(number, left / width, top / height, ownWidth / width, ownHeight / height)
    })
  }

  private def drawn(pen: SnapPen, figure: SnapFigure): SnapPen = pen.from(figure.x, figure.y) { here =>
    val own = figure.look match {
      case Look.Plain | _: Look.Growing => here
      case Look.Block(block, tone) => drawBlock(here, figure, block, tone)
      case Look.Words("", _, _, _, _) => here
      case words: Look.Words => drawWords(here, figure, words)
      case Look.Sign(symbol, size, color, relief, alpha) => drawSign(here, symbol, size, color, relief, alpha)
      case Look.Field(isRound, isReadOnly, tone, color) =>
        val fill = if isReadOnly then tone.color.darker() else color
        val shade = color.darker(80)
        if isRound then drawRoundField(here, figure.width, figure.height, fill, shade, tone) else drawField(here, figure.width, figure.height, fill, shade, tone)
      case Look.Truth(value, label, tone) => drawTruth(here, figure.width, figure.height, value, label, tone)
      case Look.Slot(_, tone) => drawSlotEdges(here, figure.width, figure.height, tone)
      case Look.Base(tone) => drawOvalEdges(here.fill(tone.color)(oval(figure.width, figure.height, Vector.empty)), figure.width, figure.height, tone, Vector.empty)
      case Look.ListGround => here.fill(ListColor)(_.rect(0, 0, figure.width, figure.height))
      case Look.Arrow(direction, padding) => here.fill(SnapShade.Black)(arrow(direction, figure.width, padding))
      case Look.Plus => here.stroke(PlusColor, Line(1, "butt", "miter")) { path =>
        val (middle, radius) = (figure.height / 2, math.min(figure.width, figure.height) / 2)
        path.moveTo(1, middle).lineTo(radius * 2 - 1, middle).moveTo(radius, middle - radius + 1).lineTo(radius, middle + radius - 1)
      }
      case Look.Paper => drawBox(here, figure.width, figure.height, PaperColor)
      case Look.TitleBar => drawBox(here, figure.width, figure.height, TitleColor)
      case Look.Window => here
      case Look.Handle => drawHandle(here, figure.width)
      case Look.Anchor => here.fill(TitleColor)(_.rect(0, 0, figure.width, figure.height))
    }

    def withParts(pen: SnapPen) = figure.parts.foldLeft(pen)(drawn)

    if figure.look == Look.Window then own.within(figure.width, figure.height)(withParts) else withParts(own)
  }

  private val ListColor = SnapShade(255, 140, 0)
  private val PlusColor = SnapShade(45, 45, 45)
  private val PaperColor = SnapShade(255, 255, 220)
  private val TitleColor = SnapShade(255, 255, 180)
  private val BlankColor = SnapShade(180, 140, 140)
  /** Half an edge: an edge's line lies within the part it belongs to. */
  private val Half = Edge / 2

  /** A gradient along an edge that starts at `y` and runs downwards. */
  private def downFrom(y: Double) = Linear(0, y, 0, y + Edge)

  /** A gradient along an edge that starts at `x` and runs to the right. */
  private def rightFrom(x: Double) = Linear(x, 0, x + Edge, 0)

  /** A gradient around `x`, `y` from the radius `inner` outwards. */
  private def around(x: Double, y: Double, inner: Double, outer: Double) = Radial(x, y, inner, x, y, outer)

  private def line(fromX: Double, fromY: Double, toX: Double, toY: Double)(path: CanvasSvg): CanvasSvg = path.moveTo(fromX, fromY).lineTo(toX, toY)

  /** The quarter of a circle that starts at `degrees`, clockwise. */
  private def quarter(x: Double, y: Double, radius: Double, degrees: Double)(path: CanvasSvg): CanvasSvg =
    path.arc(x, y, radius, math.toRadians(degrees), math.toRadians(degrees + 90), false)

  /** The quarter that ends at `degrees`, counterclockwise. */
  private def quarterBack(x: Double, y: Double, radius: Double, degrees: Double)(path: CanvasSvg): CanvasSvg =
    path.arc(x, y, radius, math.toRadians(degrees + 90), math.toRadians(degrees), true)

  // Blocks

  /** The C-shaped slots of a block, placed in it. */
  private def slotsOf(block: SnapFigure): Vector[SnapFigure] = block.parts.flatMap { part =>
    part.look match {
      case _: Look.Slot => Vector(part)
      case _: Look.Growing => part.parts.filter(_.look.isInstanceOf[Look.Slot]).map(slot => slot.at(part.x + slot.x, part.y + slot.y))
      case _ => Vector.empty
    }
  }

  private def drawBlock(pen: SnapPen, figure: SnapFigure, block: SnapBlock, tone: Tone): SnapPen = {
    val (width, height) = (figure.width, figure.height)
    val slots = slotsOf(figure)
    val formed = block.shape match {
      case Shape.Command | Shape.Hat => drawCommandEdges(pen.fill(tone.color)(command(width, height, slots, block)), width, height, slots, block, tone)
      case Shape.Reporter => drawOvalEdges(pen.fill(tone.color)(oval(width, height, slots)), width, height, tone, slots)
      case Shape.Predicate => drawDiamondEdges(pen.fill(tone.color)(diamond(width, height, slots)), width, height, tone, slots)
    }
    val ruled = if block.isRule then drawRule(formed, tone) else formed
    if block.isLocal then drawPin(ruled, height, block, tone) else ruled
  }

  /** The color of a sign on a block that says what kind of block it is. */
  private def signColor(tone: Tone): SnapShade = if tone.isLight then tone.dark else tone.bright

  /** The location pin of a sprite's own block. */
  private def drawPin(pen: SnapPen, height: Double, block: SnapBlock, tone: Tone): SnapPen = {
    val radius = PinWidth / 2
    val left = if block.shape == Shape.Predicate then Rounding else Edge + LabelPadding
    val top = if block.shape == Shape.Hat then (height - HatHeight + PinHeight) / 2 else (height - PinHeight) / 2
    pen.fill(signColor(tone))(_.arc(left + radius, top + radius, radius, math.toRadians(-210), math.toRadians(30), false).lineTo(left + radius, top + PinHeight).closePath)
      .fill(tone.color)(_.arc(left + radius, top + radius, radius * 0.4, 0, 2 * math.Pi, false))
  }

  /** The infinity sign of a hat that fires as a rule. */
  private def drawRule(pen: SnapPen, tone: Tone): SnapPen = {
    val size = HatHeight * 0.8
    val width = math.max(size / 4, 1)
    val radius = size / 2
    val left = (HatWidth - size * 1.75) * 0.55
    val stroke = Line(width, "round", "round")
    pen.stroke(signColor(tone), stroke)(_.arc(left + radius, size, radius - width / 2, math.toRadians(60), 2 * math.Pi, false))
      .stroke(signColor(tone), stroke)(_.arc(left + radius * 3 - width, size, radius - width / 2, math.toRadians(-120), math.Pi, false))
  }

  /** The circle that forms the top of a hat block: its radius and half the angle it spans in degrees. */
  private val HatRadius = (4 * HatHeight * HatHeight + HatWidth * HatWidth) / (8 * HatHeight)
  private val HatAngle = math.toDegrees(2 * math.atan(2 * HatHeight / HatWidth))

  private def hatSlope(width: Double): Double = math.min(HatWidth * 1.7, width - Corner)

  private def command(width: Double, height: Double, slots: Vector[SnapFigure], block: SnapBlock)(path: CanvasSvg): CanvasSvg = {
    val indent = Corner * 2 + Inset
    val (bottom, lowerCorner) = (height - Corner, height - Corner * 2)
    val topped = if block.shape == Shape.Hat then quarter(width - Corner, HatHeight + Corner, Corner, -90)(
      path.moveTo(0, HatHeight + Corner).arc(HatWidth / 2, HatRadius, HatRadius, math.toRadians(-HatAngle - 90), math.toRadians(-90), false)
        .bezierCurveTo(HatWidth, 0, HatWidth, HatHeight, hatSlope(width), HatHeight))
    else quarter(width - Corner, Corner, Corner, -90)(
      quarter(Corner, Corner, Corner, -180)(path).lineTo(Corner + Inset, 0).lineTo(indent, Corner).lineTo(indent + Dent, Corner)
        .lineTo(Corner * 3 + Inset + Dent, 0).lineTo(width - Corner, 0))
    val sided = quarter(width - Corner, lowerCorner, Corner, 0)(slots.foldLeft(topped)(slotOutline))
    val dented = if block.isLast then sided
    else sided.lineTo(width - Corner, bottom).lineTo(Corner * 3 + Inset + Dent, bottom).lineTo(indent + Dent, bottom + Corner).lineTo(indent, bottom + Corner).lineTo(Corner + Inset, bottom)
    quarter(Corner, lowerCorner, Corner, 90)(dented).closePath
  }

  /** The way around a C-shaped slot on the right side of its block. */
  private def slotOutline(path: CanvasSvg, slot: SnapFigure): CanvasSvg = {
    val (x, y, right, bottom) = (slot.x, slot.y, slot.right, slot.bottom)
    val inner = x + Inset * 2
    val entered = quarterBack(right - Corner, y, Corner, 0)(path.lineTo(right, y))
      .lineTo(right - Corner, y + Corner).lineTo(inner + Corner * 3 + Dent, y + Corner).lineTo(inner + Corner * 2 + Dent, y + Corner * 2).lineTo(inner + Corner * 2, y + Corner * 2)
      .lineTo(inner + Corner, y + Corner).lineTo(x + Inset + Corner, y + Corner)
    val lowered = quarterBack(x + Inset + Corner, bottom - Corner * 2, Corner, 90)(
      quarterBack(x + Inset + Corner, y + Corner * 2, Corner, 180)(entered).lineTo(x + Inset, bottom - Corner * 2))
    quarter(right - Corner, bottom, Corner, -90)(lowered.lineTo(right - Corner, bottom - Corner))
  }

  private def oval(width: Double, height: Double, slots: Vector[SnapFigure])(path: CanvasSvg): CanvasSvg = {
    val radius = math.min(Rounding, height / 2)
    val topped = quarter(width - radius, radius, radius, -90)(quarter(radius, radius, radius, -180)(path))
    quarter(radius, height - radius, radius, 90)(quarter(width - radius, height - radius, radius, 0)(slots.foldLeft(topped)(slotOutline))).closePath
  }

  private def diamond(width: Double, height: Double, slots: Vector[SnapFigure])(path: CanvasSvg): CanvasSvg = {
    val (middle, right) = (math.floor(height / 2), width - Rounding)
    val topped = path.moveTo(0, middle).lineTo(Rounding, 0).lineTo(right, 0)
    (if slots.isEmpty then topped.lineTo(width, middle) else slots.foldLeft(topped)(slotOutline)).lineTo(right, height).lineTo(Rounding, height).closePath
  }

  /** The dark right side at `x` from `top` to `bottom`, which C-shaped slots interrupt. */
  private def drawRightSide(pen: SnapPen, x: Double, top: Double, bottom: Double, slots: Vector[SnapFigure], tone: Tone): SnapPen =
    (top +: slots.map(_.bottom)).zip(slots.map(_.y) :+ bottom).foldLeft(pen) { case (drawn, (from, to)) =>
      drawn.edge(rightFrom(x - Edge), tone.color, tone.dark)(line(x - Half, from, x - Half, to))
    }

  private def drawCommandEdges(pen: SnapPen, width: Double, height: Double, slots: Vector[SnapFigure], block: SnapBlock, tone: Tone): SnapPen = {
    val (color, bright, dark) = (tone.color, tone.bright, tone.dark)
    val isHat = block.shape == Shape.Hat
    val indent = Corner * 2 + Inset
    val afterDent = Corner * 3 + Inset + Dent
    val bottom = height - Corner

    val topped = if isHat then pen else pen.edge(downFrom(0), bright, color)(line(Corner, Half, Corner + Inset, Half))
      .edge(downFrom(0), bright, color)(line(afterDent + Half, Half, width - Corner, Half))
      .edge(Linear(Corner + Inset - Edge, Edge, Corner + Inset, 0), color, bright)(line(Corner + Inset, Half, indent, Corner + Half))
      .edge(downFrom(Corner), bright, color)(line(indent, Corner + Half, indent + Dent, Corner + Half))
    val based = if block.isLast then topped.edge(downFrom(bottom - Edge), color, dark)(line(Corner, bottom - Half, width - Corner, bottom - Half))
    else topped.edge(downFrom(bottom - Edge), color, dark)(line(Corner, bottom - Half, Corner + Inset - Half, bottom - Half))
      .edge(downFrom(height - Edge), color, dark)(line(indent + Half, height - Half, indent + Dent, height - Half))
      .edge(Linear(indent + Dent - Edge, height - Edge, indent + Dent, height), color, dark)(line(indent + Dent, height - Half, afterDent, bottom - Half))
      .edge(downFrom(bottom - Edge), color, dark)(line(afterDent, bottom - Half, width - Corner, bottom - Half))
    val sided = drawRightSide(
      based.edge(rightFrom(0), bright, color)(line(Half, if isHat then HatHeight + Half else Corner, Half, height - Corner * 2 - Half)),
      width, (if isHat then Corner + HatHeight else Corner) + Half, height - Corner * 2, slots, tone)
    val cornered = if isHat then sided.edge(around(HatWidth / 2, HatRadius, HatRadius - Edge, HatRadius), color, bright)(path =>
      path.arc(HatWidth / 2, HatRadius, HatRadius - Half, math.toRadians(-HatAngle - 90), math.toRadians(-90), false).moveTo(HatWidth / 2, Half)
        .bezierCurveTo(HatWidth, Half, HatWidth, HatHeight + Half, hatSlope(width), HatHeight + Half).lineTo(width - Corner, HatHeight + Half))
    else sided.edge(around(Corner, Corner, Corner - Edge, Corner), color, bright)(quarter(Corner, Corner, Corner - Half, -180))
    cornered.edge(around(width - Corner, height - Corner * 2, Corner - Edge, Corner), color, dark)(quarter(width - Corner, height - Corner * 2, Corner - Half, 0))
  }

  private def drawSlotEdges(pen: SnapPen, width: Double, height: Double, tone: Tone): SnapPen = {
    val (color, bright, dark) = (tone.color, tone.bright, tone.dark)
    val indent = Inset * 2 + Corner * 2
    val afterDent = indent + Corner + Dent
    val left = Corner + Inset
    val base = height - Corner
    pen.edge(around(width - Corner, 0, Corner - Edge, Corner), color, dark)(quarter(width - Corner, 0, Corner - Half, 0))
      .edge(downFrom(Corner - Edge), color, dark)(line(left, Corner - Half, left + Inset - Half, Corner - Half))
      .edge(downFrom(Corner * 2 - Edge), color, dark)(line(indent + Half, Corner * 2 - Half, indent + Dent, Corner * 2 - Half))
      .edge(Linear(indent + Dent - Half, Corner * 2 - Edge, indent + Dent + Half * 0.7, Corner * 2 - Half * 0.3), color, dark)(
        line(indent + Dent, Corner * 2 - Half, afterDent, Corner - Half))
      .edge(downFrom(Corner - Edge), color, dark)(line(afterDent, Corner - Half, width - Corner, Corner - Half))
      .edge(around(left, Corner * 2, Corner, Corner + Edge), dark, color)(quarter(left, Corner * 2, Corner + Half, -180))
      .edge(around(left, height - Corner * 2, Corner, Corner + Edge), bright, color)(quarter(left, height - Corner * 2, Corner + Half, 90))
      .edge(downFrom(base), bright, color)(line(left, base + Half, width - Corner, base + Half))
      .edge(rightFrom(Inset - Edge), color, dark)(line(Inset - Half, Corner * 2, Inset - Half, height - Corner * 2))
  }

  private def drawOvalEdges(pen: SnapPen, width: Double, height: Double, tone: Tone, slots: Vector[SnapFigure]): SnapPen = {
    val (color, bright, dark) = (tone.color, tone.bright, tone.dark)
    val radius = math.max(math.min(Rounding, height / 2), Edge)
    val (right, low) = (width - radius, height - radius)
    val rounded = pen.edge(around(radius, low, radius - Edge, radius + Edge), color, bright)(quarter(radius, low, radius - Half, 90))
      .edge(around(right, radius, radius - Edge, radius + Edge), color, dark)(quarter(right, radius, radius - Half, -90))
      .edge(downFrom(0), bright, color)(line(radius - Half, Half, right + Half, Half))
      .edge(around(radius, radius, radius - Edge, radius), color, bright)(quarter(radius, radius, radius - Half, 180))
      .edge(around(right, low, radius - Edge, radius), color, dark)(quarter(right, low, radius - Half, 0))
      .edge(downFrom(height - Edge), color, dark)(line(radius - Half, height - Half, right + Half, height - Half))
      .edge(rightFrom(0), bright, color)(line(Half, radius, Half, low))
    drawRightSide(rounded, width, radius + Half, low, slots, tone)
  }

  private def drawDiamondEdges(pen: SnapPen, width: Double, height: Double, tone: Tone, slots: Vector[SnapFigure]): SnapPen = {
    val (color, bright, dark) = (tone.color, tone.bright, tone.dark)
    val (middle, right) = (math.floor(height / 2), width - Rounding)
    val topped = pen.edge(Linear(-Rounding, 0, Rounding, 0), bright, color)(line(Half, middle, Rounding, height - Half))
      .edge(Linear(0, 0, Rounding, 0), bright, color)(line(Half, middle, Rounding, Half))
      .edge(downFrom(0), bright, color)(line(Rounding, Half, if slots.isEmpty then right else right - Half, Half))
    val sided = if slots.nonEmpty then drawRightSide(topped, right, Edge + Half, height - Half, slots, tone)
    else topped.edge(Linear(right, 0, width + Rounding, 0), color, dark)(line(width - Half, middle, right, Half))
      .edge(Linear(right, 0, width, 0), color, dark)(line(right, height - Half, width - Half, middle))
    sided.edge(downFrom(height - Edge), color, dark)(line(Rounding + Half, height - Half, right - Half, height - Half))
  }

  // Parts of labels

  private def drawWords(pen: SnapPen, figure: SnapFigure, words: Look.Words): SnapPen = {
    val lineHeight = words.font.sizeInPx * 1.2
    val shaded = words.relief.fold(pen)(relief =>
      pen.text(words.text, math.max(relief.offset, 0), lineHeight + math.max(relief.offset, 0), words.font, relief.color))
    val offset = words.relief.fold(0.0)(relief => math.max(-relief.offset, 0))
    if !words.showsBlanks || !words.text.contains(' ') then shaded.text(words.text, offset, lineHeight + offset, words.font, words.color)
    else {
      val blank = words.font.measureText(" ").width
      words.text.split(" ", -1).zipWithIndex.foldLeft((shaded, offset)) { case ((drawn, x), (word, index)) =>
        val (dotted, left) = if index == 0 then (drawn, x)
        else (drawn.fill(BlankColor)(_.arc(x + blank / 2, lineHeight + offset - figure.height / 2, blank / 2, 0, 2 * math.Pi, false)), x + blank)
        (if word.isEmpty then dotted else dotted.text(word, left, lineHeight + offset, words.font, words.color), left + words.font.measureText(word).width)
      }._1
    }
  }

  private def drawSign(pen: SnapPen, symbol: SnapSymbol, size: Double, color: SnapShade, relief: Option[SnapFigure.Relief], alpha: Double): SnapPen = {
    val shaded = relief.fold(pen)(relief => pen.from(math.max(relief.offset, 0), math.max(relief.offset, 0))(symbol.paint(_, size, relief.color)))
    val offset = relief.fold(0.0)(relief => math.max(-relief.offset, 0))
    shaded.from(offset, offset)(moved => symbol.paint(moved.copy(alpha = alpha), size, color)).copy(alpha = pen.alpha)
  }

  private def arrow(direction: Direction, size: Double, padding: Double)(path: CanvasSvg): CanvasSvg = {
    val middle = size / 2
    (direction match {
      case Direction.Down => path.moveTo(padding, middle).lineTo(size - padding, middle).lineTo(middle, size - padding)
      case Direction.Left => path.moveTo(padding, middle).lineTo(middle, padding).lineTo(middle, size - padding)
      case Direction.Right => path.moveTo(middle, padding).lineTo(size - padding, middle).lineTo(middle, size - padding)
    }).closePath
  }

  private def drawField(pen: SnapPen, width: Double, height: Double, fill: SnapShade, shade: SnapShade, tone: Tone): SnapPen = {
    val shadow = Some(Shadow(0, Half, Edge, shade.css))
    pen.fill(fill)(_.rect(Edge, Edge, width - Edge * 2, height - Edge * 2))
      .edge(downFrom(0), tone.color, tone.dark, shadow)(line(Edge, Half, width - Edge - Half, Half))
      .edge(rightFrom(0), tone.color, tone.dark, shadow.map(_.copy(offsetY = 0)))(line(Half, Edge, Half, height - Edge - Half))
      .edge(downFrom(height - Edge), tone.bright, tone.color)(line(Edge, height - Half, width - Edge, height - Half))
      .edge(rightFrom(width - Edge), tone.bright, tone.color)(line(width - Half, Edge, width - Half, height - Edge))
  }

  private def drawRoundField(pen: SnapPen, width: Double, height: Double, fill: SnapShade, shade: SnapShade, tone: Tone): SnapPen = {
    val inner = math.max((height - Edge * 2) / 2, 0)
    val (start, end) = (inner + Edge, width - inner - Edge)
    val outer = math.max(height / 2, Edge)
    val shadow = Some(Shadow(Half, Half, Edge, shade.css))
    val filled = pen.fill(fill)(_.arc(start, start, inner, math.Pi / 2, -math.Pi / 2, false).arc(end, start, inner, -math.Pi / 2, math.Pi / 2, false).closePath)
    (if end > start then filled.edge(downFrom(0), tone.color, tone.dark, shadow)(line(start, Half, end, Half)) else filled)
      .edge(downFrom(height - Edge), tone.bright, tone.color)(line(start, height - Half, end, height - Half))
      .edge(around(outer, outer, outer - Edge, outer), tone.dark, tone.color, shadow)(quarter(outer, outer, outer - Half, 180))
      .edge(around(width - outer, outer, outer - Edge, outer), tone.bright, tone.color)(quarter(width - outer, outer, outer - Half, 0))
  }

  private def drawTruth(pen: SnapPen, width: Double, height: Double, value: Option[Boolean], label: Option[SnapFigure], tone: Tone): SnapPen = {
    val radius = height / 2
    val right = width - radius
    val fill = value.fold(tone.color.darker(25))(if _ then SnapShade(0, 200, 0) else SnapShade(200, 0, 0))
    val based = pen.fill(fill)(_.moveTo(0, radius).lineTo(radius, 0).lineTo(right, 0).lineTo(width, radius).lineTo(right, height).lineTo(radius, height).closePath)
      .edge(Linear(0, radius, Edge * 0.6, radius + Edge * 0.6), tone.color, tone.dark, Some(Shadow(Half, 0, Half, "black")))(line(Half, radius, radius, Half))
      .edge(downFrom(0), tone.color, tone.dark, Some(Shadow(0, Half, Edge, "black")))(line(radius, Half, right, Half))
      .edge(Linear(right - Edge * 0.6, height - Edge * 0.6, right, height), tone.bright, tone.color)(line(right, height - Half, width - Half, radius))
      .edge(downFrom(height - Edge), tone.bright, tone.color)(line(radius, height - Half, right - Half, height - Half))
    value.fold(based) { chosen =>
      def raised(color: String) = Some(Shadow(-Half, -Half, Half, color))

      val (yes, no) = ("rgb(0,100,0)", "rgb(100,0,0)")
      val named = label match {
        case Some(SnapFigure(words: Look.Words, _, labelHeight, _, x, y)) =>
          based.text(words.text, x, y + labelHeight, words.font, words.color, raised(if chosen then yes else no))
        // The knob covers the sign of the other value.
        case _ if chosen =>
          val (x, reach) = (radius - Edge + Edge * 2 + Half, (radius - Edge) / 2)
          based.stroke(SnapShade.White, Line(Edge + Half, "round", "miter"), raised(yes))(_.moveTo(x - reach, radius).lineTo(x, radius + reach).lineTo(x + reach, reach + Edge))
        case _ =>
          val (x, reach) = (width - radius - Edge * 2, (radius - Edge) / 2)
          based.stroke(SnapShade.White, Line(Edge, "butt", "miter"), raised(no))(path =>
            line(x - reach, radius + reach, x + reach, radius - reach)(line(x - reach, radius - reach, x + reach, radius + reach)(path)))
      }
      drawKnob(named, if chosen then right else radius, radius, Option.unless(chosen)(Shadow(Half, 0, Half, "black")))
    }
  }

  /** The knob of a switch. */
  private def drawKnob(pen: SnapPen, x: Double, radius: Double, shadow: Option[Shadow]): SnapPen = {
    val color = SnapShade(220, 220, 220)
    val rim = 0.5
    val edge = around(x, radius, radius - rim - Edge, radius - rim)
    pen.fill(color, shadow = shadow)(_.arc(x, radius, radius, 0, 2 * math.Pi, false))
      .stroke(SnapShade(30, 30, 30), Line(rim, "round", "round"))(_.arc(x, radius, radius - rim / 2, 0, 2 * math.Pi, false))
      .edge(edge, color, color.lighter(60))(quarter(x, radius, radius - rim - Half, 180))
      .edge(edge, color, color.darker(60))(quarter(x, radius, radius - rim - Half, 0))
  }

  // Comments

  private def drawBox(pen: SnapPen, width: Double, height: Double, color: SnapShade): SnapPen =
    pen.fill(color)(_.roundRect(1, 1, width - 2, height - 2, math.min(CommentRounding - 1, (math.min(width, height) - 1) / 2)))
      .stroke(TitleColor, Line(1, "butt", "miter"))(_.roundRect(0.5, 0.5, width - 1, height - 1, math.min(CommentRounding, (math.min(width, height) - 0.5) / 2)))

  /** The diagonal lines in the corner by which a comment's width can be changed. */
  private def drawHandle(pen: SnapPen, side: Double): SnapPen = pen.within(side, side) { here =>
    Seq(0 -> SnapShade.White, 2 -> SnapShade(100, 100, 100)).foldLeft(here) { case (drawn, (from, color)) =>
      (from to side.toInt by 6).foldLeft(drawn)((each, offset) =>
        each.stroke(color, Line(1, "round", "miter"))(path => line(offset, side, side + offset, 0)(path)))
    }
  }
}
