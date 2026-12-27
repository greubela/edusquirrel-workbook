package it.evadid.homepage.webElements.editor.codemirror


import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.analysis.FlowchartGutter.RowKind
import it.evadid.facades.CodeMirror
import it.evadid.core.util.logging.Logger

/** Draws a [[FlowchartGutter.Chart]] as the block editor's control-flow column: connector backgrounds with the flow
  * lines on top, without expression shapes. Each source line is as high as the larger of its text and its rows'
  * minimum heights: the chart reports the latter as [[it.evadid.facades.CodeMirror.Flowchart.minLineHeights]], which
  * the editor applies to its lines, and draws each line's slice at the resulting height.
  */
object CodeMirrorFlowchartGutter {
  private val gutterLogger = Logger.withNameAndPrefixes(Some("CodeMirrorFlowchartGutter"))
  /** The height of a line the editor has not reported. */
  private val fallbackLineHeight = 20.0
  /** The control-flow unit in pixels; flow lines are a third of it (2 px) wide. */
  private val segment = 6.0
  /** Rows that end a structure; they move onto following source lines without rows of their own (such as `}`). An
    * else row stays on its own line: the `else`, or the decision of an `else if`/`elif`.
    */
  private val closing = Set(RowKind.EndElseIf, RowKind.EndIf, RowKind.EndLoop, RowKind.Stop)

  /** `lineHeights(n)` is the height in pixels of source line `n`; `lineHeights(0)`, that of the editor's empty
    * header line above the first (0 without one). A graph's start that shares its line with other rows moves up
    * onto the line above where that line is free, as closing rows move down.
    */
  def render(chart: FlowchartGutter.Chart, lineHeights: Seq[Double]): CodeMirror.Flowchart = {
    import it.evadid.facades.CodeMirror.{Flowchart, FlowchartRow, FlowchartSlice}
    import it.evadid.vm.blocks.{BlockElements, BlockRenderingConfig, FlowLayout, FlowLine, FlowShape}
    import it.evadid.homepage.webElements.basic.CssColors
    import it.evadid.core.datastructures.vectorShapes.renderer.SvgLaminarRenderer
    import org.scalajs.dom
    import scala.scalajs.js.URIUtils.encodeURIComponent

    val lineCount = lineHeights.size - 1
    val hasHeader = lineHeights.headOption.exists(_ > 0)
    val spans = chart.flow.filter(_.nonEmpty).map(plan => (plan.map(_.line).min, plan.map(_.line).max))
    val plans = chart.flow.filter(_.nonEmpty).zipWithIndex.map { (plan, index) =>
      val others = spans.patch(index, Nil, 1)
      val (_, last) = spans(index)

      def free(line: Int) = (if line == 0 then hasHeader else line <= lineCount) &&
        !others.exists((from, to) => from <= line && line <= to)

      val trailing = Iterator.from(last + 1).takeWhile(free)
        .take(plan.reverse.takeWhile(row => closing(row.kind) && !row.fixed).size).map(FlowchartGutter.FlowLine(_, RowKind.After)).toList
      val gaps = plan.zipWithIndex.flatMap { (line, index) =>
        val next = plan.lift(index + 1).map(_.line).getOrElse(line.line)
        line :: ((line.line + 1) until next).map(FlowchartGutter.FlowLine(_, RowKind.Gap)).toList
      }
      val rows = settle(gaps ::: trailing) match {
        case start :: next :: rest if start.kind == RowKind.Start && next.line == start.line && start.line > 0 && free(start.line - 1) =>
          start.copy(line = start.line - 1) :: next :: rest
        case settled => settled
      }
      val layout = FlowLayout(rows.map { row =>
        row.kind match {
          case RowKind.Start => FlowLine.Plain(FlowShape.ProgramStarter)
          case RowKind.Stop => FlowLine.Plain(FlowShape.ProgramStopper)
          case RowKind.Return => FlowLine.Plain(FlowShape.Return)
          case RowKind.If => FlowLine.Increase(FlowShape.IfElseSplit, FlowShape.Directed(true, false))
          case RowKind.Else => FlowLine.Replace(FlowShape.IfElseCross, FlowShape.Directed(true, false))
          case RowKind.ElseIf => FlowLine.Regroup(FlowShape.ElseIfSplit, 1, List.fill(2)(FlowShape.Directed(true, false)))
          case RowKind.NextElseIf => FlowLine.Regroup(FlowShape.ElseIfResplit, 2, List.fill(2)(FlowShape.Directed(true, false)))
          case RowKind.EndIf => FlowLine.Decrease(FlowShape.IfElseUnion)
          case RowKind.EndElseIf => FlowLine.Regroup(FlowShape.ElseIfUnion, 2, Nil)
          case RowKind.Loop => FlowLine.Increase(FlowShape.RepetitionSplit, FlowShape.DownUp(false))
          case RowKind.EndLoop => FlowLine.Decrease(FlowShape.RepetitionUnion)
          case RowKind.Output => FlowLine.Plain(FlowShape.Output)
          case RowKind.Process | RowKind.Gap | RowKind.After => FlowLine.Plain(FlowShape.Directed(true, true))
        }
      })
      // A statement sharing its line with other rows still gets the three segments its arrow needs
      // (`FlowOverlay.directed` draws one from three quarters of its four-segment step).
      val shared = rows.groupBy(_.line).collect { case (line, together) if together.size > 1 => line }.toSet
      (plan, rows, layout, rows.zip(layout.flowHeights(1.0)).map { (row, weight) =>
        row -> (if Set(RowKind.Process, RowKind.Output)(row.kind) && shared(row.line) then math.max(weight, 3.0) else weight)
      })
    }

    // Rows sharing a source line split its height by their minimum heights in segments.
    def perLine(weighted: List[(FlowchartGutter.FlowLine, Double)]) = weighted.groupMapReduce(_._1.line)(_._2)(_ + _)

    val required = plans.flatMap((_, _, _, weighted) => perLine(weighted)).groupMapReduce(_._1)(_._2 * segment)(math.max)
      .filter(_._2 > 0)

    def lineHeight(line: Int) =
      math.max(lineHeights.lift(line).filter(_ > 0).getOrElse(fallbackLineHeight), required.getOrElse(line, 0.0))

    val config = BlockRenderingConfig(CssColors.blockPalette, segmentSize = segment, flowStrokeFraction = 1.0 / 3)

    def depthOf(plan: List[FlowchartGutter.FlowLine]) =
      chart.nodes.filter(node => plan.exists(_.line == node.line)).map(_.depth).minOption.getOrElse(0)

    val drawn = plans.map { (plan, rows, layout, weighted) =>
      val span = (rows.map(_.line).min, rows.map(_.line).max)
      val units = perLine(weighted)
      val heights = weighted.map((row, weight) => lineHeight(row.line) * weight / units(row.line))
      // The flow runs one segment below its rows' connectors: it passes the connector before it turns and ends in the
      // middle of the last block.
      val overlay = layout.overlay(config, heights, top = Some(2 * segment))
      val widths = layout.columnWidths(segment)
      val width = (overlay.displaySize(segment).width :: layout.stacked.toList.map((line, stack) =>
        widths.take(stack.size).sum + line.shape.naturalSize(segment).width)).max + 1
      val totalHeight = segment + heights.sum
      val svg = dom.document.createElementNS("http://www.w3.org/2000/svg", "svg")
      svg.setAttribute("xmlns", "http://www.w3.org/2000/svg")
      svg.setAttribute("width", width.toString)
      svg.setAttribute("height", totalHeight.toString)
      svg.setAttribute("viewBox", s"0 0 $width $totalHeight")
      svg.appendChild(SvgLaminarRenderer.renderElementAsSvg(gutterLogger,
        BlockElements.layout(overlay.toShape(config, layout.backgrounds(segment, heights)))).ref)
      val image = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg.outerHTML)
      val tops = heights.scanLeft(segment)(_ + _)
      val slices = rows.zipWithIndex.groupBy(_._1.line).toList.map { (line, lineRows) =>
        line -> FlowchartSlice(image, width, totalHeight, tops(lineRows.map(_._2).min), lineHeight(line))
      }
      (span, depthOf(plan), width, slices)
    }
    // A nested function's graph runs beside the graphs of enclosing functions whose lines it shares.
    val placed = drawn.sortBy(_._2).foldLeft(List.empty[((Int, Int), Int, Double, Double)]) {
      case (done, ((from, to), depth, width, _)) =>
        val x = done.collect { case ((otherFrom, otherTo), otherDepth, otherWidth, otherX)
          if otherDepth < depth && otherFrom <= to && from <= otherTo => otherX + otherWidth
        }.maxOption.getOrElse(0.0)
        ((from, to), depth, width, x) :: done
    }.reverse
    val slices = drawn.sortBy(_._2).zip(placed).flatMap { case ((_, _, _, lines), (_, _, _, x)) =>
      lines.map((line, slice) => line -> slice.copy(x = x))
    }
    val rows = slices.groupMap(_._1)(_._2).map { (line, layers) =>
      val title = chart.nodes.find(_.line == line).map(node => s"${node.kind.toString.toLowerCase}: ${node.label}").getOrElse("")
      line -> FlowchartRow(layers, title)
    }
    Flowchart(slices.map((_, slice) => slice.x + slice.width).maxOption.getOrElse(1.0), rows, required)
  }

  /** Each run of closing rows not yet on their closing braces takes the source lines of the gap rows right after it, its
    * last rows first; trailing lines after a graph (`After`) serve only this and are otherwise dropped.
    */
  private def settle(rows: List[FlowchartGutter.FlowLine]): List[FlowchartGutter.FlowLine] = rows match {
    case Nil => Nil
    case head :: tail if head.kind == RowKind.After => settle(tail)
    case head :: _ if closing(head.kind) && !head.fixed =>
      val (closings, afterClosings) = rows.span(row => closing(row.kind) && !row.fixed)
      val (gaps, rest) = afterClosings.span(row => row.kind == RowKind.Gap || row.kind == RowKind.After)
      val moved = math.min(closings.size, gaps.size)
      val (staying, moving) = closings.splitAt(closings.size - moved)
      staying ::: moving.zip(gaps).map((row, gap) => row.copy(line = gap.line)) :::
        gaps.drop(moved).filter(_.kind == RowKind.Gap) ::: settle(rest)
    case head :: tail => head :: settle(tail)
  }
}
