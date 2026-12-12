package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.svg.TurtleDrawingComparison.{Segment, distance, pointToSegment}

/** Canonical pieces of straight segments: the one place where drawings are split for comparison.
  *
  * All segments of the compared drawings form one arrangement. Points closer than `tolerance` are one point, and each
  * segment is split at every arrangement point on it: the endpoints of other segments (shared endpoints, T-junctions
  * and the ends of collinear overlaps) and proper crossings. Pieces therefore either coincide or meet in at most one
  * point, and drawings that cover the same lines consist of the same pieces, however their strokes are split at
  * crossings or collinear joins. Example: `A–B` crossed by `C–D` at `X` and `A–X, X–B, C–D` both become
  * `A–X, X–B, C–X, X–D`.
  */
object SegmentArrangement {
  /** A piece between two arrangement points, in the direction of its segment. */
  final case class Piece(from: Int, to: Int) {
    /** The same line drawn in either direction has one key. */
    def key: (Int, Int) = (math.min(from, to), math.max(from, to))
  }

  /** `pieces(i)` lists the pieces of segment `i` from its start to its end; a segment within the tolerance of one
    * point has none.
    */
  final case class Arrangement(points: IndexedSeq[Point[Double]], pieces: IndexedSeq[Seq[Piece]])

  /** Grid cell size when the tolerance is zero; only coinciding points are then one point. */
  private val MinCell = 1e-9
  /** Sine of the angle below which two segments are parallel; their overlaps are found through their endpoints. */
  private val ParallelSine = 1e-12

  def apply(segments: IndexedSeq[Segment], tolerance: Double): Arrangement = {
    require(tolerance.isFinite && tolerance >= 0, "Segment tolerance must be finite and nonnegative")
    val (withEndpoints, ends) = segments.foldLeft((Registry(tolerance), Vector.empty[(Int, Int)])) {
      case ((registry, ends), segment) =>
        val (withFrom, from) = registry.snap(segment.from)
        val (withTo, to) = withFrom.snap(segment.to)
        (withTo, ends :+ (from, to))
    }
    val lines = ends.map((from, to) => Segment(withEndpoints.points(from), withEndpoints.points(to)))
    val drawn = ends.indices.filter(index => ends(index)._1 != ends(index)._2)
      .sortBy(index => math.min(lines(index).from.x, lines(index).to.x)).toVector
    def maxX(index: Int) = math.max(lines(index).from.x, lines(index).to.x)
    def minY(index: Int) = math.min(lines(index).from.y, lines(index).to.y)
    def maxY(index: Int) = math.max(lines(index).from.y, lines(index).to.y)
    // Sweep along x: only segments whose tolerance-widened bounding boxes overlap can meet.
    val pairs = drawn.indices.iterator.flatMap { position =>
      val a = drawn(position)
      Iterator.range(position + 1, drawn.size).map(drawn)
        .takeWhile(b => math.min(lines(b).from.x, lines(b).to.x) <= maxX(a) + tolerance)
        .filter(b => minY(b) <= maxY(a) + tolerance && minY(a) <= maxY(b) + tolerance)
        .map(b => (a, b))
    }
    val (registry, splits) = pairs.foldLeft((withEndpoints, Map.empty[Int, List[Int]])) {
      case ((registry, splits), (a, b)) =>
        val touching = for {
          (on, other) <- List((a, b), (b, a))
          end <- List(ends(other)._1, ends(other)._2)
          if pointToSegment(registry.points(end), lines(on)) <= tolerance
        } yield (on, end)
        val (crossed, crossings) = crossing(lines(a), lines(b)).fold((registry, Nil)) { point =>
          val (snapped, index) = registry.snap(point)
          (snapped, List((a, index), (b, index)))
        }
        (crossed, (touching ++ crossings).foldLeft(splits) { case (splits, (segment, point)) =>
          splits.updatedWith(segment)(points => Some(point :: points.getOrElse(Nil)))
        })
    }
    val pieces = ends.indices.map { index =>
      val (from, to) = ends(index)
      if from == to then Nil
      else {
        val line = lines(index)
        val inner = splits.getOrElse(index, Nil).distinct.filterNot(point => point == from || point == to)
          .sortBy(point => parameter(registry.points(point), line))
        val path = from +: inner :+ to
        path.zip(path.tail).map((start, end) => Piece(start, end))
      }
    }
    Arrangement(registry.points, pieces)
  }

  /** The point where two non-parallel segments cross, ends included. */
  private def crossing(s: Segment, t: Segment): Option[Point[Double]] = {
    val d1 = s.to - s.from
    val d2 = t.to - t.from
    val denominator = cross(d1, d2)
    if math.abs(denominator) <= ParallelSine * s.length * t.length then None
    else {
      val w = t.from - s.from
      val u = cross(w, d2) / denominator
      val v = cross(w, d1) / denominator
      Option.when(u >= 0 && u <= 1 && v >= 0 && v <= 1)(Point(s.from.x + u * d1.x, s.from.y + u * d1.y))
    }
  }

  private def cross(a: Point[Double], b: Point[Double]): Double = a.x * b.y - a.y * b.x

  /** Position of the projection of `point` along `segment`, 0 at its start and 1 at its end. */
  private def parameter(point: Point[Double], segment: Segment): Double = {
    val d = segment.to - segment.from
    val offset = point - segment.from
    (offset.x * d.x + offset.y * d.y) / (d.x * d.x + d.y * d.y)
  }

  /** The arrangement's points; a point within the tolerance of an earlier one is that point. A grid of cells at
    * least the tolerance wide finds the candidates in the neighbouring cells.
    */
  private final case class Registry(tolerance: Double, points: Vector[Point[Double]] = Vector.empty,
                                    cells: Map[(Long, Long), List[Int]] = Map.empty) {
    private val size = math.max(tolerance, MinCell)
    private def cell(point: Point[Double]): (Long, Long) =
      (math.floor(point.x / size).toLong, math.floor(point.y / size).toLong)

    def snap(point: Point[Double]): (Registry, Int) = {
      val (x, y) = cell(point)
      val near = for {
        dx <- -1L to 1L
        dy <- -1L to 1L
        index <- cells.getOrElse((x + dx, y + dy), Nil)
        if distance(points(index), point) <= tolerance
      } yield index
      near.minOption match {
        case Some(index) => (this, index)
        case None =>
          val index = points.size
          (copy(points = points :+ point, cells = cells.updatedWith((x, y))(indices => Some(index :: indices.getOrElse(Nil)))), index)
      }
    }
  }
}
