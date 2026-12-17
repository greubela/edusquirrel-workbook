package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*

import java.util.UUID

/** Content that can be expanded and collapsed (minimized): the one abstraction behind titled sections (cards,
  * instructions, Eva's class diagram), detail toggles and the workbook navigation, so they look and behave alike.
  *
  * The owner keeps the state, in a local Var ([[Collapsible.apply]]) or elsewhere (`expanded` and `setExpanded`,
  * e.g. page state or an editor setting). A [[header]] is a button with a chevron and the section's title; a
  * [[toggle]] is a button labelled by its owner. Both announce `aria-expanded` and control the [[body]], which is
  * hidden while collapsed.
  */
final class Collapsible(val expanded: Signal[Boolean], setExpanded: Boolean => Unit) {
  /** Names the controlled body; an owner without [[body]] gives this id to the region it collapses. */
  val bodyId: String = s"collapsible-${UUID.randomUUID()}"

  def set(open: Boolean): Unit = setExpanded(open)

  private def chevron: HtmlElement = UiIcon.Chevron.element.amend(cls := "collapsible__chevron")

  private def toggling: Seq[Modifier[HtmlElement]] = Seq(typ := "button", aria.expanded <-- expanded, aria.controls := bodyId,
    onClick.compose(_.sample(expanded)) --> (open => setExpanded(!open)))

  /** The section's header: chevron, then `title` (text, headings or further header content). */
  def header(title: Modifier[HtmlElement]*): HtmlElement =
    button(cls := "collapsible__header", toggling, chevron, title)

  /** A button that only switches the state: its owner's label, then the chevron (such as "Show details"). */
  def toggle(label: Modifier[HtmlElement]*): HtmlElement = button(toggling, label, chevron)

  /** The collapsible content, hidden while collapsed. */
  def body(content: Modifier[HtmlElement]*): HtmlElement =
    div(cls := "collapsible__body", idAttr := bodyId, hidden <-- expanded.map(!_), content)

  /** A titled section: [[header]] above [[body]]. */
  def section(title: Modifier[HtmlElement], content: Modifier[HtmlElement]*): HtmlElement =
    div(cls := "collapsible", header(title), body(content *))
}

object Collapsible {
  /** A collapsible whose state it keeps itself. */
  def apply(initiallyExpanded: Boolean = true): Collapsible = {
    val state = Var(initiallyExpanded)
    new Collapsible(state.signal, state.set)
  }
}
