package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.Point

/** Draws each connected part in layers, edges running downwards from one layer to a lower one, and sets the parts side
  * by side in rows. Boxes of a row and lines passing between them keep `gap` apart; lines run `headRoom` straight from
  * a box and into it, and `trackGap` apart where they run sideways between two layers.
  */
final case class LayeredLayout(gap: Double, headRoom: Double, trackGap: Double) extends GraphLayout {

  import LayeredLayout.*

  override def draw(graph: ElkGraph, maxWidth: Double): ElkGraph = {
    val parts = inRows(components(graph).map(component(_, maxWidth)), maxWidth)
    val nodes = parts.flatMap(_.children).map(node => node.id -> node).toMap
    val sections = parts.flatMap(_.edges).flatMap(edge => edge.section.map(edge.id -> _)).toMap
    graph.copy(children = graph.children.map(node => nodes(node.id)), edges = graph.edges.map(edge => edge.copy(section = sections.get(edge.id))))
  }

  /** The drawings side by side, a new row where the next one would pass `maxWidth`. */
  private def inRows(parts: Seq[ElkGraph], maxWidth: Double): Seq[ElkGraph] =
    parts.foldLeft((Seq.empty[ElkGraph], Point(0.0, 0.0), 0.0)) { case ((placed, at, rowHeight), part) =>
      val wraps = at.x > 0 && at.x + part.size.width > maxWidth
      val start = if wraps then Point(0.0, at.y + rowHeight + gap) else at
      (placed :+ part.movedBy(start), Point(start.x + part.size.width + gap, start.y),
        if wraps then part.size.height else rowHeight.max(part.size.height))
    }._1

  /** The drawing of a connected `graph`. */
  private def component(graph: ElkGraph, maxWidth: Double): ElkGraph = {
    val boxes = graph.children.map(node => node.id -> node).toMap
    val rows = fitting(layers(graph.children.map(_.id), graph.edges.map(ends(graph, _))), boxes(_).width, maxWidth)
    val layerOf = rows.zipWithIndex.flatMap((row, index) => row.map(_ -> index)).toMap
    val runs = graph.edges.map { edge =>
      val (source, target) = ends(graph, edge)
      val turned = layerOf(source) > layerOf(target)
      val (start, end, startsAt) = if turned then (target, source, edge.target) else (source, target, edge.source)
      // Edges leaving the same port are one trunk.
      Run(edge, start, end, if startsAt == start then Trunk.Own(edge.id) else Trunk.Shared(startsAt), turned)
    }

    // Each edge as the places it passes: its boxes and, in each layer between them, a lane shared within its trunk.
    val chains: Map[Run, Seq[Place]] = runs.map(run => run ->
      (Place.Box(run.start) +: (layerOf(run.start) + 1 until layerOf(run.end)).map(Place.Lane(run.trunk, _)) :+ Place.Box(run.end))).toMap
    val links = runs.flatMap(run => chains(run).zip(chains(run).tail)).distinct
    val above = links.groupMap(_._2)(_._1)
    val below = links.groupMap(_._1)(_._2)

    def width(place: Place): Double = place match {
      case Place.Box(node) => boxes(node).width
      case _: Place.Lane => 0.0
    }

    val lanes = links.map(_._2).collect { case lane: Place.Lane => lane }.distinct.groupBy(_.layer)
    val order = fewestCrossings(rows.zipWithIndex.map((row, index) => row.map(Place.Box(_)) ++ lanes.getOrElse(index, Nil)), above, below)

    val packed = order.map(row => spread(row, width, row.map(_ => 0.0), maxWidth))
    val centres = (1 to sweeps).foldLeft(packed) { (known, sweep) =>
      val (neighbours, indices) = if sweep % 2 == 1 then (above, order.indices) else (below, order.indices.reverse)
      indices.foldLeft(known) { (current, index) =>
        val at = current.reduce(_ ++ _)
        val row = order(index)
        current.updated(index, spread(row, width, row.map(place =>
          neighbours.get(place).fold(at(place))(near => near.map(at).sum / near.size)), maxWidth))
      }
    }.reduce(_ ++ _)

    // A box's trunks spread over its lower side, its incoming edges over its upper one.
    val leavesAt: Map[Trunk, Double] = runs.groupBy(_.start).values.flatMap { leaving =>
      val trunks = leaving.groupMap(_.trunk)(run => centres(chains(run)(1))).toSeq.sortBy((_, next) => next.sum / next.size).map(_._1)
      trunks.zipWithIndex.map((trunk, index) => trunk -> along(boxes(leaving.head.start), centres, index, trunks.size))
    }.toMap
    val entersAt: Map[Run, Double] = runs.groupBy(_.end).values.flatMap { entering =>
      val sorted = entering.sortBy(run => centres(chains(run).init.last))
      sorted.zipWithIndex.map((run, index) => run -> along(boxes(run.end), centres, index, sorted.size))
    }.toMap

    /** The x of each step of an edge, one per layer it touches. */
    val steps: Map[Run, Seq[Double]] = chains.map((run, chain) =>
      run -> (leavesAt(run.trunk) +: chain.drop(1).dropRight(1).map(centres) :+ entersAt(run)))

    // Below each layer, trunks whose sideways parts would meet run on tracks of their own.
    val tracks: Seq[Map[Trunk, Int]] = rows.indices.map(index => onTracks(runs.flatMap { run =>
      steps(run).zip(steps(run).tail).lift(index - layerOf(run.start)).map(run.trunk -> _)
    }.groupMap(_._1)(_._2).toSeq.map { case (trunk, parts) => Sideways(trunk, parts.head._1, parts.map(_._2)) }.filter(part => part.right > part.left)))
    val heights = rows.map(_.map(boxes(_).height).max)
    val spaces = tracks.map(used => 2 * headRoom + used.values.maxOption.getOrElse(0) * trackGap)
    val tops = heights.zip(spaces).scanLeft(0.0) { case (y, (height, space)) => y + height + space }

    val courses = runs.map { run =>
      val xs = steps(run)
      val first = layerOf(run.start)
      val bends = xs.zip(xs.tail).zipWithIndex.filter { case ((from, to), _) => from != to }.flatMap { case ((from, to), step) =>
        val y = tops(first + step) + heights(first + step) + headRoom + tracks(first + step)(run.trunk) * trackGap
        Seq(Point(from, y), Point(to, y))
      }
      val start = Point(xs.head, tops(first) + boxes(run.start).height)
      val end = Point(xs.last, tops(layerOf(run.end)))
      val id = s"${run.edge.id}:section"
      run.edge.copy(section = Some(if run.turned then ElkEdgeSection(id, end, start, bends.reverse) else ElkEdgeSection(id, start, end, bends)))
    }
    val drawing = graph.copy(edges = courses, children = graph.children.map(node =>
      node.copy(x = Some(centres(Place.Box(node.id)) - node.width / 2), y = Some(tops(layerOf(node.id))))))
    drawing.movedBy(Point(-(drawing.children.flatMap(_.x) ++ courses.flatMap(_.section).flatMap(_.points).map(_.x)).min, 0.0))
  }

  /** The track of each of `parts`, counted downwards, in the order with the fewest lines crossing them. */
  private def onTracks(parts: Seq[Sideways]): Map[Trunk, Int] = {
    def meets(x: Double, part: Sideways) = x > part.left - trackGap && x < part.right + trackGap
    def assigned(order: Seq[Sideways]) = order.foldLeft(Map.empty[Trunk, Int]) { (taken, part) =>
      val blocked = order.filter(other => taken.contains(other.trunk) && other.left - trackGap < part.right && part.left < other.right + trackGap)
        .map(other => taken(other.trunk)).toSet
      taken.updated(part.trunk, (0 to blocked.size).filterNot(blocked).min)
    }
    def crossed(track: Map[Trunk, Int]) = parts.map(part => parts.map { other =>
      if track(other.trunk) < track(part.trunk) then Seq(part.from).count(meets(_, other))
      else if track(other.trunk) > track(part.trunk) then part.to.count(meets(_, other))
      else 0
    }.sum).sum
    Seq(parts.sortBy(_.left), parts.sortBy(-_.left), parts.sortBy(_.right), parts.sortBy(-_.right)).map(assigned).minBy(crossed)
  }

  /** The x of the `index`-th of `count` points spread over a side of `node`. */
  private def along(node: ElkNode, centres: Map[Place, Double], index: Int, count: Int): Double =
    centres(Place.Box(node.id)) - node.width / 2 + node.width * (index + 1) / (count + 1)

  /** The layers, those wider than `maxWidth` broken into several. */
  private def fitting(rows: Seq[Seq[String]], width: String => Double, maxWidth: Double): Seq[Seq[String]] =
    rows.flatMap(_.foldLeft(Seq(Seq.empty[String])) { (broken, node) =>
      val longer = broken.last :+ node
      if broken.last.isEmpty || longer.map(width(_) + gap).sum - gap <= maxWidth then broken.init :+ longer else broken :+ Seq(node)
    })

  /** The centres of a row's places closest to the `wanted` ones that keep their order, their distance and the width. */
  private def spread[P](row: Seq[P], width: P => Double, wanted: Seq[Double], maxWidth: Double): Map[P, Double] = {
    val offsets = row.zip(row.drop(1)).scanLeft(0.0) { case (x, (left, right)) => x + (width(left) + width(right)) / 2 + gap }
    // Places that would overlap form a group around the mean of what they want (pool adjacent violators).
    val groups = wanted.zip(offsets).map(_ - _).foldLeft(List.empty[(Double, Int)])((known, value) => pool((value, 1) :: known))
    val starts = groups.reverse.flatMap((value, count) => Seq.fill(count)(value))
    val low = row.headOption.fold(0.0)(width(_) / 2)
    val high = low.max(maxWidth - offsets.last - row.lastOption.fold(0.0)(width(_) / 2))
    row.zip(starts.zip(offsets).map((value, offset) => value.max(low).min(high) + offset)).toMap
  }

  @annotation.tailrec
  private def pool(groups: List[(Double, Int)]): List[(Double, Int)] = groups match {
    case (last, n) :: (before, m) :: rest if before > last => pool(((before * m + last * n) / (m + n), m + n) :: rest)
    case _ => groups
  }
}

object LayeredLayout {
  /** How often the order and the places of the layers are improved, downwards and upwards by turns. */
  private val sweeps = 6

  /** The first part of an edge: shared by the edges of a port, or the edge's own. */
  private enum Trunk {
    case Shared(port: String)
    case Own(edge: String)
  }

  /** An edge as it is drawn downwards, `turned` if against its direction. */
  private final case class Run(edge: ElkEdge, start: String, end: String, trunk: Trunk, turned: Boolean)

  /** Where a trunk runs sideways between two layers: coming down at `from` and going on down at each of `to`. */
  private final case class Sideways(trunk: Trunk, from: Double, to: Seq[Double]) {
    val left: Double = to.min.min(from)
    val right: Double = to.max.max(from)
  }

  /** What takes a place in a layer: a box, or a trunk passing it. */
  private enum Place {
    case Box(node: String)
    case Lane(trunk: Trunk, layer: Int)
  }

  /** The nodes an edge connects. */
  private def ends(graph: ElkGraph, edge: ElkEdge): (String, String) = graph.nodeAt(edge.source).id -> graph.nodeAt(edge.target).id

  /** The connected parts, in the order of their first nodes, without edges from a node to itself. */
  private def components(graph: ElkGraph): Seq[ElkGraph] = {
    val groups = graph.edges.map(ends(graph, _)).foldLeft(graph.children.map(node => node.id -> node.id).toMap) { case (group, (source, target)) =>
      group.view.mapValues(found => if found == group(target) then group(source) else found).toMap
    }
    val nodes = graph.children.groupBy(node => groups(node.id))
    val edges = graph.edges.filter(edge => { val (source, target) = ends(graph, edge); source != target }).groupBy(edge => groups(ends(graph, edge)._1))
    graph.children.map(node => groups(node.id)).distinct.map(group => graph.copy(children = nodes(group), edges = edges.getOrElse(group, Nil)))
  }

  /** The nodes in layers: each one below the lowest of those with an edge to it, the first layer those without any,
    * within a layer in the given order. An edge that would close a cycle with those before it counts the other way round.
    */
  def layers[N](nodes: Seq[N], edges: Seq[(N, N)]): Seq[Seq[N]] = {
    val down = edges.filter(_ != _).distinct.foldLeft(Map.empty[N, Set[N]]) { case (next, (source, target)) =>
      @annotation.tailrec
      def reaches(from: Set[N], seen: Set[N]): Boolean =
        from(source) || (from.nonEmpty && { val further = from.flatMap(next.getOrElse(_, Set.empty)) -- seen; reaches(further, seen ++ further) })
      val (start, end) = if reaches(Set(target), Set(target)) then (target, source) else (source, target)
      next.updated(start, next.getOrElse(start, Set.empty) + end)
    }
    @annotation.tailrec
    def place(placed: Seq[Seq[N]], rest: Seq[N]): Seq[Seq[N]] = {
      val waiting = rest.flatMap(down.getOrElse(_, Set.empty)).toSet
      val (later, ready) = rest.partition(waiting)
      if rest.isEmpty then placed else place(placed :+ ready, later)
    }
    place(Nil, nodes)
  }

  private def fewestCrossings[P](start: Seq[Seq[P]], above: Map[P, Seq[P]], below: Map[P, Seq[P]]): Seq[Seq[P]] =
    (1 to sweeps).scanLeft(start) { (rows, sweep) =>
      val (neighbours, indices) = if sweep % 2 == 1 then (above, rows.indices) else (below, rows.indices.reverse)
      indices.foldLeft(rows) { (current, index) =>
        val at = current.flatMap(_.zipWithIndex).toMap
        current.updated(index, current(index).sortBy(place => neighbours.get(place).fold(at(place).toDouble)(near => near.map(at(_)).sum.toDouble / near.size)))
      }
    }.minBy(crossings(_, below))

  private def crossings[P](rows: Seq[Seq[P]], below: Map[P, Seq[P]]): Int = rows.zip(rows.drop(1)).map { (upper, lower) =>
    val at = lower.zipWithIndex.toMap
    val ends = upper.map(place => below.getOrElse(place, Nil).map(at))
    ends.indices.map(index => ends(index).map(end => ends.drop(index + 1).map(_.count(_ < end)).sum).sum).sum
  }.sum
}
