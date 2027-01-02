package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Dimension
import it.evadid.core.datastructures.graph.{ArrowType, ElkEdge, ElkEdgeSection, ElkGraph, ElkNode, ElkPort, GraphLayout}
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom

/** Boxes of any content, as large as it makes them, placed by `layout` with arrows between them, each bend rounded by
  * `cornerRadius`, each head `headSize` long and wide. It lays out anew only when a box changes size, the boxes or lines change or the pane gets another
  * width, and is as high as the drawing; `--graph-width` is the drawing's width, for a container to take.
  * A line whose ends are not both among the boxes is left out.
  */
final case class GraphPane(boxes: Signal[Seq[GraphPane.Box]], lines: Signal[Seq[GraphPane.Line]], layout: GraphLayout,
    cornerRadius: Double = 0, headSize: Double = 12) extends HtmlAppElement {

  import GraphPane.*

  private val measured = Var(Measured(0, Map.empty))

  private val drawing: Signal[ElkGraph] = boxes.combineWith(lines, measured.signal).map { (shown, arrows, sizes) =>
    val nodes = shown.flatMap(box => sizes.boxes.get(box.id).map(size => ElkNode(box.id, size.width, size.height, box.ports)))
    val graph = ElkGraph("graph", nodes, Nil)
    graph.copy(edges = arrows.map(_.edge).filter(edge => graph.nodeAt.contains(edge.source) && graph.nodeAt.contains(edge.target))) -> sizes.width
  }.distinct.map(layout.draw(_, _))

  /** Takes the sizes of all boxes of `pane` at once, so that they lay out once; those of a hidden pane stay as they were. */
  private def measure(pane: dom.Element): Unit = if pane.getClientRects().length > 0 then {
    val sizes = (0 until pane.children.length).map(pane.children(_)).flatMap { element =>
      val bounds = element.getBoundingClientRect()
      Option(element.getAttribute(boxId)).map(_ -> Dimension(bounds.width, bounds.height))
    }
    measured.update(known => { val now = Measured(ElementSize.contentWidth(pane), sizes.toMap); if now == known then known else now })
  }

  /** Measures the pane whenever this child of it changes size. */
  private def measuring: Modifier[Element] = onMountCallback { context =>
    ElementSize.observe(context.owner, context.thisNode.ref)(() => context.thisNode.ref.parentNode match {
      case pane: dom.Element => measure(pane)
      case _ => ()
    })
  }

  private def place(box: Box): Element = div(cls := "graph-pane__box", dataAttr(boxId.stripPrefix("data-")) := box.id, measuring,
    styleAttr <-- drawing.map(_.nodeAt.get(box.id).flatMap(_.bounds)
      .fold("visibility: hidden")(bounds => s"left: ${bounds.startX}px; top: ${bounds.startY}px")).distinct,
    box.element)

  private def draw(line: Line, section: ElkEdgeSection): SvgElement = {
    val end = section.endPoint
    val above = section.points.init.last.y < end.y
    svg.g(svg.cls := "graph-line", line.modifier,
      svg.path(svg.cls := "graph-line__course", svg.cls("graph-line__course--dashed") := line.arrow.dashed, svg.d := line.arrow.line(section, cornerRadius, headSize)),
      line.arrow.heads(section, headSize).map((head, path) => svg.path(svg.cls := s"graph-line__head graph-line__head--${head.toString.toLowerCase}", svg.d := path)),
      line.label.map(text => svg.text(svg.x := (end.x + labelOffset).toString, svg.y := (end.y + (if above then -labelOffset else labelOffset)).toString, text)))
  }

  override def getDomElement(): Element = div(cls := "graph-pane",
    styleAttr <-- drawing.map(_.size).distinct.map(size => s"height: ${size.height}px; --graph-width: ${size.width}px"),
    // As wide as the pane, its lines overflowing, it tells the pane's width without the drawing changing its size.
    svg.svg(svg.cls := "graph-pane__lines", measuring, children <-- lines.combineWith(drawing).map { (arrows, drawn) =>
      val sections = drawn.edges.flatMap(edge => edge.section.map(edge.id -> _)).toMap
      arrows.flatMap(line => sections.get(line.edge.id).map(draw(line, _)))
    }),
    children <-- boxes.split(_.element)((_, box, _) => place(box)))
}

object GraphPane {
  /** A box with an id of its own among the boxes, whose lines start at it or at one of its `ports`. */
  final case class Box(id: String, element: Element, ports: Seq[ElkPort] = Nil)

  /** An `edge` between boxes and how it looks: its arrow, in the current text colour, a `label` beside its end and what `modifier` adds. */
  final case class Line(edge: ElkEdge, arrow: ArrowType, label: Option[String] = None, modifier: Modifier[SvgElement] = emptyMod)

  private final case class Measured(width: Double, boxes: Map[String, Dimension[Double]])

  private val boxId = "data-box"

  /** How far a label is from its line's end, clear of the head. */
  private val labelOffset = 9.0
}
