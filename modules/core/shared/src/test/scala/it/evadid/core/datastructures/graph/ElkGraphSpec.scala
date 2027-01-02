package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import munit.FunSuite

class ElkGraphSpec extends FunSuite {
  private def node(id: String, height: Double, ports: String*) = ElkNode(id, 120, height, ports.map(ElkPort(_)))

  /** Two connected parts and a single node; shared ports, an edge past a layer, a cycle and an edge to its own node. */
  private val problem = ElkGraph("zoo",
    Seq(node("Zoo", 90, "Zoo:uses"), node("Animal", 110, "Animal:sub"), node("Dog", 60, "Dog:sub"), node("Cat", 60), node("Puppy", 70),
      node("Food", 50), node("Ticket", 40), node("Guest", 80), node("Main", 30)),
    Seq(ElkEdge("1", "Zoo:uses", "Animal"), ElkEdge("2", "Animal:sub", "Dog"), ElkEdge("3", "Animal:sub", "Cat"), ElkEdge("4", "Dog:sub", "Puppy"),
      ElkEdge("5", "Zoo:uses", "Food"), ElkEdge("6", "Zoo", "Puppy"), ElkEdge("7", "Puppy", "Animal"), ElkEdge("8", "Guest", "Ticket"), ElkEdge("9", "Dog", "Dog")))

  private val spacing = GraphSpacing(gap = 40, headRoom = 30, trackGap = 12)
  private val layered = LayeredLayout(spacing)
  private val compact = CompactLayout(layered, spacing)

  test("drawings keep boxes apart and within the width, and lines from border to border around the other boxes") {
    for { layout <- Seq(layered, compact); maxWidth <- Seq(1000.0, 400.0, 120.0) } do {
      val drawing = layout.draw(problem, maxWidth)
      val boxes = drawing.children.flatMap(box => box.bounds.map(box.id -> _)).toMap
      assertEquals(boxes.keySet, problem.children.map(_.id).toSet)
      if maxWidth >= 400 then assert(boxes.values.forall(box => box.startX >= 0 && box.endX <= maxWidth), boxes)
      for case Seq(one, other) <- boxes.values.toSeq.combinations(2) do assert(!overlap(one, other), s"$one $other")

      assertEquals(drawing.edges.filter(_.section.isEmpty).map(_.id), Seq("9"))
      for { edge <- drawing.edges; section <- edge.section } do {
        val (source, target) = (boxes(drawing.nodeAt(edge.source).id), boxes(drawing.nodeAt(edge.target).id))
        for (box, end) <- Seq(source -> section.startPoint, target -> section.endPoint) do assert(
          Seq(box.startY, box.endY).exists(border => (border - end.y).abs < 0.01) && end.x > box.startX && end.x < box.endX, edge)
        for (from, to) <- section.points.zip(section.points.tail); (id, box) <- boxes do
          assert(!overlap(Bounds.thatContainsAll(Seq(from, to)), box), s"edge ${edge.id} crosses $id at $maxWidth")
      }
      val starts = drawing.edges.flatMap(edge => edge.section.map(edge.source -> _.startPoint)).groupMap(_._1)(_._2)
      for port <- Seq("Animal:sub", "Zoo:uses") do assertEquals(starts(port).distinct.size, 1)
    }
  }

  private def overlap(one: Bounds[Double], other: Bounds[Double]): Boolean =
    one.startX < other.endX - 0.01 && other.startX < one.endX - 0.01 && one.startY < other.endY - 0.01 && other.startY < one.endY - 0.01

  test("a compacted drawing is no larger, and boxes below one line stay at one height") {
    for maxWidth <- Seq(1000.0, 400.0) do {
      val (before, after) = (layered.draw(problem, maxWidth), compact.draw(problem, maxWidth))
      assert(after.size.width <= before.size.width + 0.01 && after.size.height <= before.size.height + 0.01 &&
        after.size.area < before.size.area, s"${before.size} ${after.size}")
      assertEquals(Seq("Dog", "Cat").map(after.nodeAt(_).y).distinct.size, Seq("Dog", "Cat").map(before.nodeAt(_).y).distinct.size)
    }
  }

  test("a compacted line keeps half a gap from the boxes it passes") {
    val edges = Seq(0 -> 1, 0 -> 2, 1 -> 3, 2 -> 3, 1 -> 5, 2 -> 4, 3 -> 5, 4 -> 6, 5 -> 6, 6 -> 7, 6 -> 8, 7 -> 9, 8 -> 9, 9 -> 10, 8 -> 10, 10 -> 11, 10 -> 12)
    val sections = ElkGraph("graph", (0 to 12).map(node => ElkNode(s"$node", 24, 56, Seq(ElkPort(s"$node:both")))),
      edges.map((from, to) => ElkEdge(s"$from-$to", if Set(0, 6)(from) then s"$from:both" else s"$from", s"$to")))
    val flat = GraphSpacing(gap = 42, headRoom = 12, trackGap = 6)
    val drawing = CompactLayout(LayeredLayout(flat), flat).draw(sections, 1000)
    for { edge <- drawing.edges; (from, to) <- edge.section.toSeq.flatMap(section => section.points.zip(section.points.tail)) if from.x == to.x
          box <- drawing.children if box != drawing.nodeAt(edge.source) && box.id != edge.target; bounds <- box.bounds } do {
      val room = flat.gap / 2 - 0.1
      val beside = Bounds(Point(bounds.startX - room, bounds.startY), Dimension(bounds.dimension.width + 2 * room, bounds.dimension.height))
      assert(!overlap(Bounds.thatContainsAll(Seq(from, to)), beside), s"${edge.id} passes ${box.id}")
    }
  }

  test("a rightward drawing leads lines from a box's right side to the left side of a box further right") {
    val drawing = RightwardLayout(compact).draw(problem.copy(edges = problem.edges.take(6)), 100)
    for { edge <- drawing.edges; section <- edge.section; source <- drawing.nodeAt(edge.source).bounds; target <- drawing.nodeAt(edge.target).bounds } do {
      assertEqualsDouble(section.startPoint.x, source.endX, 0.01)
      assertEqualsDouble(section.endPoint.x, target.startX, 0.01)
      assert(source.endX < target.startX, edge)
    }
  }

  test("a linear program is solved, from an invalid start too, and has no solution where its bounds contradict or leave no greatest") {
    import LinearProgram.Bound
    // At most 4 in sum, the second at least 1 and at most 3, twice the second worth more than the first.
    val bounds = Seq(Bound(Map(0 -> 1, 1 -> 1), 4), Bound(Map(1 -> -1), -1), Bound(Map(1 -> 1), 3))
    assertEquals(LinearProgram(2, bounds, Map(0 -> 1, 1 -> 2)).solution.map(_.map(_.round)), Some(Vector(1L, 3L)))
    assertEquals(LinearProgram(2, bounds, Map(0 -> 2, 1 -> 1)).solution.map(_.map(_.round)), Some(Vector(3L, 1L)))
    assertEquals(LinearProgram(2, bounds :+ Bound(Map(1 -> -1), -5), Map(0 -> 1)).solution, None)
    assertEquals(LinearProgram(1, Seq(Bound(Map(0 -> -1), -1)), Map(0 -> 1)).solution, None)
  }

  test("problems and drawings survive ELK JSON, which is refused with a reason where it holds what the model has not") {
    val drawing = layered.draw(problem, 400)
    for graph <- Seq(problem, drawing) do assertEquals(ElkGraph.read(ElkGraph.write(graph)), Right(graph))

    // As elkjs answers, with what it adds.
    assertEquals(ElkGraph.read(
      """{"id":"g","x":0,"y":0,"width":90,"height":150,"$H":1,"children":[{"id":"a","width":20,"height":20,"x":12,"y":12,"$H":2,"ports":[{"id":"p","x":10,"y":20,"width":0,"height":0}]},
        |{"id":"b","width":20,"height":20,"x":12,"y":52}],"edges":[{"id":"e","sources":["p"],"targets":["b"],"container":"g",
        |"sections":[{"id":"s","startPoint":{"x":22,"y":32},"endPoint":{"x":22,"y":52},"incomingShape":"p","outgoingShape":"b"}]}]}""".stripMargin),
      Right(ElkGraph("g", Seq(ElkNode("a", 20, 20, Seq(ElkPort("p")), Some(12), Some(12)), ElkNode("b", 20, 20, Nil, Some(12), Some(52))),
        Seq(ElkEdge("e", "p", "b", Some(ElkEdgeSection("s", Point(22.0, 32.0), Point(22.0, 52.0))))))))

    val small = ElkGraph.write(ElkGraph("g", Seq(ElkNode("a", 20, 30), ElkNode("b", 20, 30)), Seq(ElkEdge("e", "a", "b"))))
    for (part, instead, reason) <- Seq(
        ("\"targets\":[\"b\"]", "\"targets\":[\"a\",\"b\"]", "graph.edges[0]: targets has 2 ends, one is supported"),
        ("\"targets\":[\"b\"]", "\"targets\":[\"c\"]", "edge e ends at unknown c"),
        ("\"id\":\"b\",", "\"id\":\"b\",\"labels\":[],", "graph.children[1]: labels is not supported"),
        ("\"id\":\"b\",", "", "graph.children[1]: id is missing"),
        ("{", "", "the text is no JSON")) do {
      assert(small.contains(part), small)
      assertEquals(ElkGraph.read(small.replace(part, instead)), Left(reason))
    }
  }
}
