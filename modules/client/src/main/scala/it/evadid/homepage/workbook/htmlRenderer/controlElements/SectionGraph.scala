package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.core.datastructures.graph.{ArrowHead, ArrowType, CompactLayout, ElkEdge, ElkPort, GraphLayout, GraphSpacing, LayeredLayout}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{GraphPane, UiIcon}
import it.evadid.workbook.abstractions.{ElementId, WorkbookLabel}
import it.evadid.workbook.elements.structure.{SectionDependencies, Workbook, WorkbookSection}
import it.evadid.workbook.reports.InteractionProgress

/** The section graph at the page's right edge (docs/lookandfeel/workbook-navigation.md): the sections in the rows of their
  * [[SectionDependencies]], an arrow from each section to those depending on it, dashed where only recommended, green
  * from a finished section. A node shows its section's number and task points, selects its section and names it on
  * hover; the current one is framed. Closed, only a rail button remains; a workbook whose order is linear has neither.
  */
private[controlElements] case class SectionGraph(fullInfo: FullInfo, workbook: Workbook) {

  import SectionGraph.*

  private val dependencies = SectionDependencies(workbook.sections)

  private val hidden: Signal[Boolean] = fullInfo.signals.display.map(_.sectionGraphHidden).distinct

  private def setHidden(value: Boolean): Unit = fullInfo.displayControl.updateDisplay(_.copy(sectionGraphHidden = value))

  private def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** Whether all of a section's required tasks are correct; a section without any never is. */
  private def finished(section: WorkbookSection): Signal[Boolean] =
    Signal.combineSeq(section.requiredTasks.map(SectionMenu.progress(fullInfo, _)))
      .map(progresses => progresses.nonEmpty && progresses.forall(_.correct)).distinct

  private val finishedById: Map[ElementId, Signal[Boolean]] = workbook.sections.map(section => section.sectionId -> finished(section)).toMap

  private def line(edge: SectionDependencies.Edge): GraphPane.Line = GraphPane.Line(
    ElkEdge(s"${edge.from.text}:${edge.to.text}", port(edge.from, edge.required).id, edge.to.text),
    ArrowType.Custom(None, Some(ArrowHead.Filled), dash = !edge.required),
    modifier = svg.cls <-- finishedById(edge.from).map(done => Option.when(done)("section-graph__line--done").toSeq))

  private def node(section: WorkbookSection): Element = {
    val number = workbook.sectionNumbers(section.sectionId)
    val name = fullInfo.signals.textSignal(section.metadata.sectionTitle).map(text => s"$number · $text")
    val current = fullInfo.signals.activeSection.map(_.exists(_.sectionId == section.sectionId)).distinct
    button(
      typ := "button",
      cls := "section-graph__node",
      cls("section-graph__node--current") <-- current,
      cls("section-graph__node--done") <-- finishedById(section.sectionId),
      aria.current <-- current.map(isCurrent => if isCurrent then "step" else "false"),
      aria.label <-- name, title <-- name,
      span(cls := "section-graph__number", number.toString),
      span(cls := "rail-points", section.tasks.map(task =>
        span(cls := "rail-point", cls <-- SectionMenu.progress(fullInfo, task).map(_.cssClass.toSeq)))),
      onClick --> (_ => fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = Some(section))))
    )
  }

  private def panel: Element = navTag(
    cls := "section-graph",
    aria.label <-- label(WorkbookLabel.WorkbookNavigation("SectionGraph")),
    div(cls := "section-graph__head",
      span(text <-- label(WorkbookLabel.WorkbookNavigation("SectionGraph"))),
      button(typ := "button", cls := "section-graph__close", aria.label <-- label(WorkbookLabel.WorkbookNavigation("HideGraph")), title <-- label(WorkbookLabel.WorkbookNavigation("HideGraph")),
        UiIcon.Close.element, onClick --> (_ => setHidden(true)))),
    GraphPane(Val(workbook.sections.map(section =>
      GraphPane.Box(section.sectionId.text, node(section), Seq(true, false).map(port(section.sectionId, _))))),
      Val(dependencies.edges.map(line)), layout, cornerRadius = 10).getDomElement()
  )

  private def showButton: Element = button(
    typ := "button", cls := "workbook-jump-rail__button section-graph__show",
    aria.label <-- label(WorkbookLabel.WorkbookNavigation("ShowGraph")), title <-- label(WorkbookLabel.WorkbookNavigation("ShowGraph")),
    UiIcon.SectionGraph.element,
    onClick --> (_ => setHidden(false))
  )

  /** The panel or, closed, its button; none for a workbook whose order is linear. */
  val element: Option[Element] = Option.unless(dependencies.isLinear)(
    div(cls := "section-graph-edge", child <-- hidden.map(if _ then showButton else panel)))
}

private object SectionGraph {
  private val spacing = GraphSpacing(gap = 18, headRoom = 19, trackGap = 8)

  /** The panel is as wide as its graph, not the other way round. */
  private val layout: GraphLayout = (graph, _) => CompactLayout(LayeredLayout(spacing), spacing).draw(graph, Double.PositiveInfinity)

  /** Where the arrows to the sections requiring this one leave it together, and where those recommending it do. */
  private def port(section: ElementId, required: Boolean): ElkPort = ElkPort(s"${section.text}:${if required then "required" else "recommended"}")
}
