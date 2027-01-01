package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.util.io.JsonText
import upickle.default.{ReadWriter, macroRW, readwriter}

import scala.util.Try

/** A graph to be drawn and, with its places filled in, the drawing. Names, units and JSON are those of the ELK JSON
  * format, of which this is the part without nested graphs, labels, layout options and edges of several ends. Nodes,
  * ports and edges have ids of their own each.
  */
final case class ElkGraph(id: String, children: Seq[ElkNode], edges: Seq[ElkEdge]) {
  /** The node an edge's end names, itself or by one of its ports. */
  lazy val nodeAt: Map[String, ElkNode] = children.flatMap(node => (node.id +: node.ports.map(_.id)).map(_ -> node)).toMap

  /** How far the placed nodes and edges reach from the origin. */
  lazy val size: Dimension[Double] = Bounds.thatContainsAll(Point(0.0, 0.0) +:
    (children.flatMap(_.bounds).flatMap(_.cornerPoints) ++ edges.flatMap(_.section).flatMap(_.points))).dimension

  /** The drawing with all its places moved by `offset`. */
  def movedBy(offset: Point[Double]): ElkGraph = copy(
    children = children.map(node => node.copy(x = node.x.map(_ + offset.x), y = node.y.map(_ + offset.y))),
    edges = edges.map(edge => edge.copy(section = edge.section.map(_.through(_ + offset)))))
}

/** A box of known size; `x` and `y`, its upper left corner, are there once it is placed. */
final case class ElkNode(id: String, width: Double, height: Double, ports: Seq[ElkPort] = Nil,
    x: Option[Double] = None, y: Option[Double] = None) derives ReadWriter {
  def bounds: Option[Bounds[Double]] = for {left <- x; top <- y} yield Bounds(Point(left, top), Dimension(width, height))
}

/** A point of a node's border where edges meet: edges starting at the same port share their first part. */
final case class ElkPort(id: String) derives ReadWriter

/** An edge from a node or port to another, by their ids, and its course once it is drawn. */
final case class ElkEdge(id: String, source: String, target: String, section: Option[ElkEdgeSection] = None)

/** The course of an edge from its source's border to its target's, straight between its bend points. */
final case class ElkEdgeSection(id: String, startPoint: Point[Double], endPoint: Point[Double], bendPoints: Seq[Point[Double]] = Nil) {
  def points: Seq[Point[Double]] = startPoint +: bendPoints :+ endPoint

  /** This course with each of its points changed by `change`. */
  def through(change: Point[Double] => Point[Double]): ElkEdgeSection =
    copy(startPoint = change(startPoint), endPoint = change(endPoint), bendPoints = bendPoints.map(change))
}

object ElkEdgeSection {
  /** ELK's points are objects of numbers, `Point`'s own codec writes texts. */
  private given ReadWriter[Point[Double]] =
    readwriter[Map[String, Double]].bimap(point => Map("x" -> point.x, "y" -> point.y), json => Point(json("x"), json("y")))

  given ReadWriter[ElkEdgeSection] = macroRW
}

object ElkGraph {
  private final case class EdgeJson(id: String, sources: Seq[String], targets: Seq[String], sections: Seq[ElkEdgeSection] = Nil) derives ReadWriter

  /** ELK writes the ends and the course as lists. Private, as only [[read]] has checked that they hold one each. */
  private given ReadWriter[ElkEdge] = summon[ReadWriter[EdgeJson]].bimap(
    edge => EdgeJson(edge.id, Seq(edge.source), Seq(edge.target), edge.section.toSeq),
    json => ElkEdge(json.id, json.sources.head, json.targets.head, json.sections.headOption))
  private given ReadWriter[ElkGraph] = macroRW

  def write(graph: ElkGraph): String = JsonText.write(graph)

  /** The graph `text` holds, or why it is none of ours: malformed, or using what the model has not. */
  def read(text: String): Either[String, ElkGraph] = for {
    json <- Try(JsonText.parse(text)).toEither.left.map(_ => "the text is no JSON")
    _ <- problems(json, "graph", Part.Graph).headOption.toLeft(())
    graph <- Try(JsonText.read[ElkGraph](json)).toEither.left.map(_.getMessage)
    _ <- graph.edges.flatMap(edge => Seq(edge.source, edge.target).filterNot(graph.nodeAt.contains)
      .map(end => s"edge ${edge.id} ends at unknown $end")).headOption.toLeft(())
  } yield graph

  /** The parts of the format: the lists and values we read of each, `required` ones among them, and what other writers
    * add that says nothing new.
    */
  private enum Part(val required: Set[String], val lists: Map[String, Part] = Map.empty, val optional: Set[String] = Set.empty,
      val redundant: Set[String] = Set.empty) {
    case Section extends Part(Set("id", "startPoint", "endPoint"), optional = Set("bendPoints"), redundant = Set("incomingShape", "outgoingShape"))
    case Port extends Part(Set("id"), redundant = Set("x", "y", "width", "height"))
    case Node extends Part(Set("id", "width", "height"), Map("ports" -> Port), Set("x", "y"), Set("$H"))
    case Edge extends Part(Set("id", "sources", "targets"), Map("sections" -> Section), redundant = Set("junctionPoints", "container"))
    case Graph extends Part(Set("id", "children", "edges"), Map("children" -> Node, "edges" -> Edge), redundant = Set("$H", "x", "y", "width", "height"))
  }

  /** Why `json` at `place` is not a `part` we support. */
  private def problems(json: ujson.Value, place: String, part: Part): Seq[String] = {
    val fields = json.objOpt.toSeq.flatMap(_.toSeq)
    val missing = (part.required -- fields.map(_._1)).toSeq.sorted.map(key => s"$place: $key is missing")
    missing ++ fields.flatMap { (key, value) =>
      val items = value.arrOpt.toSeq.flatten
      if Set("sources", "targets")(key) && items.size != 1 then Seq(s"$place: $key has ${items.size} ends, one is supported")
      else if key == "sections" && items.size > 1 then Seq(s"$place: an edge of ${items.size} sections is not supported")
      else part.lists.get(key) match {
        case Some(list) => items.zipWithIndex.flatMap((item, index) => problems(item, s"$place.$key[$index]", list))
        case None => Option.unless((part.required ++ part.optional ++ part.redundant)(key))(s"$place: $key is not supported")
      }
    }
  }
}
