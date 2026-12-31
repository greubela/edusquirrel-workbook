package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.homepage.control.info.interaction.ProgressStyle.cssClass
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.reports.InteractionProgress
import org.scalajs.dom

import java.util.UUID

/** The rail beside an interaction, in the colour of its `progress`: an entry per row ([[InteractionRow]]), and below
  * the interaction the row that is open, in the rail's colour.
  *
  * At most one row is open. A click on an entry opens its row until a second click closes it (`pinned`). Hovering an
  * entry with a mouse opens its row while the pointer stays on the entry or the row (`hovered`), in place of a pinned
  * one, which comes back afterwards; both wait [[hoverDelay]] ms, so passing over the rail opens nothing. A row asking
  * to open ([[InteractionRow.Calls.open]]) is pinned unless a row already is; a closed row asking to be noticed
  * ([[InteractionRow.Calls.cue]]) marks its entry (a pulsing ring, interaction-scaffolding.css). The rail is as high as the
  * interaction; where that leaves an entry too little room, it shows only its icon (CSS). Neither is kept beyond the page.
  */
final case class InteractionRail(fullInfo: FullInfo, rows: Seq[InteractionRow], progress: Signal[InteractionProgress]) {
  private val pinned = Var(Option.empty[String])
  private val hovered = Var(Option.empty[String])
  private val hoverIntent = new EventBus[Option[String]]
  private val drawerId = s"interaction-row-${UUID.randomUUID()}"
  private val helper = LaminarRenderHelper(fullInfo)

  /** The open row's key. */
  val shown: Signal[Option[String]] = hovered.signal.combineWith(pinned.signal).map(_.orElse(_)).distinct

  private def byMouse(event: dom.PointerEvent): Boolean = event.pointerType == "mouse"

  private def toggle(key: String): Unit = {
    hoverIntent.emit(None)
    hovered.set(None)
    pinned.update(current => Option.unless(current.contains(key))(key))
  }

  private def entry(row: InteractionRow): Element = {
    val open = shown.map(_.contains(row.key)).distinct
    button(typ := "button", cls := "interaction-rail__entry", dataAttr("row") := row.key, cls("interaction-rail__entry--open") <-- open,
      cls("interaction-rail__entry--cue") <-- row.calls.cue.combineWith(open).map(_ && !_).distinct,
      aria.expanded <-- open, aria.controls := drawerId, htmlAttr("aria-description", StringAsIsCodec) <-- row.entry.tooltip,
      helper.createTooltip(row.entry.tooltip),
      child <-- row.entry.icon.distinct.map(_.element.amend(cls := "interaction-rail__icon")),
      span(cls := "interaction-rail__label", child.text <-- fullInfo.signals.textSignal(row.entry.label)),
      child.maybe <-- row.entry.badge.distinct.map(_.map(count => span(cls := "interaction-rail__badge", aria.hidden := true, count))),
      onPointerEnter.filter(byMouse).mapTo(Some(row.key)) --> hoverIntent,
      onPointerLeave.filter(byMouse).mapTo(None) --> hoverIntent,
      onClick --> (_ => toggle(row.key)))
  }

  private def drawer(row: InteractionRow): Element = {
    val columns = row.columns()
    div(idAttr := drawerId, cls := "interaction-drawer", role := "region", aria.label <-- fullInfo.signals.textSignal(row.entry.label),
      onPointerEnter.filter(byMouse).compose(_.sample(hovered.signal)) --> hoverIntent,
      onPointerLeave.filter(byMouse).mapTo(None) --> hoverIntent,
      div(cls := "interaction-drawer__row",
        div(cls := "interaction-drawer__column", columns.state),
        div(cls := "interaction-drawer__column", columns.complement),
        div(cls := "interaction-drawer__column", columns.action)))
  }

  lazy val element: Element =
    div(cls := "interaction-element-info", cls <-- progress.map(_.cssClass.getOrElse("")),
      cls("interaction-element-info--open") <-- shown.map(_.nonEmpty),
      hoverIntent.events.debounce(InteractionRail.hoverDelay) --> hovered,
      rows.map(row => row.calls.open --> (_ => pinned.update(_.orElse(Some(row.key))))),
      // The rail is at least as high as its entries without names (interaction-scaffolding.css).
      div(cls := "interaction-info__icons", styleAttr := s"--rail-rows: ${rows.size}", rows.map(entry)),
      child.maybe <-- shown.map(_.flatMap(key => rows.find(_.key == key)).map(drawer)))
}

object InteractionRail {
  /** How long, in ms, hovering waits before it opens or closes a row. */
  val hoverDelay = 150
}
