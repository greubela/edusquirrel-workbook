package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{Collapsible, UiIcon}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import org.scalajs.dom

import scala.scalajs.js

/** The rail beside the workbook. Its first button lists the exercise containers of the current section; its second
  * jumps to the first interaction, in reading order across all sections, that is not
  * [[it.evadid.homepage.control.info.interaction.GradingReporter.Report.finished finished]], switching section.
  */
final case class WorkbookJumpRail(fullInfo: FullInfo, workbook: Workbook) extends HtmlAppElement {
  import WorkbookJumpRail.*

  private val menu = Collapsible(initiallyExpanded = false)

  private def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** The first interaction that can be answered and is not finished; derived from the shared grading reporters. */
  private val firstOpen: Signal[Option[Target]] = fullInfo.reporters.all.flatMapSwitch { reporters =>
    Signal.combineSeq(workbook.interactionsInReadingOrder.flatMap { (section, interaction) =>
      reporters.get(interaction).map(entry => entry.grading.report.combineWith(entry.grading.disabled).map((report, disabled) =>
        Option.when(!disabled && !report.finished)(Target(section, interaction))))
    }).map(_.flatten.headOption)
  }

  /** Shows `target.element` in its section: the section is selected first, the page scrolls once it is drawn. */
  private def goTo(target: Target): Unit = {
    menu.set(false)
    if !fullInfo.signals.activeSection.now().contains(target.section) then
      fullInfo.workbookNavigationControl.updateWorkbookConfig(_.copy(activeSection = Some(target.section)))
    val candidates = (target.element +: target.section.containerOf(target.element).toSeq).map(_.elementId)
    dom.window.requestAnimationFrame(_ => candidates.view.flatMap(renderedElement).headOption.foreach(reveal))
  }

  /** A compact item showing the container's position in the section; its title is the tooltip and accessible name. */
  private def containerItem(section: WorkbookSection, container: ExerciseContainer, number: Int): Element = {
    val title = fullInfo.signals.textSignal(container.containerTitle)
    button(
      typ := "button", role := "menuitem", cls := "workbook-jump-rail__item",
      aria.label <-- title, L.title <-- title,
      number.toString,
      onClick --> (_ => goTo(Target(section, container)))
    )
  }

  private def containerItems(section: Option[WorkbookSection]): Seq[Element] = {
    val items = section.toSeq.flatMap(current => current.exerciseContainers.zipWithIndex.map((container, index) => containerItem(current, container, index + 1)))
    if items.nonEmpty then items else Seq(div(cls := "workbook-jump-rail__empty", text <-- label(WorkbookLabel.JumpRail("NoExercises"))))
  }

  private def containerMenu: Element = div(
    cls := "workbook-jump-rail__anchor",
    menu.toggle(cls := "workbook-jump-rail__button", aria.label <-- label(WorkbookLabel.JumpRail("ToExercise")), title <-- label(WorkbookLabel.JumpRail("ToExercise")),
      UiIcon.Outline.element),
    menu.body(cls := "workbook-jump-rail__menu", role := "menu", aria.label <-- label(WorkbookLabel.JumpRail("ToExercise")),
      children <-- fullInfo.signals.activeSection.map(containerItems))
  )

  private def nextOpenButton: Element = {
    val nextLabel = firstOpen.map(_.isEmpty).flatMapSwitch(done => label(if done then WorkbookLabel.JumpRail("AllFinished") else WorkbookLabel.JumpRail("ToNextOpen")))
    button(
      typ := "button", cls := "workbook-jump-rail__button",
      aria.label <-- nextLabel, title <-- nextLabel,
      disabled <-- firstOpen.map(_.isEmpty),
      UiIcon.NextTask.element,
      onClick.compose(_.sample(firstOpen)) --> (_.foreach(goTo))
    )
  }

  private val domElement: Element = navTag(
    cls := "workbook-jump-rail",
    aria.label <-- label(WorkbookLabel.JumpRail("Navigation")),
    containerMenu,
    nextOpenButton,
    // The list closes on Escape and on any click outside the rail.
    documentEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => menu.set(false)),
    inContext(rail => documentEvents(_.onClick).filter(event => !rail.ref.contains(event.target.asInstanceOf[dom.Node]))
      --> (_ => menu.set(false)))
  )

  override def getDomElement(): L.Element = domElement
}

object WorkbookJumpRail {
  /** A workbook element and the section it is shown in. */
  final case class Target(section: WorkbookSection, element: WorkbookElement)

  private val highlightClass = "workbook-jump-target"
  private val margin = 16.0

  /** The visible rendering of the element with `elementId`; renderers mark it with `data-element-id`. */
  private def renderedElement(elementId: String): Option[dom.html.Element] = {
    val marked = dom.document.querySelectorAll("[data-element-id]")
    (0 until marked.length).map(marked(_)).collectFirst {
      case element: dom.html.Element if element.getAttribute("data-element-id") == elementId && element.getClientRects().length > 0 => element
    }
  }

  /** Scrolls `target` below the sticky header and highlights it until its CSS animation ends. */
  private def reveal(target: dom.html.Element): Unit = {
    val header = Option(dom.document.querySelector(".workbook-header")).map(_.getBoundingClientRect().height).getOrElse(0.0)
    val top = target.getBoundingClientRect().top + dom.window.scrollY - header - margin
    // scalajs-dom has no ScrollToOptions facade.
    dom.window.asInstanceOf[js.Dynamic].scrollTo(js.Dynamic.literal(top = math.max(0.0, top), behavior = "smooth"))
    target.classList.add(highlightClass)
    target.addEventListener("animationend", (_: dom.Event) => target.classList.remove(highlightClass),
      new dom.EventListenerOptions { once = true })
  }
}
