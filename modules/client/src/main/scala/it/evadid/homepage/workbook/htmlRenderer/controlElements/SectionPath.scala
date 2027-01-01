package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.graph.{CompactLayout, GraphLayout, GraphSpacing, LayeredLayout, RightwardLayout}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.Collapsible
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.elements.structure.{SectionDependencies, Workbook, WorkbookSection}


/** The header's section path below the title, an overview of the whole workbook beside the rail's [[SectionMenu]]
  * (for teachers, docs/lookandfeel/workbook-navigation.md): each section an oval with its task points
  * ([[SectionMenu.taskPoints]]), below it the section's number, for the current section followed by as much of its
  * title as fits, the whole title on hover or focus. Sections stand side by side in reading order or, where their
  * [[SectionDependencies]] are not linear, as the [[SectionGraph]] turned to run rightwards. A small
  * chevron below collapses it; the page's display settings keep that state. A workbook with one section has no path.
  */
private[controlElements] case class SectionPath(fullInfo: FullInfo, workbook: Workbook) {

  private val collapsed: Signal[Boolean] = fullInfo.signals.display.map(_.sectionPathCollapsed).distinct

  private val collapsible = new Collapsible(collapsed.map(!_),
    open => fullInfo.displayControl.updateDisplay(_.copy(sectionPathCollapsed = !open)))

  private def selectSection(section: WorkbookSection): Unit =
    fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = Some(section)))

  private def isActive(section: WorkbookSection): Signal[Boolean] =
    fullInfo.signals.activeSection.map(_.exists(_.sectionId == section.sectionId)).distinct

  private def slot(section: WorkbookSection): Element = {
    val nr = workbook.sectionNumbers(section.sectionId)
    val sectionTitle = fullInfo.signals.textSignal(section.metadata.sectionTitle)
    val active = isActive(section)
    // The number selects the section just as the oval does, so hovering it highlights the oval too.
    val labelHovered = Var(false)
    div(
      cls := "section-path__slot",
      // Clicking the oval beside its points selects the section too; keyboards reach it through the button below.
      div(
        cls := "section-path__oval framed-choice",
        cls("framed-choice--chosen") <-- active,
        cls("section-path__oval--hovered") <-- labelHovered.signal,
        inContext(oval => onClick.filter(_.target == oval.ref) --> (_ => selectSection(section))),
        SectionMenu.taskPoints(fullInfo, workbook, section)
      ),
      button(
        typ := "button",
        cls := "section-path__label",
        cls("section-path__label--current") <-- active,
        aria.current <-- active.map(isActive => if isActive then "step" else "false"),
        aria.label <-- sectionTitle.map(text => s"$nr $text"),
        span(cls := "section-path__caption",
          span(cls := "section-path__number", nr.toString),
          span(cls := "section-path__title", text <-- sectionTitle.map(text => s" · $text"))),
        span(cls := "section-path__description", text <-- sectionTitle),
        onClick --> (_ => selectSection(section)),
        onMouseEnter.mapTo(true) --> labelHovered,
        onMouseLeave.mapTo(false) --> labelHovered
      )
    )
  }

  private def sections: Seq[Element] =
    if SectionDependencies(workbook.sections).isLinear then workbook.sections.map(slot)
    else Seq(SectionGraphPane(fullInfo, workbook, SectionPath.layout, cornerRadius = 8, headSize = 8)(slot).getDomElement())

  private val label: Signal[String] = fullInfo.signals.textSignal(WorkbookLabel.WorkbookNavigation("Sections"))

  /** The path and its toggle, none with a single section. */
  val element: Option[Element] = Option.when(workbook.sections.length > 1)(div(
    cls := "section-path-area",
    navTag(
      cls := "section-path",
      idAttr := collapsible.bodyId,
      hidden <-- collapsed,
      aria.label <-- label,
      sections
    ),
    collapsible.toggle(cls := "section-path-toggle", aria.label <-- label, title <-- label)
  ))
}

private object SectionPath {
  /** A line passes an oval half a gap away, below the oval's label; two heads fit beside an oval. */
  private val spacing = GraphSpacing(gap = 44, headRoom = 15, trackGap = 6)
  private val layout: GraphLayout = RightwardLayout(CompactLayout(LayeredLayout(spacing), spacing))
}
