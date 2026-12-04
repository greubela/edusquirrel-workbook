package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror


import it.evadid.core.datastructures.vectorShapes.renderer.FlowchartGutter

/** Draws a [[FlowchartGutter.Chart]] as the block editor's control-flow column: connector backgrounds with the flow
  * lines on top, without expression shapes. Each source line is as high as the larger of its text and its rows'
  * minimum heights: the chart reports the latter as [[it.evadid.facades.CodeMirror.Flowchart.minLineHeights]], which
  * the editor applies to its lines, and draws each line's slice at the resulting height.
  */
object CodeMirrorFlowchartGutter {
  private val gutterLogger = it.evadid.util.logging.Logger.withNameAndPrefixes(Some("CodeMirrorFlowchartGutter"))
  /** The height of a line the editor has not reported. */
  private val fallbackLineHeight = 20.0
  /** The control-flow unit in pixels; flow lines are a fifth of it wide, so 5 keeps them at least 1 px wide. */
  private val segment = 5.0
  /** Rows that end a structure; they move onto following source lines without rows of their own (such as `}`). An
    * else row stays on its own line: the `else`, or the decision of an `else if`/`elif`.
    */
  private val closing = Set("endelseif", "endif", "endloop", "stop")

  /** `lineHeights(n)` is the height in pixels of source line `n`; `lineHeights(0)`, that of the editor's empty
    * header line above the first (0 without one). A graph's start that shares its line with other rows moves up
    * onto the line above where that line is free, as closing rows move down.
    */
  def render(chart: FlowchartGutter.Chart, lineHeights: Seq[Double]): it.evadid.facades.CodeMirror.Flowchart = {
    import it.evadid.facades.CodeMirror.{Flowchart, FlowchartRow, FlowchartSlice}
    import it.evadid.core.datastructures.vectorShapes.blocks.{BlockElements, BlockRenderingConfig, FlowLayout, FlowLine, FlowShape}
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
        .take(closingGroups(plan.reverse.takeWhile(row => closing(row.kind)).reverse).size).map(FlowchartGutter.FlowLine(_, "after")).toList
      val gaps = plan.zipWithIndex.flatMap { (line, index) =>
        val next = plan.lift(index + 1).map(_.line).getOrElse(line.line)
        line :: ((line.line + 1) until next).map(FlowchartGutter.FlowLine(_, "gap")).toList
      }
      val rows = settle(gaps ::: trailing) match {
        case start :: next :: rest if start.kind == "start" && next.line == start.line && start.line > 0 && free(start.line - 1) =>
          start.copy(line = start.line - 1) :: next :: rest
        case settled => settled
      }
      val layout = FlowLayout(rows.map { row => row.kind match {
        case "start" => FlowLine.Plain(FlowShape.ProgramStarter)
        case "stop" => FlowLine.Plain(FlowShape.ProgramStopper)
        case "if" => FlowLine.Increase(FlowShape.IfElseSplit, FlowShape.Directed(true, false))
        case "else" => FlowLine.Replace(FlowShape.IfElseCross, FlowShape.Directed(true, false))
        case "elseif" => FlowLine.Widen(FlowShape.ElseIfSplit, FlowShape.Directed(true, false))
        case "endif" | "endelseif" => FlowLine.Decrease(FlowShape.IfElseUnion)
        case "loop" => FlowLine.Increase(FlowShape.RepetitionSplit, FlowShape.DownUp(false))
        case "endloop" => FlowLine.Decrease(FlowShape.RepetitionUnion)
        case _ => FlowLine.Plain(FlowShape.Directed(true, true))
      }})
      (plan, rows, layout, rows.zip(layout.flowHeights(1.0)))
    }
    // Rows sharing a source line split its height by their minimum heights in segments.
    def perLine(weighted: List[(FlowchartGutter.FlowLine, Double)]) = weighted.groupMapReduce(_._1.line)(_._2)(_ + _)
    val required = plans.flatMap((_, _, _, weighted) => perLine(weighted)).groupMapReduce(_._1)(_._2 * segment)(math.max)
      .filter(_._2 > 0)
    def lineHeight(line: Int) =
      math.max(lineHeights.lift(line).filter(_ > 0).getOrElse(fallbackLineHeight), required.getOrElse(line, 0.0))
    val config = BlockRenderingConfig(segmentSize = segment)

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
          if otherDepth < depth && otherFrom <= to && from <= otherTo => otherX + otherWidth }.maxOption.getOrElse(0.0)
        ((from, to), depth, width, x) :: done
    }.reverse
    val slices = drawn.sortBy(_._2).zip(placed).flatMap { case ((_, _, _, lines), (_, _, _, x)) =>
      lines.map((line, slice) => line -> slice.copy(x = x))
    }
    val rows = slices.groupMap(_._1)(_._2).map { (line, layers) =>
      val title = chart.nodes.find(_.line == line).map(node => s"${node.kind}: ${node.label}").getOrElse("")
      line -> FlowchartRow(layers, title)
    }
    Flowchart(slices.map((_, slice) => slice.x + slice.width).maxOption.getOrElse(1.0), rows, required)
  }

  /** Each run of closing rows takes the source lines of the gap rows right after it, its last rows first; trailing
    * lines after a graph (kind `after`) serve only this and are otherwise dropped. The ends of an `else if` chain
    * share one line, as they share their closing brace.
    */
  private def settle(rows: List[FlowchartGutter.FlowLine]): List[FlowchartGutter.FlowLine] = rows match {
    case Nil => Nil
    case head :: tail if head.kind == "after" => settle(tail)
    case head :: _ if closing(head.kind) =>
      val (closings, afterClosings) = rows.span(row => closing(row.kind))
      val (gaps, rest) = afterClosings.span(row => row.kind == "gap" || row.kind == "after")
      val groups = closingGroups(closings)
      val moved = math.min(groups.size, gaps.size)
      val (staying, moving) = groups.splitAt(groups.size - moved)
      staying.flatten ::: moving.zip(gaps).flatMap((group, gap) => group.map(_.copy(line = gap.line))) :::
        gaps.drop(moved).filter(_.kind == "gap") ::: settle(rest)
    case head :: tail => head :: settle(tail)
  }

  /** Closing rows by the line they take: an `else if`'s end joins the end after it. */
  private def closingGroups(rows: List[FlowchartGutter.FlowLine]): List[List[FlowchartGutter.FlowLine]] =
    rows.foldRight(List.empty[List[FlowchartGutter.FlowLine]]) {
      case (row, next :: rest) if row.kind == "endelseif" => (row :: next) :: rest
      case (row, groups) => List(row) :: groups
    }
}
