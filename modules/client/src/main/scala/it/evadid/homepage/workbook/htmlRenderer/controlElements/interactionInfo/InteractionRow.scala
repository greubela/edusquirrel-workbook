package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.WorkbookLabel

/** One area of an interaction ([[InteractionRows]]): how the rail beside the interaction and a side tab show it
  * ([[InteractionRow.Entry]]), opened below the interaction ([[InteractionRail]]) its [[InteractionRow.Columns]], and
  * what it asks of the rail ([[InteractionRow.Calls]]). `key` tells the rows of one interaction apart. The columns are
  * built when the row opens, so a closed row costs only its rail entry.
  */
final case class InteractionRow(key: String, entry: InteractionRow.Entry, columns: () => InteractionRow.Columns,
    calls: InteractionRow.Calls = InteractionRow.Calls())

object InteractionRow {
  /** A row as an entry of the rail or a side tab: its `icon`, its short name (`label`), what hovering it says
    * (`tooltip`) and, where it has one, a [[Badge]] at its corner.
    */
  final case class Entry(icon: Signal[UiIcon], label: LanguageMapContentId, tooltip: Signal[String],
      badge: Signal[Option[Badge]] = Val(None))

  /** A short mark at an entry's corner: how many of something there are, or that an AI judged the row (the AI badge,
    * as at an AI hint). The entry's tooltip says what it means; the mark itself is hidden from assistive technology.
    */
  enum Badge {
    case Count(count: Int)
    case Ai
  }

  object Badge {
    /** The badge of `entry` where it has one; `text` reads a label. */
    def of(entry: Entry, text: LanguageMapContentId => Signal[String]): Modifier[HtmlElement] =
      child.maybe <-- entry.badge.distinct.map(_.map {
        case Count(count) => span(cls := "interaction-rail__badge", aria.hidden := true, count.toString)
        case Ai => span(cls := "interaction-rail__badge ai-badge", aria.hidden := true, child.text <-- text(WorkbookLabel.FeedbackPanel("AiBadge")))
      })
  }

  /** What a row asks of the rail: to `open` now, such as when a check the user asked for ended (an event), and to be
    * noticed while `cue` holds, such as when an answer waits for a check (a state).
    */
  final case class Calls(open: EventStream[Unit] = EventStream.empty, cue: Signal[Boolean] = Val(false))

  /** An open row: what the area's state is, what complements it, and what can be done. */
  final case class Columns(state: Modifier[HtmlElement], complement: Modifier[HtmlElement], action: Modifier[HtmlElement])
}
