package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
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
  * tab is marked so, cannot be selected and explains why; a warned one shows a warning sign at its corner and lists
  * the warnings in a box below it while hovered or focused (also its accessible description). [[HtmlTabbedElement.selectable]] keeps the selection itself.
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
    // Where the explanation box shows, below the tab's left edge, while the tab is hovered or focused.
    val explainedAt = Var(Option.empty[(Double, Double)])

    def explainBelow(target: dom.EventTarget): Unit = {
      val rect = target.asInstanceOf[dom.Element].getBoundingClientRect()
      explainedAt.set(Some(rect.left -> rect.bottom))
    }

    button(
      typ := "button", role := "tab", cls := "html-tabs__tab", idAttr := tabId(tab),
      aria.label <-- caption,
      // An explanation has its own box instead of the browser's tooltip.
      title <-- state.combineWith(caption).map((value, text) => if value.explanation.isEmpty then text else ""),
      onMouseEnter --> (event => explainBelow(event.currentTarget)),
      onFocus --> (event => explainBelow(event.currentTarget)),
      onMouseLeave.mapTo(None) --> explainedAt,
      onBlur.mapTo(None) --> explainedAt,
      aria.selected <-- current.map(_.exists(_.tabKey == tab.tabKey)),
      aria.controls := panelId,
      aria.disabled <-- state.map(_.disabled),
      aria.describedBy := reasonId,
      tabIndex <-- active.map(key => if key.contains(tab.tabKey) then 0 else -1),
      tab.icon.element,
      child.maybe <-- state.map(sign).distinct.map(_.map((icon, css) => span(cls := s"html-tabs__sign $css", icon.element))),
      span(cls := "html-tabs__caption", child.text <-- caption),
      explanation(reasonId, state, explainedAt.signal),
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
      onClick.compose(_.sample(state).filterNot(_.disabled)) --> (_ => select(tab)))
  }

  /** Why a tab is warned about, waits or cannot be selected: its accessible description, and a box below the tab while
    * it is hovered or focused (`at`, in viewport coordinates), in the colors of its sign. The box is a popover in the
    * top layer, so neither the tab list's scrolling edge nor the editor's containment clips or moves it.
    */
  private def explanation(id: String, state: Signal[HtmlTabbedElement.Availability], at: Signal[Option[(Double, Double)]]): Element = {
    import HtmlTabbedElement.Availability.*
    span(idAttr := id, cls := "html-tabs__explanation", htmlAttr("popover", StringAsIsCodec) := "manual",
      cls <-- state.map {
        case Pending(_) => "html-tabs__explanation--pending"
        case Disabled(_) => "html-tabs__explanation--blocked"
        case _ => ""
      },
      left <-- at.map(_.fold("")((x, _) => s"${x}px")),
      top <-- at.map(_.fold("")((_, y) => s"${y}px")),
      inContext(box => at.combineWith(state).map((place, value) => place.nonEmpty && value.explanation.nonEmpty).distinct --> {
        shown => showPopover(box.ref, shown)
      }),
      child.text <-- state.map(_.explanation.getOrElse("")))
  }

  /** Shows or hides the popover `box` where the browser has popovers; elsewhere it stays the tab's description only. */
  private def showPopover(box: dom.html.Element, shown: Boolean): Unit = {
    val popover = box.asInstanceOf[scalajs.js.Dynamic]
    if scalajs.js.typeOf(popover.showPopover) == "function" && box.isConnected then
      try {
        if shown then popover.showPopover() else popover.hidePopover()
      }
      catch {
        case _: scalajs.js.JavaScriptException => ()
      } // already in the requested state
  }

  /** The sign at a tab's corner: a tab that is warned about, waits or cannot be selected shows that it has an
    * explanation (the box below it), not only a greyed caption.
    */
  private def sign(state: HtmlTabbedElement.Availability): Option[(UiIcon, String)] = {
    import HtmlTabbedElement.Availability.*
    state match {
      case Available => None
      case Warned(_) => Some(UiIcon.Warning -> "html-tabs__warning")
      case Pending(_) => Some(UiIcon.Analysing -> "html-tabs__pending")
      case Disabled(_) => Some(UiIcon.Warning -> "html-tabs__blocked")
    }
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
