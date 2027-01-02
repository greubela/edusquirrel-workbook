package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sketch

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{DrawingPointer, PaintTools}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{LineSketchInteractionFormat, State}
import it.evadid.workbook.interactions.pixel.PixelPosition
import it.evadid.workbook.interactions.sketch.*
import org.scalajs.dom

/** A grid of points with colours and an eraser: a click on two points, or a stroke from one to the other, draws the line
  * between them; the eraser takes away the line clicked ([docs/lookandfeel/line-sketch.md]).
  */
case object LineSketchRenderer extends AnswerView.Factory[LineSketchInteractionFormat.type, LineSketchInteraction] {
  override def answerView(fullInfo: FullInfo, e: LineSketchInteraction, answer: AnswerBinding[State[LineSketchInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    // The colour in hand, none for the eraser.
    val tool = Var(e.colors.headOption)
    // Where the line begun starts, and the grid point pointed at, by the pointer or the arrow keys.
    val start = Var(Option.empty[PixelPosition])
    val pointed = Var(Option.empty[PixelPosition])

    def text(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

    def colorName(color: SketchColor): LanguageMapContentId = color match {
      case SketchColor.Red => InteractionEditorLabel.LineSketch("Red")
      case SketchColor.Blue => InteractionEditorLabel.LineSketch("Blue")
      case SketchColor.Green => InteractionEditorLabel.LineSketch("Green")
      case SketchColor.Yellow => InteractionEditorLabel.LineSketch("Yellow")
    }

    def change(changed: SketchAnswer): Unit = if changed != state.now() then state.set(changed)

    def take(color: Option[SketchColor]): Unit = {
      tool.set(color)
      start.set(None)
    }

    def paint(color: Option[SketchColor], name: LanguageMapContentId): HtmlElement = PaintTools.tool(text(name),
      color.map(shown => styleAttr := s"background: ${shown.webName}"), tool.signal.map(_ == color), () => take(color))

    /** A press at `at`, given in steps of the grid: begins a line, ends the one begun, or erases. */
    def press(at: Point[Double]): Unit = {
      val point = e.nearest(at)
      (tool.now(), start.now()) match {
        case (None, _) => state.now().lineAt(at).foreach(line => change(state.now().erase(line)))
        case (Some(_), None) => start.set(Some(point))
        case (Some(_), Some(begun)) => finish(begun, point)
      }
    }

    def finish(begun: PixelPosition, end: PixelPosition): Unit = {
      tool.now().foreach(color => change(state.now().draw(SketchLine(begun, end, color))))
      start.set(None)
    }

    // One step of the grid is 1, with half a step around it.
    def place(event: dom.PointerEvent): Point[Double] = {
      val at = DrawingPointer.of(event, event.currentTarget.asInstanceOf[dom.Element], e.columns, e.rows).at
      Point(at.x - 0.5, at.y - 0.5)
    }

    def onKey(event: dom.KeyboardEvent): Unit = {
      val at = pointed.now().getOrElse(PixelPosition(e.rows / 2, e.columns / 2))

      def move(columns: Int, rows: Int): Unit = {
        event.preventDefault()
        pointed.set(Some(e.nearest(Point((at.column + columns).toDouble, (at.row + rows).toDouble))))
      }

      event.key match {
        case "ArrowLeft" => move(-1, 0)
        case "ArrowRight" => move(1, 0)
        case "ArrowUp" => move(0, -1)
        case "ArrowDown" => move(0, 1)
        case "Enter" | " " =>
          event.preventDefault()
          pointed.set(Some(at))
          press(at.toPoint)
        case "Escape" if start.now().nonEmpty =>
          event.preventDefault()
          event.stopPropagation()
          start.set(None)
        case _ =>
      }
    }

    def line(from: PixelPosition, to: PixelPosition, color: SketchColor, extra: String = ""): SvgElement = svg.line(svg.cls := s"line-sketch__line $extra", svg.stroke := color.webName,
      svg.x1 := from.column.toString, svg.y1 := from.row.toString, svg.x2 := to.column.toString, svg.y2 := to.row.toString)

    def dot(at: PixelPosition, name: String): SvgElement = svg.circle(svg.cls := name, svg.cx := at.column.toString, svg.cy := at.row.toString)

    val begun = start.signal.combineWith(pointed.signal, tool.signal).map {
      case (Some(from), to, Some(color)) => to.filter(_ != from).map(line(from, _, color, "line-sketch__line--begun")).toSeq :+ dot(from, "line-sketch__start")
      case _ => Nil
    }
    val described = pointed.signal.combineWith(text(InteractionEditorLabel.LineSketch("Grid"))).flatMapSwitch {
      case (Some(at), grid) => fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("Coordinate"), Seq((at.row + 1).toString, (at.column + 1).toString)).map(place => s"$grid: $place")
      case (None, grid) => Val(grid)
    }

    val grid: SvgElement = svg.svg(svg.cls := "line-sketch__grid", svg.viewBox := s"-0.5 -0.5 ${e.columns} ${e.rows}",
      svg.svgAttr("tabindex", StringAsIsCodec, None) := "0", svg.role := "application", svg.svgAttr("aria-label", StringAsIsCodec, None) <-- described,
      svg.g((for (row <- 0 until e.rows; column <- 0 until e.columns) yield dot(PixelPosition(row, column), "line-sketch__point"))*),
      svg.g(children <-- state.signal.map(_.lines.map(drawn => line(drawn.from, drawn.to, drawn.color)))),
      svg.g(children <-- begun),
      svg.g(child.maybe <-- pointed.signal.map(_.map(dot(_, "line-sketch__pointed")))),
      onPointerMove --> (event => pointed.set(Some(e.nearest(place(event))))),
      onPointerLeave --> (_ => pointed.set(None)),
      onPointerDown.filter(_.button == 0) --> (event => press(place(event))),
      // A stroke ends its line where the pointer is let go; a click leaves it begun.
      onPointerUp.filter(_.button == 0) --> { event =>
        val end = e.nearest(place(event))
        start.now().filter(_ != end).foreach(finish(_, end))
      },
      onKeyDown --> (event => onKey(event)),
      onBlur --> (_ => pointed.set(None)))

    AnswerView.Inline(div(cls := "workbook-interaction line-sketch",
      PaintTools(text(InteractionEditorLabel.LineSketch("Tools")), e.colors.map(color => paint(Some(color), colorName(color))),
        paint(None, InteractionEditorLabel.LineSketch("Erase"))),
      grid,
      p(cls := "line-sketch__hint", child.text <-- text(InteractionEditorLabel.LineSketch("Hint")))))
  }
}
