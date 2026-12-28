package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.UiIcon

/** One area of an interaction ([[InteractionRows]]): in the rail beside the interaction its `icon`, its short name
  * (`label`), what hovering it says (`tooltip`) and, where it has one, a short count (`badge`); opened below the
  * interaction ([[InteractionRail]]) its [[InteractionRow.Columns]]. `key` tells the rows of one interaction apart. The
  * columns are built when the row opens, so a closed row costs only its rail entry. `attention` asks the rail to open
  * the row, such as a check the user asked for that ended.
  */
final case class InteractionRow(key: String, icon: Signal[UiIcon], label: LanguageMapContentId, tooltip: Signal[String],
    badge: Signal[Option[String]], columns: () => InteractionRow.Columns, attention: EventStream[Unit] = EventStream.empty)

object InteractionRow {
  /** An open row: what the area's state is, what complements it, and what can be done. */
  final case class Columns(state: Modifier[HtmlElement], complement: Modifier[HtmlElement], action: Modifier[HtmlElement])
}
