package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement
import it.evadid.core.datastructures.vectorShapes.blocks.BlockArrangement.Fixed
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilder

/** Progress of a control-flow path while the rows of a program are drawn top to bottom. */
enum FlowPathStatus {
  case Paused, Finished, Open, Handled
}

final case class FlowSegment(path: SvgPathBuilder[Double], isActive: Boolean, stroke: FlowStroke)

final case class FlowPath(status: FlowPathStatus, segments: Seq[FlowSegment]) {
  def lastSegment: FlowSegment = segments.last

  /** Whether the path ends hidden (after a `return`): whatever continues it stays hidden. */
  def hidden: Boolean = segments.lastOption.exists(_.stroke == FlowStroke.Hidden)

  def changeLastPath(change: SvgPathBuilder[Double] => SvgPathBuilder[Double]): FlowPath = {
    require(segments.nonEmpty, s"Cannot extend an empty control-flow path: $this")
    FlowPath(FlowPathStatus.Handled, segments.init :+ lastSegment.copy(path = change(lastSegment.path)))
  }

  def appendSegment(segment: FlowSegment): FlowPath =
    FlowPath(FlowPathStatus.Handled, segments :+ (if hidden then segment.copy(stroke = FlowStroke.Hidden) else segment))

  def appendSegmentAtEnd(segment: Point[Double] => FlowSegment): FlowPath = appendSegment(segment(lastSegment.path.current))
}

/** Arrows and junction symbols drawn on top of the control-flow lines. */
enum FlowDecorationKind {
  case StartTriangle
  case UpDownArrow(pointsDown: Boolean, isActive: Boolean)
  case LeftRightArrow(pointsLeft: Boolean, isActive: Boolean)
  case DataArrow(pointsLeft: Boolean)
  case SplitSymbol
  /** Where paths join; an inactive one lies on a deactivated path and is drawn subdued. */
  case UnionSymbol(isActive: Boolean)

  def path(center: Point[Double], segment: Double): SvgPathBuilder[Double] = {
    val paths = FlowDecorationPaths[Double](segment)
    this match {
      case StartTriangle =>
        val side = segment * 2
        val height = Math.sqrt(2) * segment
        SvgPathBuilder(center).moveToRel(Dimension(-side / 2, -height / 2)).horizontalLineWithWidth(side)
          .lineToRel(Dimension(-side / 2, height)).lineToRel(Dimension(-side / 2, -height)).closePath()
      case UpDownArrow(down, _) => if down then paths.controlArrowDown(center) else paths.controlArrowUp(center)
      case LeftRightArrow(left, _) => if left then paths.controlArrowLeft(center) else paths.controlArrowRight(center)
      case DataArrow(left) => if left then paths.dataArrowLeft(center) else paths.dataArrowRight(center)
      case SplitSymbol =>
        SvgPathBuilder(center).moveToRel(Dimension(0.0, -segment)).lineToRel(Dimension(segment, segment))
          .lineToRel(Dimension(-segment, segment)).lineToRel(Dimension(-segment, -segment))
          .lineToRel(Dimension(segment, -segment)).closePath()
      case UnionSymbol(_) => SvgPathBuilder(center).addCenteredCircle(segment).closePath()
    }
  }

  def size(segment: Double): Dimension[Double] = this match {
    case StartTriangle => Dimension(segment * 2, Math.sqrt(2) * segment)
    case UpDownArrow(_, _) | LeftRightArrow(_, _) => Dimension(segment / 5.0 * 6.0, segment / 5.0 * 8.0)
    case DataArrow(_) => Dimension(segment / 5.0 * 8.0, segment / 5.0 * 8.0)
    case SplitSymbol | UnionSymbol(_) => Dimension(segment * 2, segment * 2)
  }

  def paint(paints: BlockPaints): BlockPaint = this match {
    case StartTriangle | DataArrow(_) => paints.activeDecoration
    case UpDownArrow(_, active) => if active then paints.activeDecoration else paints.inactiveDecoration
    case LeftRightArrow(_, active) => if active then paints.activeDecoration else paints.inactiveDecoration
    case SplitSymbol => paints.flowSymbol
    case UnionSymbol(active) => if active then paints.flowSymbol else paints.inactiveFlowSymbol
  }
}

final case class FlowDecoration(kind: FlowDecorationKind, center: Point[Double])

/** Immutable builder of the control-flow overlay; each row's flow shape transforms the open paths. */
final case class FlowOverlayBuilder(paths: Seq[FlowPath], decorations: Seq[FlowDecoration]) {
  private lazy val open: Seq[(FlowPath, Int)] = paths.zipWithIndex.filter(_._1.status == FlowPathStatus.Open)

  def firstOpenPath: FlowPath = open.head._1

  def secondOpenPath: FlowPath = open(1)._1

  private def replaced(index: Int, path: FlowPath): Seq[FlowPath] = paths.updated(index, path)

  def startNewPathAt(start: Point[Double]): FlowOverlayBuilder =
    startNewPath(FlowPath(FlowPathStatus.Open, List(FlowSegment(SvgPathBuilder(start), true, FlowStroke.Active))))

  def startNewPath(path: FlowPath): FlowOverlayBuilder = copy(paths = paths :+ path)

  def changeFirstOpenPath(change: FlowPath => FlowPath): FlowOverlayBuilder =
    copy(paths = replaced(open.head._2, change(open.head._1)))

  def unionFirstTwoOpen(combine: (FlowPath, FlowPath) => FlowPath): FlowOverlayBuilder = {
    val (first, firstIndex) = open.head
    val (second, secondIndex) = open(1)
    copy(paths = paths.updated(firstIndex, combine(first, second)).patch(secondIndex, Nil, 1))
  }

  def changeLastPaused(change: FlowPath => FlowPath): FlowOverlayBuilder = {
    val index = paths.lastIndexWhere(_.status == FlowPathStatus.Paused)
    copy(paths = replaced(index, change(paths(index))))
  }

  def resetHandledToOpen(): FlowOverlayBuilder =
    copy(paths = paths.map(path => if path.status == FlowPathStatus.Handled then path.copy(status = FlowPathStatus.Open) else path))

  def addDecoration(kind: FlowDecorationKind, center: Point[Double]): FlowOverlayBuilder =
    copy(decorations = decorations :+ FlowDecoration(kind, center))

  /** The drawing's extent: path boxes measured from the origin as widths, decorations up to their far edges. */
  def displaySize(segment: Double): Dimension[Double] = {
    val ends = paths.flatMap(_.segments).map(_.path.requiresDimension).map(size => Point(size.width, size.height)) ++
      decorations.map(decoration => decoration.center.moveWithDimension(decoration.kind.size(segment).scaled(0.5)))
    Dimension(ends.map(_.x).maxOption.getOrElse(0.0), ends.map(_.y).maxOption.getOrElse(0.0))
  }

  /** Every segment and decoration as an absolute-coordinate path element, lines below decorations; the
    * `backgrounds` (see [[FlowLayout.backgrounds]]) lie below both.
    */
  def toShape(rendering: BlockRenderingConfig, backgrounds: Seq[SvgPathBuilder[Double]] = Nil): AppShapeElement[Double] = {
    val paints = rendering.paints

    def element(path: SvgPathBuilder[Double], paint: BlockPaint) =
      BlockElements.fixedPath(path, BlockElementConfig(paint, rendering.font)) -> path.bounds

    val underlay = backgrounds.map(element(_, paints.controlFlowBackground))
    val lines = paths.flatMap(_.segments).filter(_.stroke != FlowStroke.Hidden).map(segment => element(segment.path, paints.flow(segment.stroke)))
    val symbols = decorations.map(decoration =>
      element(decoration.kind.path(decoration.center, rendering.segmentSize), decoration.kind.paint(paints)))
    val all = (underlay ++ lines ++ symbols).toList
    BlockElements.composite(Fixed(all.map(_._2)), all.map(_._1), BlockElementConfig(paints.control, rendering.font))
  }
}

/** The control-flow column of one program row: its background and how it continues the flow paths. */
enum FlowShape {
  case ProgramStarter, ProgramStopper, Empty, FunctionCall
  /** A statement printing to the console: the flow passes as through any statement, with a small arrow beside it
    * pointing out of the flow, towards the code that prints.
    */
  case Output
  /** A `return` within a method: drawn as the method's end, its path goes on hidden ([[FlowStroke.Hidden]]), so the
    * rows after it (closing rows) keep their shapes without drawing a flow no run takes.
    */
  case Return
  /** A drop slot between statements: no height of its own, the flow passes straight through. */
  case Gap
  case Directed(goesDown: Boolean, isActive: Boolean)
  case DownUp(isActive: Boolean)
  case IfElseSplit, IfElseCross, IfElseUnion, RepetitionSplit, RepetitionUnion
  /** The first `else if`: the decision's paths cross as at an else; the finished branch waits in the first column,
    * deactivated, and the path taken on runs into the nested decision, which splits over the second and third column.
    */
  case ElseIfSplit
  /** A later `else if` in the same three columns: the last branch joins the deactivated column and the path taken on
    * splits again.
    */
  case ElseIfResplit
  /** The end of a chain with an else if: its three columns join into one path. */
  case ElseIfUnion

  def widthInIndentations: Int = this match {
    case ElseIfSplit | ElseIfResplit | ElseIfUnion => 3
    case IfElseSplit | IfElseCross | IfElseUnion | RepetitionSplit | RepetitionUnion => 2
    case _ => 1
  }

  def minHeightInSegments: Int = this match {
    case Gap => 0
    case ProgramStarter | ProgramStopper | Return => 3
    case Empty => 1
    case FunctionCall | Output | Directed(_, _) | DownUp(_) => 2
    case IfElseSplit => 6
    case RepetitionSplit => 8
    case IfElseCross => 4
    case RepetitionUnion => 5
    case IfElseUnion => 7
    case ElseIfSplit | ElseIfResplit => 6
    case ElseIfUnion => 5
  }

  def naturalSize(segment: Double): Dimension[Double] =
    Dimension(segment * widthInIndentations * FlowShape.columnSegments, segment * minHeightInSegments)

  /** The connector background, stretched to the row. A split carries a bracket to the right with
    * `conditionBeside`: its condition is the text beside it (in the CodeMirror gutter), not a block it holds.
    */
  def background(bounds: Bounds[Double], segment: Double, conditionBeside: Boolean = false): SvgPathBuilder[Double] = {
    val paths = FlowDecorationPaths[Double](segment)
    this match {
      case ProgramStarter => paths.buildControlFlowStart(bounds)
      case ProgramStopper => paths.buildControlFlowStop(bounds)
      case Return => paths.buildControlFlowStop(bounds, connectorBottom = true)
      case IfElseSplit | RepetitionSplit =>
        paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (false, true)), conditionBeside)
      case IfElseCross => paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (true, true)), false)
      case ElseIfSplit =>
        paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (true, true), (false, true)), conditionBeside)
      case ElseIfResplit =>
        paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (true, true), (true, true)), conditionBeside)
      case ElseIfUnion =>
        paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (true, false), (true, false)), false)
      case IfElseUnion | RepetitionUnion => paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true), (true, false)), false)
      case _ => paths.buildControlFlowBackgroundMultipleSize(bounds, List((true, true)), true)
    }
  }

  def continueFlow(flow: FlowOverlayBuilder, segment: Double, center: Point[Double], lineHeight: Double): FlowOverlayBuilder = {
    val extra = math.max(0.0, lineHeight - segment * minHeightInSegments)
    // From a column's edge to its flow line; branches leave and join at the middle of their two columns.
    val half = segment * FlowShape.columnSegments / 2
    this match {
      case ProgramStarter =>
        // The path starts one segment above its row, at the left edge.
        val height = lineHeight + segment
        flow.startNewPathAt(Point(0.0, center.y - lineHeight / 2 - segment))
          .changeFirstOpenPath(_.changeLastPath(_.moveToRel(Dimension(half, height / 2)).lineToRel(Dimension(0.0, height / 2))))
          .addDecoration(FlowDecorationKind.StartTriangle, Point(center.x, center.y - segment / 2))
      case ProgramStopper => flow.changeFirstOpenPath(FlowShape.stopped(_, segment, lineHeight).copy(status = FlowPathStatus.Finished))
      case Return =>
        // Drawn as the method's end; the path goes on hidden from where the row ends.
        flow.changeFirstOpenPath { path =>
          val start = path.lastSegment.path.current
          FlowShape.stopped(path, segment, lineHeight)
            .appendSegment(FlowSegment(SvgPathBuilder(Point(start.x, start.y + lineHeight)), true, FlowStroke.Hidden))
        }
      case Empty => flow.changeFirstOpenPath(_.changeLastPath(_.moveToRel(Dimension(0.0, lineHeight))))
      case Gap => flow.changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(lineHeight)))
      case FunctionCall => Directed(true, true).continueFlow(flow, segment, center, lineHeight)
      case Output if flow.firstOpenPath.hidden => Directed(true, false).continueFlow(flow, segment, center, lineHeight)
      case Output => Directed(true, true).continueFlow(flow, segment, center, lineHeight)
        .addDecoration(FlowDecorationKind.LeftRightArrow(false, true), center.moveWithDimension(Dimension(segment * 1.25, 0.0)))
      case Directed(_, true) if flow.firstOpenPath.hidden => Directed(true, false).continueFlow(flow, segment, center, lineHeight)
      case Directed(down, true) =>
        val (path, arrows) = FlowShape.directed(flow.firstOpenPath, segment, center, lineHeight)
        arrows.foldLeft(flow.changeFirstOpenPath(_ => path))((current, arrow) =>
          current.addDecoration(FlowDecorationKind.UpDownArrow(down, true), arrow))
      // A path waiting in an enclosing column runs straight on: arrows mark only the path being taken.
      case Directed(_, false) => flow.changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(lineHeight)))
      case DownUp(_) =>
        flow.changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(lineHeight)))
          .changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(lineHeight)))
      case IfElseSplit =>
        val parent = flow.firstOpenPath.changeLastPath(_.verticalLineWithHeight(extra / 2).lineToRel(Dimension(0.0, segment))
          .lineToRel(Dimension(half, 0.0)).lineToRel(Dimension(0.0, 2 * segment)))
        // The decision lies in the middle of its row: three segments above and below it.
        FlowShape.split(flow.changeFirstOpenPath(_ => parent.copy(status = FlowPathStatus.Paused)), parent.lastSegment.path.current,
          segment, half, extra, 3 * segment, Some(center))
      case IfElseCross =>
        // The paths swap columns one segment down, crossing in the middle, where the finished true path becomes
        // deactivated and the false path active.
        def cross(path: FlowPath, toTheRight: Boolean, stroke: FlowStroke) = {
          def x(distance: Double) = if toTheRight then distance else -distance

          def step(builder: SvgPathBuilder[Double]) = builder.lineToRel(Dimension(x(segment / 2), segment / 2))
            .horizontalLineWithWidth(x(half - segment)).lineToRel(Dimension(x(segment / 2), segment / 2))

          val toMeeting = step(path.lastSegment.path.verticalLineWithHeight(extra / 2 + segment))
          path.changeLastPath(_ => toMeeting).appendSegment(FlowSegment(step(SvgPathBuilder(toMeeting.current))
            .verticalLineWithHeight(segment + extra / 2), true, stroke))
        }

        val crossed = cross(flow.firstOpenPath, true, FlowStroke.ActiveFalse)
        val deactivated = cross(flow.secondOpenPath, false, FlowStroke.Inactive)
        flow.changeFirstOpenPath(_ => deactivated).changeFirstOpenPath(_ => crossed)
      case ElseIfSplit =>
        // As at an else, but the false path runs on into the nested decision between the second and third column.
        val (deactivated, taken) = FlowShape.turnBack(flow, segment, lineHeight, extra)
        val toDecision = taken.changeLastPath(_.horizontalLineWithWidth(3 * half - 2 * segment).lineToRel(Dimension(segment, segment)))
        FlowShape.split(flow.changeFirstOpenPath(_ => deactivated)
          .changeFirstOpenPath(_ => toDecision.copy(status = FlowPathStatus.Finished)), toDecision.lastSegment.path.current, segment,
          half, extra, half + segment)
      case ElseIfResplit =>
        // One segment down, the true path turns left across the false path; both change their styles there. The false
        // path runs straight on into the new decision, the true path into a union with the first column level with it.
        val throughFirst = flow.changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(lineHeight)))
        val toCrossing = throughFirst.firstOpenPath.changeLastPath(_.verticalLineWithHeight(extra / 2 + segment))
        val crossing = toCrossing.lastSegment.path.current
        val takenOn = toCrossing.appendSegment(FlowSegment(SvgPathBuilder(crossing).lineToRel(Dimension(half, half)), true,
          FlowStroke.ActiveFalse))
        val decision = takenOn.lastSegment.path.current
        val joint = Point(flow.firstOpenPath.lastSegment.path.current.x, decision.y)
        val withFalse = throughFirst.changeFirstOpenPath(_ => takenOn.copy(status = FlowPathStatus.Finished))
        val joined = withFalse.firstOpenPath
        val start = joined.lastSegment.path.current
        // Its two corners mirror each other, a segment wide so that the dotted one shows its slant.
        val toJoint = joined.changeLastPath(_.verticalLineWithHeight(crossing.y - start.y - segment)
            .lineToRel(Dimension(-segment, segment)).horizontalLineWithWidth(crossing.x - start.x + segment))
          .appendSegment(FlowSegment(SvgPathBuilder(crossing).horizontalLineWithWidth(joint.x - crossing.x + segment)
            .lineToRel(Dimension(-segment, segment)).verticalLineWithHeight(joint.y - crossing.y - segment), true,
            FlowStroke.InactiveTrue))
        // The branches reach their columns a segment above the row's bottom.
        FlowShape.split(withFalse.changeFirstOpenPath(_ => toJoint.copy(status = FlowPathStatus.Finished)), decision, segment,
            half, extra, half + segment)
          // The union lies on the deactivated column.
          .addDecoration(FlowDecorationKind.UnionSymbol(false), joint)
          .addDecoration(FlowDecorationKind.UpDownArrow(true, false), joint)
      case ElseIfUnion =>
        // The three columns' paths end in a union in the first column, from where the path before the decision goes on.
        val joint = flow.firstOpenPath.lastSegment.path.current.moveWithDimension(Dimension(0.0, extra / 2 + 2.5 * segment))

        def join(path: FlowPath, down: Double) = {
          val start = path.lastSegment.path.current
          path.changeLastPath(_.verticalLineWithHeight(extra / 2 + down).lineToRel(Dimension(-segment / 2, segment / 2))
            .horizontalLineWithWidth(joint.x - start.x + segment / 2)).copy(status = FlowPathStatus.Finished)
        }

        flow.changeFirstOpenPath(_.changeLastPath(_.verticalLineWithHeight(extra / 2 + 2.5 * segment)).copy(status = FlowPathStatus.Finished))
          .changeFirstOpenPath(join(_, 1.5 * segment))
          .changeFirstOpenPath(join(_, 2.5 * segment))
          .changeLastPaused(_.changeLastPath(_.moveToAbs(joint).verticalLineWithHeight(2.5 * segment + extra / 2))
            .copy(status = FlowPathStatus.Handled))
          .addDecoration(FlowDecorationKind.UnionSymbol(true), joint)
          .addDecoration(FlowDecorationKind.UpDownArrow(true, true), joint)
      case IfElseUnion =>
        def finish(path: FlowPath, toTheRight: Boolean) = {
          val finished = path.changeLastPath(_.lineToRel(Dimension(if toTheRight then half else -half, half))
            .verticalLineWithHeight(3 * segment - half))
          finished.copy(status = FlowPathStatus.Finished)
        }

        val first = finish(flow.firstOpenPath, true)
        val afterFirst = flow.changeFirstOpenPath(_ => first)
        val second = finish(afterFirst.firstOpenPath, false)
        val joined = first.lastSegment.path.current
        afterFirst.changeFirstOpenPath(_ => second)
          .changeLastPaused(_.changeLastPath(_.moveToAbs(joined).lineToRel(Dimension(0.0, 2 * segment)).horizontalLineWithWidth(-half)
            .verticalLineWithHeight(2 * segment).verticalLineWithHeight(math.max(0.0, lineHeight - segment * 7))).copy(status = FlowPathStatus.Handled))
          .addDecoration(FlowDecorationKind.UnionSymbol(true), center.moveWithDimension(Dimension(0.0, -segment)))
          .addDecoration(FlowDecorationKind.UpDownArrow(true, true), center.moveWithDimension(Dimension(0.0, -segment)))
      case RepetitionSplit =>
        val toUnion = flow.firstOpenPath.lastSegment.path.verticalLineWithHeight(extra / 2.0).verticalLineWithHeight(segment)
          .horizontalLineWithWidth(half)
        val union = toUnion.current.moveWithDimension(Dimension(0.0, segment))
        val parent = flow.firstOpenPath.changeLastPath(_ => toUnion.verticalLineWithHeight(3 * segment)).copy(status = FlowPathStatus.Paused)
        val end = parent.lastSegment.path.current
        // The exit and the loopback run half a segment beside the left column's flow line.
        val stop = SvgPathBuilder(end).lineToRel(Dimension(-half - segment / 2, half + segment / 2))
          .verticalLineWithHeight(3.5 * segment - half)
        val loopback = SvgPathBuilder(union).horizontalLineWithWidth(segment / 2 - half).verticalLineWithHeight(extra / 2.0)
          .verticalLineWithHeight(6.0 * segment)
        val accept = SvgPathBuilder(end).lineToRel(Dimension(half, half)).lineToRel(Dimension(0.0, 4 * segment - half))
          .verticalLineWithHeight(extra / 2)
        flow.changeFirstOpenPath(_ => parent)
          // The exit waits in the enclosing column until the loop ends: inactive from the split on.
          .startNewPath(FlowPath(FlowPathStatus.Handled, List(FlowSegment(stop.verticalLineWithHeight(extra / 2), false,
            FlowStroke.InactiveFalse))))
          .startNewPath(FlowPath(FlowPathStatus.Handled, List(FlowSegment(loopback, false, FlowStroke.Inactive))))
          .startNewPath(FlowPath(FlowPathStatus.Handled, List(FlowSegment(accept, false, FlowStroke.ActiveTrue))))
          .addDecoration(FlowDecorationKind.SplitSymbol, center.moveWithDimension(Dimension(0.0, segment / 2.0)))
          .addDecoration(FlowDecorationKind.DataArrow(true), center.moveWithDimension(Dimension(half, 0.0)))
          .addDecoration(FlowDecorationKind.UnionSymbol(true), union.moveWithDimension(Dimension(0.0, -segment / 2.0)))
          .addDecoration(FlowDecorationKind.UpDownArrow(true, true), union.moveWithDimension(Dimension(0.0, -segment / 2.0)))
      case RepetitionUnion =>
        // The exit becomes active one segment down, where the body's path turns back and becomes inactive.
        val stopped = flow.firstOpenPath.changeLastPath(_.verticalLineWithHeight(segment))
          .appendSegmentAtEnd(position => FlowSegment(SvgPathBuilder(position).lineToRel(Dimension(segment / 2, segment / 2))
            .verticalLineWithHeight(segment * 1.5), false, FlowStroke.ActiveFalse))
          .copy(status = FlowPathStatus.Finished)
        val end = stopped.lastSegment.path.current
        flow.changeFirstOpenPath(_ => stopped)
          .unionFirstTwoOpen { (first, second) =>
            val shortened = second.changeLastPath(_.lineToRel(Dimension(-segment, segment)))
            val combining = SvgPathBuilder(shortened.lastSegment.path.current).horizontalLineWithWidth(2.5 * segment - 2 * half)
              .lineToRel(Dimension(-segment, -segment))
            FlowPath(FlowPathStatus.Finished, shortened.appendSegment(FlowSegment(combining, false, FlowStroke.Inactive)).segments ++ first.segments)
          }
          .changeLastPaused(_.changeLastPath(_.moveToAbs(end).lineToRel(Dimension(0.0, 2 * segment)).verticalLineWithHeight(extra))
            .copy(status = FlowPathStatus.Handled))
          .addDecoration(FlowDecorationKind.UnionSymbol(true), end)
    }
  }
}

object FlowShape {
  /** The width of one control-flow column in segments; its flow line runs in the middle. */
  val columnSegments = 4

  /** `path` ending in the bar of a method's end, halfway down a row of `lineHeight`. */
  private def stopped(path: FlowPath, segment: Double, lineHeight: Double): FlowPath = {
    val height = lineHeight - segment / 2
    path.changeLastPath(_.lineToRel(Dimension(0.0, height / 2)).moveToRel(Dimension(-segment, 0.0)).horizontalLineWithWidth(2 * segment))
  }

  /** A straight row with an arrow per four segments of height; a row of at least three of them still takes one,
    * closer to the line pieces around it.
    */
  private def directed(path: FlowPath, segment: Double, center: Point[Double], lineHeight: Double): (FlowPath, List[Point[Double]]) = {
    val arrowStep = segment * 4
    val arrowHeight = segment / 5.0 * 9.0
    val gap = segment / 5.0
    val count = (lineHeight / arrowStep).toInt match {
      case 0 if lineHeight >= 0.75 * arrowStep => 1
      case whole => whole
    }
    val lineLength = math.min(arrowStep - arrowHeight - gap, lineHeight - arrowHeight - 2 * gap)
    val top = center.y - lineHeight / 2
    val arrows = (0 until count).toList
    val withArrows = arrows.foldLeft(path) { (current, _) =>
      current.changeLastPath(_.verticalLineWithHeight(lineLength / 2).moveToRel(Dimension(0.0, arrowHeight + 2 * gap))
        .verticalLineWithHeight(lineLength / 2))
    }
    val step = lineLength + arrowHeight + 2 * gap
    val centers = arrows.map(index => Point(center.x, top + step * index + lineLength / 2 + gap + arrowHeight / 2))
    (withArrows.changeLastPath(_.verticalLineWithHeight(lineHeight - step * arrows.size)), centers)
  }

  /** A decision at `decision` splitting into the false path to the left, which waits inactive in its column, and the
    * active true path to the right, both running `down` and then the other half of the row's `extra` height. Its
    * symbols lie at the decision unless `symbol` is given (the middle of a row lower than its minimum).
    */
  private def split(flow: FlowOverlayBuilder, decision: Point[Double], segment: Double, half: Double, extra: Double,
      down: Double, symbol: Option[Point[Double]] = None): FlowOverlayBuilder = {
    def branch(toTheRight: Boolean) = SvgPathBuilder(decision).lineToRel(Dimension(if toTheRight then half else -half, half))
      .verticalLineWithHeight(down - half).verticalLineWithHeight(extra / 2)

    flow.startNewPath(FlowPath(FlowPathStatus.Handled, List(FlowSegment(branch(false), false, FlowStroke.InactiveFalse))))
      .startNewPath(FlowPath(FlowPathStatus.Open, List(FlowSegment(branch(true), false, FlowStroke.ActiveTrue))))
      .addDecoration(FlowDecorationKind.SplitSymbol, symbol.getOrElse(decision))
      .addDecoration(FlowDecorationKind.DataArrow(true), symbol.getOrElse(decision).moveWithDimension(Dimension(half, 0.0)))
  }

  /** The first two open paths of an else if: the true path (right) turns left one segment down and back into the
    * left column, where it waits, deactivated from where the false path (left) crosses it on its way right. Returns the
    * true path, finished to the row's bottom, and the false path, ending a segment right of the left column and two
    * segments down.
    */
  private def turnBack(flow: FlowOverlayBuilder, segment: Double, lineHeight: Double, extra: Double): (FlowPath, FlowPath) = {
    val falsePath = flow.firstOpenPath
    val truePath = flow.secondOpenPath
    val left = falsePath.lastSegment.path.current
    val right = truePath.lastSegment.path.current
    val crossing = left.moveWithDimension(Dimension(segment / 2, extra / 2 + 1.5 * segment))
    val turned = truePath.changeLastPath(_.verticalLineWithHeight(extra / 2).lineToRel(Dimension(-segment, segment))
        .horizontalLineWithWidth(left.x - right.x + 2 * segment).lineToRel(Dimension(-segment / 2, segment / 2)))
      .appendSegment(FlowSegment(SvgPathBuilder(crossing).lineToRel(Dimension(-segment / 2, segment / 2))
        .verticalLineWithHeight(lineHeight - extra / 2 - 2 * segment), true, FlowStroke.Inactive))
    val taken = falsePath.changeLastPath(_.verticalLineWithHeight(extra / 2 + segment).lineToRel(Dimension(segment / 2, segment / 2)))
      .appendSegment(FlowSegment(SvgPathBuilder(crossing).lineToRel(Dimension(segment / 2, segment / 2)), true,
        FlowStroke.ActiveFalse))
    (turned, taken)
  }
}

/** One row of a control-flow column; nesting pushes the flow shape continuing in later rows. */
enum FlowLine {
  case Plain(shape: FlowShape)
  case Increase(shape: FlowShape, push: FlowShape)
  case Replace(shape: FlowShape, push: FlowShape)
  case Decrease(shape: FlowShape)
  /** Replaces the `pop` innermost enclosing columns by `push`, as the rows of an `else if` chain do. */
  case Regroup(shape: FlowShape, pop: Int, push: List[FlowShape])

  def shape: FlowShape

  def pops: Int = this match {
    case Replace(_, _) | Decrease(_) => 1
    case Regroup(_, pop, _) => pop
    case _ => 0
  }

  def pushAfter: List[FlowShape] = this match {
    case Increase(_, push) => List(push)
    case Replace(_, push) => List(push)
    case Regroup(_, _, push) => push
    case _ => Nil
  }
}

/** The rows of a program's control flow with the enclosing flow shapes of every row. */
final case class FlowLayout(lines: Seq[FlowLine]) {
  /** Each line with the stack of enclosing flow shapes, outermost first. */
  lazy val stacked: Seq[(FlowLine, List[FlowShape])] =
    lines.foldLeft((List.empty[FlowShape], Vector.empty[(FlowLine, List[FlowShape])])) { case ((stack, result), line) =>
      val current = stack.drop(line.pops)
      val next = line.pushAfter ::: current
      (next, result :+ (line -> current.reverse))
    }._2

  def columnWidths(segment: Double): Seq[Double] = {
    val depth = stacked.map(_._2.size).maxOption.getOrElse(0)
    (0 until depth).map(column => stacked.flatMap(_._2.lift(column)).map(_.naturalSize(segment).width).max)
  }

  /** The minimum row heights from the flow shapes alone. */
  def flowHeights(segment: Double): Seq[Double] =
    stacked.map((line, stack) => FlowLayout.minimumHeight(line, stack, segment))

  /** The connector backgrounds under `overlay` for rows of the same heights: each row's own flow shape, and each
    * enclosing column as one strip per run of rows it encloses, as the nested blocks of the block editor show them.
    * The rows hold no expression blocks, so splits carry a bracket for the condition beside them.
    */
  def backgrounds(segment: Double, heights: Seq[Double]): Seq[SvgPathBuilder[Double]] = {
    require(heights.size == lines.size, "Every flow row needs a height")
    val widths = columnWidths(segment)
    val offsets = widths.scanLeft(0.0)(_ + _)
    val tops = heights.scanLeft(segment)(_ + _)
    val rows = stacked.indices.map(index => (stacked(index)._2.size, tops(index), heights(index)))
    val strips = widths.indices.flatMap { column =>
      val runs = rows.zipWithIndex.filter(_._1._1 > column).foldLeft(List.empty[(Int, Double, Double)]) {
        case ((last, top, bottom) :: rest, ((_, _, height), index)) if index == last + 1 => (index, top, bottom + height) :: rest
        case (runs, ((_, top, height), index)) => (index, top, top + height) :: runs
      }
      runs.reverse.map((_, top, bottom) => FlowDecorationPaths[Double](segment)
        .buildControlFlowBackground(Bounds(Point(offsets(column), top), Dimension(widths(column), bottom - top)), false, true))
    }
    val own = stacked.zip(rows).map { case ((line, _), (depth, top, height)) =>
      line.shape.background(Bounds(Point(offsets(depth), top), Dimension(line.shape.naturalSize(segment).width, height)), segment,
        conditionBeside = true)
    }
    strips ++ own
  }

  /** Draws the overlay for rows of the given heights; the first row starts `top` (by default one segment) below the
    * origin.
    */
  def overlay(rendering: BlockRenderingConfig, heights: Seq[Double], top: Option[Double] = None): FlowOverlayBuilder = {
    require(heights.size == lines.size, "Every flow row needs a height")
    val segment = rendering.segmentSize
    val widths = columnWidths(segment)
    val centers = widths.scanLeft(0.0)(_ + _).zip(widths).map((offset, width) => offset + width / 2)
    stacked.zip(heights).foldLeft((FlowOverlayBuilder(Nil, Nil), top.getOrElse(segment))) {
      case ((builder, top), ((line, stack), height)) =>
        val centerY = top + height / 2
        val nested = stack.reverse.zip(centers).foldLeft(builder) {
          case (current, (shape, centerX)) => shape.continueFlow(current, segment, Point(centerX, centerY), height)
        }
        val ownX = widths.take(stack.size).sum + line.shape.naturalSize(segment).width / 2
        (line.shape.continueFlow(nested, segment, Point(ownX, centerY), height).resetHandledToOpen(), top + height)
    }._1
  }
}

object FlowLayout {
  /** A row's minimum height from its own and the enclosing flow shapes; a gap row takes no height. */
  def minimumHeight(line: FlowLine, stack: List[FlowShape], segment: Double): Double =
    if line.shape == FlowShape.Gap then 0.0 else (line.shape :: stack).map(_.naturalSize(segment).height).max
}
