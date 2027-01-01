package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.core.datastructures.graph.{ArrowHead, CompactLayout, GraphLayout, GraphSpacing, LayeredLayout}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.elements.structure.{SectionDependencies, Workbook, WorkbookSection}
import it.evadid.workbook.reports.InteractionProgress

/** The section graph at the page's right edge (docs/lookandfeel/workbook-navigation.md): the sections in rows by
  * their [[SectionDependencies]], an arrow from each section to those depending on it, dashed where only recommended, green
  * from a finished section. A node shows its section's number and task points, selects its section and names it on
  * hover; the current one is framed. Closed, only a rail button remains; a workbook whose order is linear has neither.
  */
private[controlElements] case class SectionGraph(fullInfo: FullInfo, workbook: Workbook) {

  import SectionGraph.*

  private val dependencies = SectionDependencies(workbook.sections)

  private val hidden: Signal[Boolean] = fullInfo.signals.display.map(_.sectionGraphHidden).distinct

  private def setHidden(value: Boolean): Unit = fullInfo.displayControl.updateDisplay(_.copy(sectionGraphHidden = value))

  private def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private def node(section: WorkbookSection): Element = {
    val number = workbook.sectionNumbers(section.sectionId)
    val name = fullInfo.signals.textSignal(section.metadata.sectionTitle).map(text => s"$number · $text")
    val current = fullInfo.signals.activeSection.map(_.exists(_.sectionId == section.sectionId)).distinct
    button(
      typ := "button",
      cls := "section-graph__node",
      cls("section-graph__node--current") <-- current,
      cls("section-graph__node--done") <-- SectionMenu.finished(fullInfo, section),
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
    SectionGraphPane(fullInfo, workbook, layout, cornerRadius = 10, Some(ArrowHead.Filled))(node).getDomElement()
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
}
