package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{Collapsible, UiIcon}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import org.scalajs.dom

import scala.scalajs.js

/** The rail beside the workbook. Its first button lists the exercise containers of the current section; the next two
  * step to the previous and the following interaction in reading order across all sections, also with Alt+↑ and Alt+↓
  * ([[WorkbookJumpRail.Direction.shortcutOf]]); the last jumps to the first interaction that is not
  * [[it.evadid.homepage.control.info.interaction.GradingReporter.Report.finished finished]]. Each switches section
  * where needed.
  */
final case class WorkbookJumpRail(fullInfo: FullInfo, workbook: Workbook) extends HtmlAppElement {
  import WorkbookJumpRail.*

  private val menu = Collapsible(initiallyExpanded = false)

  private val tasks: Seq[Target] = workbook.interactionsInReadingOrder.map(Target(_, _))

  private def sectionIndex(section: WorkbookSection): Int = workbook.sections.indexWhere(_.elementId == section.elementId)

  /** The index of each task's section. */
  private val taskSections: Seq[Int] = tasks.map(task => sectionIndex(task.section))

  /** The last jump while the page has not left the way it scrolls along; its target is then the current task. */
  private val lastJump = Var(Option.empty[Jump])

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
    dom.window.requestAnimationFrame(_ => rendering(target).foreach { element =>
      val (from, to) = reveal(element)
      lastJump.set(Some(Jump(target, from, to)))
    })
  }

  /** Where the reader is in the active section: on the last jump's target while the page is on its way there or has
    * stayed there, otherwise on the last task whose top has passed the reading line below the header (where [[reveal]]
    * puts a target), or before the section's first task when none has.
    */
  private def currentPlace(): Place = {
    val active = fullInfo.signals.activeSection.now().map(sectionIndex).getOrElse(0)
    val jumped = lastJump.now().filter(_.covers(dom.window.scrollY)).map(jump => tasks.indexOf(jump.target))
      .filter(index => index >= 0 && taskSections(index) == active)
    def passed = tasks.indices.filter(index => taskSections(index) == active &&
      rendering(tasks(index)).exists(_.getBoundingClientRect().top <= readingLine + margin / 2)).lastOption
    jumped.orElse(passed).map(Place(_, onTask = true)).getOrElse {
      val first = taskSections.indexWhere(_ >= active)
      Place(if first < 0 then tasks.size else first, onTask = false)
    }
  }

  private def step(direction: Direction): Unit = neighbour(tasks, currentPlace(), direction).foreach(goTo)

  private def stepButton(direction: Direction): Element = {
    val name = label(direction.label)
    button(
      typ := "button", cls := "workbook-jump-rail__button",
      aria.label <-- name, title <-- name.map(text => s"$text (Alt+${direction.symbol})"),
      htmlAttr("aria-keyshortcuts", StringAsIsCodec) := s"Alt+${direction.key}",
      direction.icon.element,
      onClick --> (_ => step(direction))
    )
  }

  private def containerItem(section: WorkbookSection, container: ExerciseContainer): Element = button(
    typ := "button", role := "menuitem", cls := "workbook-jump-rail__item",
    text <-- fullInfo.signals.textSignal(container.containerTitle),
    onClick --> (_ => goTo(Target(section, container)))
  )

  private def containerItems(section: Option[WorkbookSection]): Seq[Element] = {
    val items = section.toSeq.flatMap(current => current.exerciseContainers.map(containerItem(current, _)))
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
    stepButton(Direction.Previous),
    stepButton(Direction.Next),
    nextOpenButton,
    documentEvents(_.onKeyDown).map(event => Direction.shortcutOf(event).map(event -> _)) --> (_.foreach { (event, direction) =>
      event.preventDefault()
      step(direction)
    }),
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

  /** A jump to `target`, scrolling the page from `from` to `to`. */
  private final case class Jump(target: Target, from: Double, to: Double) {
    def covers(scrollY: Double): Boolean = scrollY >= math.min(from, to) - 1 && scrollY <= math.max(from, to) + 1
  }

  /** Where the reader is among the tasks: on the one at `index`, or just before it. */
  private[controlElements] final case class Place(index: Int, onTask: Boolean)

  /** A step through the tasks, with its label and its shortcut, Alt with `key`. */
  enum Direction(val label: LanguageMapContentId, val key: String, val symbol: String, val icon: UiIcon) {
    case Previous extends Direction(WorkbookLabel.JumpRail("ToPreviousTask"), "ArrowUp", "↑", UiIcon.ArrowUp)
    case Next extends Direction(WorkbookLabel.JumpRail("ToNextTask"), "ArrowDown", "↓", UiIcon.ArrowDown)
  }

  object Direction {
    /** Elements whose keys belong to themselves: text fields, code and block editors such as CodeMirror and Snap
      * (drawn on a canvas, typing into a hidden text area), embedded pages and dialogs.
      */
    private val keyOwners = "input, textarea, select, canvas, iframe, dialog, [role='dialog'], [role='application'], " +
      "[contenteditable]:not([contenteditable='false'])"

    /** The step `event` asks for: Alt with an arrow key and no other modifier, pressed outside [[keyOwners]] and not
      * already handled.
      */
    def shortcutOf(event: dom.KeyboardEvent): Option[Direction] = {
      val owned = event.target match {
        case element: dom.Element => element.closest(keyOwners) != null
        case _ => false
      }
      if event.altKey && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.defaultPrevented && !owned then
        Direction.values.find(_.key == event.key)
      else None
    }
  }

  /** The task one step in `direction` from `place`. */
  private[controlElements] def neighbour(tasks: Seq[Target], place: Place, direction: Direction): Option[Target] =
    tasks.lift(direction match {
      case Direction.Previous => place.index - 1
      case Direction.Next => if place.onTask then place.index + 1 else place.index
    })

  private val highlightClass = "workbook-jump-target"
  private val margin = 16.0

  /** How far from the window's top [[reveal]] puts a target: just below the sticky header. */
  private def readingLine: Double =
    Option(dom.document.querySelector(".workbook-header")).map(_.getBoundingClientRect().height).getOrElse(0.0) + margin

  /** The visible rendering of `target`: its element's, or else that of its exercise container. */
  private def rendering(target: Target): Option[dom.html.Element] =
    (target.element +: target.section.containerOf(target.element).toSeq).view.flatMap(element => renderedElement(element.elementId)).headOption

  /** The visible rendering of the element with `elementId`; renderers mark it with `data-element-id`. */
  private def renderedElement(elementId: String): Option[dom.html.Element] = {
    val marked = dom.document.querySelectorAll("[data-element-id]")
    (0 until marked.length).map(marked(_)).collectFirst {
      case element: dom.html.Element if element.getAttribute("data-element-id") == elementId && element.getClientRects().length > 0 => element
    }
  }

  /** Scrolls `target` to the [[readingLine]] and highlights it until its CSS animation ends; returns the jump's start
    * and end, the end within the page's scroll range.
    */
  private def reveal(target: dom.html.Element): (Double, Double) = {
    val from = dom.window.scrollY
    val bottom = math.max(0.0, dom.document.documentElement.scrollHeight - dom.window.innerHeight)
    val to = math.min(bottom, math.max(0.0, target.getBoundingClientRect().top + from - readingLine))
    // scalajs-dom has no ScrollToOptions facade.
    dom.window.asInstanceOf[js.Dynamic].scrollTo(js.Dynamic.literal(top = to, behavior = "smooth"))
    target.classList.add(highlightClass)
    target.addEventListener("animationend", (_: dom.Event) => target.classList.remove(highlightClass),
      new dom.EventListenerOptions { once = true })
    (from, to)
  }
}
