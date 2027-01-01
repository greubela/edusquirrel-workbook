package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.graph.{ArrowHead, ArrowType, ElkEdge, ElkPort, GraphLayout}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.GraphPane
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.structure.{SectionDependencies, Workbook, WorkbookSection}

/** The workbook's sections, each drawn by `box`, with an arrow from each to those depending on it, dashed where
  * only recommended, green from a finished section: the drawing of [[SectionGraph]] and [[SectionPath]].
  */
private[controlElements] case class SectionGraphPane(fullInfo: FullInfo, workbook: Workbook, layout: GraphLayout, cornerRadius: Double,
    headSize: Double)(box: WorkbookSection => Element) extends HtmlAppElement {

  /** Where the arrows to the sections requiring this one leave it together, and where those recommending it do. */
  private def port(section: ElementId, required: Boolean): ElkPort = ElkPort(s"${section.text}:${if required then "required" else "recommended"}")

  private def line(edge: SectionDependencies.Edge): GraphPane.Line = GraphPane.Line(
    ElkEdge(s"${edge.from.text}:${edge.to.text}", port(edge.from, edge.required).id, edge.to.text),
    ArrowType.Custom(None, Some(ArrowHead.Filled), dash = !edge.required),
    modifier = workbook.sections.find(_.sectionId == edge.from).map(section =>
      svg.cls <-- SectionMenu.finished(fullInfo, section).map(done => Option.when(done)("section-line--done").toSeq)))

  override def getDomElement(): Element = GraphPane(
    Val(workbook.sections.map(section =>
      GraphPane.Box(section.sectionId.text, box(section), Seq(true, false).map(port(section.sectionId, _))))),
    Val(SectionDependencies(workbook.sections).edges.map(line)), layout, cornerRadius, headSize).getDomElement()
}
