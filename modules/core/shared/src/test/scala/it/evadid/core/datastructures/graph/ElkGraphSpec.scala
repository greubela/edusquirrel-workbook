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

  test("layered drawings keep boxes apart and within the width, and lines from border to border around the other boxes") {
    for maxWidth <- Seq(1000.0, 400.0, 120.0) do {
      val drawing = LayeredLayout(gap = 40, headRoom = 30, trackGap = 12).draw(problem, maxWidth)
      val boxes = drawing.children.flatMap(box => box.bounds.map(box.id -> _)).toMap
      assertEquals(boxes.keySet, problem.children.map(_.id).toSet)
      if maxWidth >= 400 then assert(boxes.values.forall(box => box.startX >= 0 && box.endX <= maxWidth), boxes)
      for case Seq(one, other) <- boxes.values.toSeq.combinations(2) do assert(!overlap(one, other), s"$one $other")

      assertEquals(drawing.edges.filter(_.section.isEmpty).map(_.id), Seq("9"))
      for { edge <- drawing.edges; section <- edge.section } do {
        val (source, target) = (boxes(drawing.nodeAt(edge.source).id), boxes(drawing.nodeAt(edge.target).id))
        assert(Seq(source.startY, source.endY).contains(section.startPoint.y) && source.contains(section.startPoint), edge)
        assert(Seq(target.startY, target.endY).contains(section.endPoint.y) && target.contains(section.endPoint), edge)
        for (from, to) <- section.points.zip(section.points.tail); (id, box) <- boxes do
          assert(!overlap(Bounds.thatContainsAll(Seq(from, to)), box), s"edge ${edge.id} crosses $id at $maxWidth")
      }
      val starts = drawing.edges.flatMap(edge => edge.section.map(edge.source -> _.startPoint)).groupMap(_._1)(_._2)
      assertEquals(starts("Animal:sub").distinct.size, 1)
      assertEquals(starts("Zoo:uses").distinct.size, 1)
    }
  }

  private def overlap(one: Bounds[Double], other: Bounds[Double]): Boolean =
    one.startX < other.endX && other.startX < one.endX && one.startY < other.endY && other.startY < one.endY

  test("problems and drawings survive ELK JSON, which is refused with a reason where it holds what the model has not") {
    val drawing = LayeredLayout(40, 30, 12).draw(problem, 400)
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
