package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.{Bounds, Point}

/** Draws with `layout` and then moves boxes and lines together, first sideways, then upwards, as close as `spacing`
  * allows. They keep their order, lines their shape and the points where they meet their boxes. A box stands centred
  * over several that one line leads down to, as far as the width allows. Boxes of a row stay at one height if lines lead
  * to them from the same box or if they have no lines.
  */
final case class CompactLayout(layout: GraphLayout, spacing: GraphSpacing) extends GraphLayout {

  import CompactLayout.*

  override def draw(graph: ElkGraph, maxWidth: Double): ElkGraph =
    Axis.values.foldLeft(layout.draw(graph, maxWidth))((drawing, axis) => Pass(drawing, axis, spacing).moved)
}

object CompactLayout {
  /** The direction a pass moves things in; `at` is a point's place along it, `across` the one that stays. */
  private enum Axis {
    case Sideways, Upwards

    def at(point: Point[Double]): Double = if this == Sideways then point.x else point.y

    def across(point: Point[Double]): Double = if this == Sideways then point.y else point.x

    def movedTo(point: Point[Double], place: Double): Point[Double] = if this == Sideways then Point(place, point.y) else Point(point.x, place)
  }

  /** A place on the axis that is found: the value of `variable` plus `offset`. */
  private final case class Place(variable: Int, offset: Double)

  /** The part of a trunk that lies across the axis at `at`. */
  private final case class Line(trunk: String, at: Double)

  /** What keeps its distance: a box or, with a `trunk`, a line; it starts at `at` and covers `from` to `to` across the axis. */
  private final case class Item(place: Place, at: Double, size: Double, from: Double, to: Double, trunk: Option[String])

  /** An edge as drawn: its trunk, which the edges of a port share, and its ends from top to bottom. */
  private final case class Course(edge: ElkEdge, section: ElkEdgeSection, trunk: String, upper: ElkNode, lower: ElkNode) {
    val parts: Seq[(Point[Double], Point[Double])] = section.points.zip(section.points.tail)
  }

  /** What counts how much: a narrow drawing above all, then boxes centred over their lower ones, then short lines, then
    * boxes near the origin.
    */
  private val (extentWeight, centringWeight, lengthWeight, originWeight) = (1000.0, 20.0, 2.0, 0.01)

  /** Lines closer than this count as one. */
  private val tolerance = 0.01

  private final case class Pass(drawing: ElkGraph, axis: Axis, spacing: GraphSpacing) {
    private val boxes: Map[String, Bounds[Double]] = drawing.children.flatMap(node => node.bounds.map(node.id -> _)).toMap
    private val nodes: Seq[ElkNode] = drawing.children.filter(node => boxes.contains(node.id))

    private val courses: Seq[Course] = drawing.edges.flatMap(edge => edge.section.map { section =>
      val (source, target) = (drawing.nodeAt(edge.source), drawing.nodeAt(edge.target))
      val (upper, lower, startsAt) = if section.startPoint.y <= section.endPoint.y then (source, target, edge.source) else (target, source, edge.target)
      Course(edge, section, if startsAt == upper.id then edge.id else startsAt, upper, lower)
    })

    /** Each trunk's upper box and the boxes it leads down to. */
    private val families: Seq[(ElkNode, Seq[ElkNode])] = courses.groupBy(_.trunk).values.toSeq.map(family => family.head.upper -> family.map(_.lower).distinct)

    private val single: Seq[ElkNode] = { val connected = courses.flatMap(course => Seq(course.upper.id, course.lower.id)).toSet; nodes.filterNot(node => connected(node.id)) }

    /** The boxes to centre, each with those below it. */
    private val centred: Seq[(ElkNode, Seq[ElkNode])] = if axis == Axis.Upwards then Nil else families.filter(_._2.size > 1)

    private def start(node: ElkNode): Double = axis.at(boxes(node.id).startPoint)

    private def size(node: ElkNode): Double = axis.at(boxes(node.id).endPoint) - start(node)

    /** The variable of each box; moving upwards, boxes that stay at one height share one. */
    private val variableOf: Map[String, Int] = {
      val own = nodes.map(node => node.id -> node.id).toMap
      val shared = if axis == Axis.Sideways then own else (courses.groupMap(_.upper)(_.lower).values.toSeq :+ single).flatMap(_.groupBy(start).values).foldLeft(own) { (known, siblings) =>
        val joined = siblings.map(node => known(node.id)).toSet
        known.view.mapValues(group => if joined(group) then joined.min else group).toMap
      }
      val numbers = nodes.map(node => shared(node.id)).distinct.zipWithIndex.toMap
      shared.view.mapValues(numbers).toMap
    }

    private def isLine(part: (Point[Double], Point[Double])): Boolean = axis.at(part._1) == axis.at(part._2)

    /** The places lines have by the boxes they meet, which they move with. */
    private val meets: Map[Line, Seq[Place]] = courses.flatMap { course =>
      val section = course.section
      Seq((course.edge.source, section.startPoint, course.parts.head), (course.edge.target, section.endPoint, course.parts.last))
        .filter((_, _, part) => isLine(part)).map { (end, point, _) =>
          val node = drawing.nodeAt(end)
          Line(course.trunk, axis.at(point)) -> Place(variableOf(node.id), axis.at(point) - start(node))
        }
    }.groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap

    private val lines: Seq[(Line, Double, Double)] = courses.flatMap(course => course.parts.filter(isLine).map((from, to) =>
      (Line(course.trunk, axis.at(from)), axis.across(from).min(axis.across(to)), axis.across(from).max(axis.across(to))))).distinct

    private val boxVariables: Int = variableOf.values.toSet.size
    private val free: Map[Line, Int] = lines.map(_._1).distinct.filterNot(meets.contains).zipWithIndex.map((line, index) => line -> (boxVariables + index)).toMap

    private def placeOf(line: Line): Place = meets.get(line).flatMap(_.headOption).getOrElse(Place(free(line), 0))

    private val extent: Int = boxVariables + free.size

    private val items: Seq[Item] = nodes.map { node =>
      val box = boxes(node.id)
      Item(Place(variableOf(node.id), 0), start(node), size(node), axis.across(box.startPoint), axis.across(box.endPoint), None)
    } ++ lines.map((line, from, to) => Item(placeOf(line), line.at, 0, from, to, Some(line.trunk)))

    private val joined: Set[(Int, Int)] = courses.map(course => variableOf(course.upper.id) -> variableOf(course.lower.id)).toSet

    private def distance(one: Item, next: Item): Double = (one.trunk, next.trunk) match {
      case (None, None) => if axis == Axis.Upwards && joined(one.place.variable -> next.place.variable) then 2 * spacing.headRoom else spacing.gap
      case (Some(trunk), Some(other)) => if trunk == other then 0 else spacing.trackGap
      case _ => if axis == Axis.Upwards then spacing.headRoom else spacing.gap / 2
    }

    /** How far beside each other two items may pass: moved upwards past a box, a line would run on too close to it. */
    private def room(one: Item, next: Item): Double = (one.trunk, next.trunk) match {
      case (None, None) => spacing.gap / 2
      case (Some(trunk), Some(other)) => if axis == Axis.Upwards && trunk != other then spacing.trackGap - tolerance else 0
      case _ => if axis == Axis.Upwards then spacing.gap / 2 - tolerance else 0
    }

    /** That each item stays behind those before it that it would otherwise run into, at the distance they now have at most. */
    private def apart: Seq[LinearProgram.Bound] = {
      val sorted = items.sortBy(item => (item.at, item.size))
      val needs = for {
        (one, index) <- sorted.zipWithIndex
        next <- sorted.drop(index + 1)
        if one.place.variable != next.place.variable && one.at + one.size <= next.at
        if one.from <= next.to + room(one, next) && next.from <= one.to + room(one, next)
      } yield (one, next, distance(one, next).min(next.at - one.at - one.size))
      // What the items between two already ensure would only slow the search down.
      val needed = needs.map((one, next, least) => (one, next) -> least).toMap
      val after = needs.groupMap(_._1)(_._2)
      needs.filterNot((one, next, least) => after(one).exists(between => between != next &&
          needed.get(between -> next).exists(_ + needed(one -> between) + between.size >= least)))
        .map((one, next, least) => atMost(one.place, one.size + least, next.place))
    }

    /** That `one` plus `distance` is at most `other`. */
    private def atMost(one: Place, distance: Double, other: Place): LinearProgram.Bound =
      LinearProgram.Bound(Map(one.variable -> 1.0, other.variable -> -1.0), other.offset - one.offset - distance)

    /** That a line stays at the same point of every box it meets. */
    private def attached: Seq[LinearProgram.Bound] = meets.values.toSeq.flatMap(places =>
      places.zip(places.drop(1)).filter((one, other) => one.variable != other.variable).flatMap((one, other) => Seq(atMost(one, 0, other), atMost(other, 0, one))))

    private def inside: Seq[LinearProgram.Bound] = items.map(item => atMost(item.place, item.size, Place(extent, 0)))

    /** How far each box to centre is from the middle of the lower ones, as a variable of its own. */
    private def centring: Seq[LinearProgram.Bound] = centred.zipWithIndex.flatMap { case ((upper, lower), index) =>
      val sorted = lower.sortBy(node => start(node) + size(node) / 2)
      val terms = Seq(upper -> 2.0, sorted.head -> -1.0, sorted.last -> -1.0)
      val sum = total(terms.map((node, factor) => variableOf(node.id) -> factor))
      val known = terms.map((node, factor) => factor * size(node) / 2).sum
      val off = (extent + 1 + index) -> -1.0
      Seq(LinearProgram.Bound(sum + off, -known), LinearProgram.Bound(sum.view.mapValues(-_).toMap + off, known))
    }

    /** From where to where the lines running along the axis reach. */
    private def lengths: Seq[(Int, Int)] = axis match {
      case Axis.Upwards => courses.map(course => variableOf(course.upper.id) -> variableOf(course.lower.id))
      case Axis.Sideways => courses.flatMap(course => course.parts.filterNot(isLine).map((from, to) => Seq(from, to).map(axis.at).sorted
        .map(at => placeOf(Line(course.trunk, at)).variable)).collect { case Seq(low, high) => low -> high })
    }

    private def total(terms: Seq[(Int, Double)]): Map[Int, Double] = terms.groupMapReduce(_._1)(_._2)(_ + _)

    private val off: Range = extent + 1 to extent + centred.size

    /** The drawing with everything at its found place. */
    def moved: ElkGraph = LinearProgram(extent + 1 + off.size, apart ++ attached ++ inside ++ centring,
      total((extent -> -extentWeight) +: (off.map(_ -> -centringWeight) ++ (0 until boxVariables).map(_ -> -originWeight) ++
        lengths.flatMap((low, high) => Seq(low -> lengthWeight, high -> -lengthWeight))))).solution.fold(drawing) { found =>
      def at(place: Place): Double = found(place.variable) + place.offset
      def moved(point: Point[Double], trunk: String): Point[Double] = axis.movedTo(point, at(placeOf(Line(trunk, axis.at(point)))))

      /** Where an edge meets a box: moving sideways on its line, moving upwards on the box's border. */
      def end(point: Point[Double], node: ElkNode, trunk: String): Point[Double] =
        if axis == Axis.Sideways then moved(point, trunk) else axis.movedTo(point, found(variableOf(node.id)) + axis.at(point) - start(node))

      val sections = courses.map(course => course.edge.id -> course.section.copy(
        startPoint = end(course.section.startPoint, drawing.nodeAt(course.edge.source), course.trunk),
        endPoint = end(course.section.endPoint, drawing.nodeAt(course.edge.target), course.trunk),
        bendPoints = course.section.bendPoints.map(moved(_, course.trunk)))).toMap
      drawing.copy(
        children = drawing.children.map(node => node.bounds.fold(node) { box =>
          val corner = axis.movedTo(box.startPoint, found(variableOf(node.id)))
          node.copy(x = Some(corner.x), y = Some(corner.y))
        }),
        edges = drawing.edges.map(edge => edge.copy(section = sections.get(edge.id).map(section =>
          if axis == Axis.Upwards then straightened(section) else section))))
    }
  }

  /** `section` without the bends whose line goes straight on or back. */
  private def straightened(section: ElkEdgeSection): ElkEdgeSection = {
    def level(a: Point[Double], b: Point[Double], c: Point[Double])(at: Point[Double] => Double) =
      (at(a) - at(b)).abs < tolerance && (at(b) - at(c)).abs < tolerance
    def append(done: Vector[Point[Double]], next: Point[Double]): Vector[Point[Double]] = done match {
      case rest :+ before :+ bend if level(before, bend, next)(_.x) || level(before, bend, next)(_.y) => append(rest :+ before, next)
      case _ => done :+ next
    }
    section.copy(bendPoints = section.points.foldLeft(Vector.empty)(append).drop(1).dropRight(1))
  }
}
