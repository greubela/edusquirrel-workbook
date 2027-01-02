package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.*
import org.scalajs.dom
import org.scalajs.dom.CanvasRenderingContext2D
import scala.scalajs.js

/** A canvas context whose drawing becomes SVG ([[CanvasSvg]]) instead of pixels: code that draws on a canvas, such as
  * Snap's blocks, draws on [[context]] unchanged. It is the context of a canvas nobody sees, so the browser keeps its
  * colors, line, font and transform and measures its texts; its commands that draw record here. Images drawn on it
  * (`drawImage`) are left out.
  */
private[snap] final class SvgRecordingContext:
  private val drawing = State(CanvasSvg.empty)

  val context: CanvasRenderingContext2D =
    dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement].getContext("2d").asInstanceOf[CanvasRenderingContext2D]

  private val canvas = context.asInstanceOf[js.Dynamic]
  // Snap scales contexts to the screen's pixels; an SVG needs none.
  canvas.resetTransform()
  record()

  /** What was drawn from the origin to `width`, `height`, as an SVG document. */
  def document(width: Double, height: Double): String = drawing.now().document(width, height)

  private def record(): Unit =
    def command(name: String)(change: js.Function): Unit = canvas.updateDynamic(name)(change)

    def draws(change: CanvasSvg => CanvasSvg): Unit = drawing.update(change)

    command("beginPath")((() => draws(_.beginPath)): js.Function0[Unit])
    command("closePath")((() => draws(_.closePath)): js.Function0[Unit])
    command("moveTo")(((x: Double, y: Double) => draws(_.moveTo(x, y))): js.Function2[Double, Double, Unit])
    command("lineTo")(((x: Double, y: Double) => draws(_.lineTo(x, y))): js.Function2[Double, Double, Unit])
    command("quadraticCurveTo")(((cx: Double, cy: Double, x: Double, y: Double) =>
      draws(_.quadraticCurveTo(cx, cy, x, y))): js.Function4[Double, Double, Double, Double, Unit])
    command("bezierCurveTo")(((sx: Double, sy: Double, ex: Double, ey: Double, x: Double, y: Double) =>
      draws(_.bezierCurveTo(sx, sy, ex, ey, x, y))): js.Function6[Double, Double, Double, Double, Double, Double, Unit])
    command("arc")(((x: Double, y: Double, radius: Double, start: Double, end: Double, back: js.UndefOr[Boolean]) =>
      draws(_.arc(x, y, radius, start, end, back.contains(true)))): js.Function6[Double, Double, Double, Double, Double, js.UndefOr[Boolean], Unit])
    command("arcTo")(((x1: Double, y1: Double, x2: Double, y2: Double, radius: Double) =>
      draws(_.arcTo(x1, y1, x2, y2, radius))): js.Function5[Double, Double, Double, Double, Double, Unit])
    command("rect")(((x: Double, y: Double, width: Double, height: Double) =>
      draws(_.rect(x, y, width, height))): js.Function4[Double, Double, Double, Double, Unit])
    command("roundRect")(((x: Double, y: Double, width: Double, height: Double, radius: Double) =>
      draws(_.roundRect(x, y, width, height, radius))): js.Function5[Double, Double, Double, Double, Double, Unit])
    command("fill")(((rule: js.UndefOr[String]) => draws(_.fill(look("fillStyle"), rule.contains("evenodd")))): js.Function1[js.UndefOr[String], Unit])
    command("stroke")((() => draws(_.stroke(look("strokeStyle"), line))): js.Function0[Unit])
    command("fillRect")(((x: Double, y: Double, width: Double, height: Double) =>
      draws(_.fillRect(x, y, width, height, look("fillStyle")))): js.Function4[Double, Double, Double, Double, Unit])
    command("strokeRect")(((x: Double, y: Double, width: Double, height: Double) =>
      draws(_.strokeRect(x, y, width, height, look("strokeStyle"), line))): js.Function4[Double, Double, Double, Double, Unit])
    command("fillText")(((text: js.Any, x: Double, y: Double) =>
      draws(_.fillText(text.toString, x, y + baselineBelow, context.font, anchor, look("fillStyle")))): js.Function3[js.Any, Double, Double, Unit])
    command("clip")((() => draws(_.clipToPath(transform))): js.Function0[Unit])
    // The canvas keeps its own state along with the clip recorded here.
    Seq[(String, CanvasSvg => CanvasSvg)]("save" -> (_.save), "restore" -> (_.restore)).foreach { (name, change) =>
      val native = canvas.selectDynamic(name)
      command(name)((() => { native.applyDynamic("call")(canvas); draws(change) }): js.Function0[Unit])
    }
    gradients("createLinearGradient", at => GradientShape.Linear(at(0), at(1), at(2), at(3)))
    gradients("createRadialGradient", at => GradientShape.Radial(at(0), at(1), at(2), at(3), at(4), at(5)))

  /** The canvas's own gradients, which it accepts and answers as its style, each marked with its number here. */
  private def gradients(name: String, shape: js.Array[Double] => GradientShape): Unit =
    val native = canvas.selectDynamic(name)
    canvas.updateDynamic(name)(js.Any.fromFunction6[Double, Double, Double, Double, js.UndefOr[Double], js.UndefOr[Double], js.Dynamic]((a, b, c, d, e, f) => {
      val at = js.Array(a, b, c, d) ++ e.toList ++ f.toList
      val gradient = native.applyDynamic("apply")(canvas, at)
      val (recorded, number) = drawing.now().withGradient(shape(at))
      drawing.set(recorded)
      gradient.updateDynamic(SvgRecordingContext.NumberKey)(number)
      gradient.updateDynamic("addColorStop")(((offset: Double, color: js.Any) =>
        drawing.update(_.withColorStop(number, offset, color.toString))): js.Function2[Double, js.Any, Unit])
      gradient
    }))

  private def look(style: String): Look =
    val paint = canvas.selectDynamic(style) match
      case color if js.typeOf(color) == "string" => Paint.Color(color.asInstanceOf[String])
      case gradient => Paint.Gradient(gradient.selectDynamic(SvgRecordingContext.NumberKey).asInstanceOf[Int])
    Look(paint, transform, context.globalAlpha,
      Some(Shadow(context.shadowOffsetX, context.shadowOffsetY, context.shadowBlur, context.shadowColor)))

  private def line: Line = Line(context.lineWidth, context.lineCap, context.lineJoin, context.getLineDash().toSeq)

  private def transform: Transform =
    val matrix = canvas.getTransform()

    def part(name: String): Double = matrix.selectDynamic(name).asInstanceOf[Double]

    Transform(part("a"), part("b"), part("c"), part("d"), part("e"), part("f"))

  private def anchor: TextAnchor = context.textAlign match
    case "center" => TextAnchor.Middle
    case "right" | "end" => TextAnchor.End
    case _ => TextAnchor.Start

  /** How far the alphabetic baseline, where SVG places a text, lies below the canvas's `textBaseline`. */
  private def baselineBelow: Double =
    val chosen = context.textBaseline
    if chosen == "alphabetic" then 0.0
    else
      def descent: Double = canvas.measureText("").fontBoundingBoxDescent.asInstanceOf[Double]

      val below = descent
      context.textBaseline = "alphabetic"
      val fromAlphabetic = descent
      context.textBaseline = chosen
      below - fromAlphabetic

private[snap] object SvgRecordingContext:
  private val NumberKey = "eduGradientNumber"
