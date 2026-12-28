package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom

import java.util.UUID
import com.raquo.airstream.ownership.{Owner, Subscription}

/** Tabs with one content panel, shared by every tabbed component so that all look and behave alike: a WAI-ARIA
  * tab list with a roving tab stop (arrow keys, Home and End move the focus; a click selects), then the panel holding
  * the selected tab's content. Only that content exists; it is created once per selection.
  *
  * The owner decides what is selected: `selected` may follow authoritative state (Eva derives it from the answer) and
  * `select` may complete asynchronously. Each tab's [[HtmlTabbedElement.Availability]] comes from the owner: a disabled
  * tab is marked so, cannot be selected and explains why; a click on a pending one is kept and selects it once it
  * becomes selectable (a click on another tab, or the tab becoming disabled, drops it), so a click that itself starts
  * what the tab waits for (e.g. leaving an editor writes typed text, which Eva then analyses) is not lost; a warned one shows a warning sign at its corner and lists
  * the warnings in a box below it while hovered or focused ([[AvailabilityMarks]]). [[HtmlTabbedElement.selectable]] keeps the selection itself.
  */
final class HtmlTabbedElement[C, T <: HtmlTabElement[C]](
    tabs: Signal[Seq[T]],
    context: C,
    selected: Signal[Option[T]],
    select: T => Unit,
    label: Signal[String],
    availability: T => Signal[HtmlTabbedElement.Availability] = (_: T) => Val(HtmlTabbedElement.Availability.Available),
    placeholder: () => Element = () => div()
) extends HtmlAppElement {
  private val listId = s"tabs-${UUID.randomUUID()}"
  private val panelId = s"$listId-panel"
  private val focused = Var(Option.empty[String])
  /** The tab clicked while pending, selected once it becomes selectable. */
  private val awaited = Var(Option.empty[String])
  private val current = selected.distinct

  /** The selected tab's content, created once per selection and shared by the panel and any other observer. */
  val selectedContent: Signal[Option[HtmlAppElement]] = current.map(_.map(_.content(context)))

  private def tabId(tab: HtmlTabElement[?]): String = s"$listId-${tab.tabKey.replaceAll("[^A-Za-z0-9_-]", "-")}"

  private def focus(tab: T): Unit = {
    focused.set(Some(tab.tabKey))
    Option(dom.document.getElementById(tabId(tab))).foreach(_.asInstanceOf[dom.html.Element].focus())
  }

  private def move(all: Seq[T], from: String, direction: Int): Unit = if all.nonEmpty then {
    val index = all.indexWhere(_.tabKey == from).max(0)
    focus(all(Math.floorMod(index + direction, all.length)))
  }

  private def tabButton(tab: T, all: Seq[T], active: Signal[Option[String]]): Element = {
    val state = availability(tab)
    val reasonId = s"${tabId(tab)}-reason"
    val caption = tab.caption(context)
    button(
      typ := "button", role := "tab", cls := "html-tabs__tab", idAttr := tabId(tab),
      aria.label <-- caption,
      // An explanation has its own box instead of the browser's tooltip.
      title <-- state.combineWith(caption).map((value, text) => if value.explanation.isEmpty then text else ""),
      aria.selected <-- current.map(_.exists(_.tabKey == tab.tabKey)),
      aria.controls := panelId,
      aria.disabled <-- state.map(_.disabled),
      tabIndex <-- active.map(key => if key.contains(tab.tabKey) then 0 else -1),
      tab.icon.element,
      span(cls := "html-tabs__caption", child.text <-- caption),
      tab.mark,
      AvailabilityMarks(reasonId, state),
      onKeyDown.compose(_.withCurrentValueOf(active)) --> { (event, key) =>
        val from = key.getOrElse(tab.tabKey)
        event.key match {
          case "ArrowRight" | "ArrowDown" => event.preventDefault(); move(all, from, 1)
          case "ArrowLeft" | "ArrowUp" => event.preventDefault(); move(all, from, -1)
          case "Home" => event.preventDefault(); all.headOption.foreach(focus)
          case "End" => event.preventDefault(); all.lastOption.foreach(focus)
          case _ => ()
        }
      },
      onClick.compose(_.sample(state)) --> {
        case HtmlTabbedElement.Availability.Pending(_) => awaited.set(Some(tab.tabKey))
        case availability if !availability.disabled =>
          awaited.set(None)
          select(tab)
        case _ => awaited.set(None)
      },
      state.changes.filter(_ => awaited.now().contains(tab.tabKey)) --> {
        case HtmlTabbedElement.Availability.Pending(_) => ()
        case availability =>
          awaited.set(None)
          if !availability.disabled then select(tab)
      })
  }

  /** The width the tab list needs with every caption, measured while it was too narrow for them; `None` while they fit. */
  private val compactBelow = Var(Option.empty[Double])

  /** Every tab shows its icon and caption; when the list is too narrow for all captions, only the selected tab keeps
    * its caption, until the list's room fits them again.
    */
  private def fitCaptions(list: dom.html.Element): Unit = {
    // The header's content box: its padding keeps room for controls beside it, such as a dialog's close button. A
    // list that grows to fill the room the header leaves beside other controls (Eva's toolbar) has it as its width.
    val room = Option(list.parentElement).fold(list.clientWidth.toDouble) { header =>
      val style = dom.window.getComputedStyle(header)
      if dom.window.getComputedStyle(list).getPropertyValue("flex-grow") != "0" then list.clientWidth.toDouble
      else header.clientWidth - style.paddingLeft.stripSuffix("px").toDoubleOption.getOrElse(0.0) -
        style.paddingRight.stripSuffix("px").toDoubleOption.getOrElse(0.0)
    }
    compactBelow.now() match {
      case None if list.scrollWidth > list.clientWidth + 1 => compactBelow.set(Some(list.scrollWidth.toDouble))
      case Some(needed) if room > needed + 1 => compactBelow.set(None)
      case _ => ()
    }
  }

  private def watchWidth(list: dom.html.Element, owner: Owner): Unit =
    if scalajs.js.typeOf(scalajs.js.Dynamic.global.ResizeObserver) == "function" then {
      val observer = new dom.ResizeObserver((_, _) => fitCaptions(list))
      observer.observe(list)
      Option(list.parentElement).foreach(observer.observe)
      new Subscription(owner, () => observer.disconnect())
    }

  /** The tab list. The focused tab holds the tab stop; otherwise the selected one, otherwise the first. */
  def tabList: Element = {
    val active = focused.signal.combineWith(current, tabs).map((focus, chosen, all) =>
      focus.filter(key => all.exists(_.tabKey == key)).orElse(chosen.map(_.tabKey)).orElse(all.headOption.map(_.tabKey)))
    div(cls := "html-tabs__list", role := "tablist", aria.label <-- label,
      cls("html-tabs__list--compact") <-- compactBelow.signal.map(_.nonEmpty),
      onMountCallback(context => watchWidth(context.thisNode.ref, context.owner)),
      // New tabs or captions change the width the list needs.
      inContext(list => tabs.changes.mergeWith(label.changes).delay(0) --> (_ => {
        compactBelow.set(None);
        fitCaptions(list.ref)
      })),
      current.changes --> (_ => focused.set(None)),
      children <-- tabs.map(all => all.map(tabButton(_, all, active))))
  }

  /** The tab list while there is a choice: a single tab (one language, say) has none to offer. */
  def tabListIfChoice: Modifier[HtmlElement] = child.maybe <-- tabs.map(_.size > 1).distinct.map(Option.when(_)(tabList))

  /** The panel showing the selected tab's content, or `placeholder` while no tab is selected. */
  def panel(modifiers: Modifier[HtmlElement]*): Element =
    div(cls := "html-tabs__panel", role := "tabpanel", idAttr := panelId,
      aria.labelledBy <-- current.map(_.fold("")(tabId)),
      modifiers,
      child <-- selectedContent.map(_.fold(placeholder())(_.getDomElement())))

  /** The header line (tab list, then `header` controls) above the panel and, if any, the `footer` controls below it;
    * `root` styles the whole element.
    * `onlyWithChoice` omits the tab list while there is a single tab ([[tabListIfChoice]]).
    */
  def element(root: Seq[Modifier[HtmlElement]] = Nil, header: Seq[Modifier[HtmlElement]] = Nil,
      panelModifiers: Seq[Modifier[HtmlElement]] = Nil, onlyWithChoice: Boolean = false,
      footer: Seq[Modifier[HtmlElement]] = Nil): Element =
    div(cls := "html-tabs", root, div(cls := "html-tabs__header", if onlyWithChoice then tabListIfChoice else tabList, header),
      panel(panelModifiers *), Option.when(footer.nonEmpty)(div(cls := "html-tabs__footer", footer)))

  override def getDomElement(): Element = element()
}

object HtmlTabbedElement {
  /** Whether a tab can be selected now, and what its explanation box and accessible description say instead of its caption. */
  enum Availability {
    case Available
    /** Selectable, with `warnings` about what selecting it does. */
    case Warned(warnings: String)
    /** Not selectable yet: `reason` says what it waits for. */
    case Pending(reason: String)
    /** Not selectable: `reason` says why. */
    case Disabled(reason: String)

    def disabled: Boolean = this match {
      case Pending(_) | Disabled(_) => true
      case _ => false
    }

    def warned: Boolean = this match {
      case Warned(_) => true
      case _ => false
    }

    def explanation: Option[String] = this match {
      case Available => None
      case Warned(warnings) => Some(warnings)
      case Pending(reason) => Some(reason)
      case Disabled(reason) => Some(reason)
    }
  }

  /** Fixed tabs that are selected by a click, the first one initially. */
  def selectable[C, T <: HtmlTabElement[C]](tabs: Seq[T], context: C, label: Signal[String]): HtmlTabbedElement[C, T] = {
    val chosen = Var(tabs.headOption)
    HtmlTabbedElement(Val(tabs), context, chosen.signal, tab => chosen.set(Some(tab)), label)
  }
}
