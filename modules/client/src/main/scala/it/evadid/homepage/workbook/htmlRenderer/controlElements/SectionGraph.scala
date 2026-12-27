package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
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

  /** Each section's place: its column and row. */
  private val places: Map[ElementId, (Int, Int)] = dependencies.rows.zipWithIndex.flatMap((row, rowIndex) =>
    row.zipWithIndex.map((section, column) => section.sectionId -> (column, rowIndex))).toMap

  private val columns: Int = dependencies.rows.map(_.size).maxOption.getOrElse(1)
  private val width: Int = padding * 2 + columns * nodeWidth + (columns - 1) * columnGap
  private val height: Int = dependencies.rows.size * nodeHeight + (dependencies.rows.size - 1) * rowGap

  private def left(section: ElementId): Int = padding + places(section)._1 * (nodeWidth + columnGap)

  private def top(section: ElementId): Int = places(section)._2 * (nodeHeight + rowGap)

  /** Whether all of a section's required tasks are correct; a section without any never is. */
  private def finished(section: WorkbookSection): Signal[Boolean] =
    Signal.combineSeq(section.requiredTasks.map(SectionMenu.progress(fullInfo, _)))
      .map(progresses => progresses.nonEmpty && progresses.forall(_.correct)).distinct

  private val finishedById: Map[ElementId, Signal[Boolean]] = workbook.sections.map(section => section.sectionId -> finished(section)).toMap

  private def arrow(edge: SectionDependencies.Edge): SvgElement = {
    import svg.*
    val (x1, y1) = (left(edge.from) + nodeWidth / 2, top(edge.from) + nodeHeight)
    val (x2, y2) = (left(edge.to) + nodeWidth / 2, top(edge.to) - 3)
    val middle = (y1 + y2) / 2
    path(
      cls := "section-graph__edge",
      cls("section-graph__edge--recommended") := !edge.required,
      cls <-- finishedById(edge.from).map(done => Option.when(done)("section-graph__edge--done").toSeq),
      d := s"M$x1 $y1 C $x1 $middle, $x2 $middle, $x2 $y2",
      markerEnd <-- finishedById(edge.from).map(done => if done then "url(#section-graph-arrow-done)" else "url(#section-graph-arrow)")
    )
  }

  private def arrowHead(id: String): SvgElement = {
    import svg.*
    L.svg.marker(idAttr := id, cls := id, viewBox := "0 0 10 10", refX := "8", refY := "5", markerWidth := "6", markerHeight := "6",
      orient := "auto", path(d := "M0 0L10 5L0 10z"))
  }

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
      styleAttr := s"left: ${left(section.sectionId)}px; top: ${top(section.sectionId)}px",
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
    div(
      cls := "section-graph__canvas",
      styleAttr := s"width: ${width}px; height: ${height}px",
      svg.svg(svg.cls := "section-graph__edges", svg.width := width.toString, svg.height := height.toString,
        svg.defs(arrowHead("section-graph-arrow"), arrowHead("section-graph-arrow-done")),
        dependencies.edges.map(arrow)),
      workbook.sections.map(node)
    )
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
  private val nodeWidth = 62
  private val nodeHeight = 40
  private val columnGap = 18
  private val rowGap = 38
  private val padding = 16
}
