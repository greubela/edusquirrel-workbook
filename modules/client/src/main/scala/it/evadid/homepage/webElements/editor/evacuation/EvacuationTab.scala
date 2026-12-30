package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode

/** The side tabs of the evacuation simulators' editors ([[it.evadid.homepage.webElements.editor.abstractions.Editor.sideTabs]]):
  * the editors show only their drawing area and keep every control in these tabs. `part` is what a tab serves; a
  * [[SimulatorMode]] shows only the tabs of its part, and help always.
  */
enum EvacuationTab(key: String, icon: UiIcon, part: Option[SimulatorMode]) {
  /** Changing the floor or the network: tools, tiles, the selection. */
  case Edit extends EvacuationTab("evacuation-edit", UiIcon.Edit, Some(SimulatorMode.Build))
  /** The scenario as a whole: presets, import and export, reset. */
  case Scenario extends EvacuationTab("evacuation-scenario", UiIcon.Source, Some(SimulatorMode.Build))
  /** Preparing, playing and measuring runs. */
  case Simulate extends EvacuationTab("evacuation-simulate", UiIcon.Run, Some(SimulatorMode.Simulate))
  /** What the editor does and which model it simulates. */
  case Help extends EvacuationTab("evacuation-help", UiIcon.Help, None)

  /** This tab in `mode`, with `content`; none where `mode` does not show it. */
  def in(fullInfo: FullInfo, mode: Option[SimulatorMode])(content: => Element): Option[HtmlTabElement[Any]] =
    Option.when(part.forall(SimulatorMode.shows(mode, _)))(
      HtmlTabElement.of(key, icon, fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuationTab$this")), () => content))
}

object EvacuationTab {
  /** A text of the digital workbooks' language map, as the simulators' controls show it. */
  def textOf(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(DigitalWorkbooks(key))

  /** A group of a tab's controls: a collapsible card titled with `key`, a text of the digital workbooks' language map,
    * as the task's tab shows its cards ([[ElementCard]]).
    */
  def card(fullInfo: FullInfo, key: String, content: Modifier[HtmlElement]*): Element =
    ElementCard(fullInfo, WorkbookContent(LanguageMapContentId(s"digitalWorkbooks/$key")), div(cls := "evacuation-card", content),
      collapsible = true).getDomElement()

  /** Captioned controls as a table: each caption beside its control. */
  def fields(rows: (Signal[String], HtmlElement)*): Element =
    div(cls := "evacuation-fields", rows.map((caption, control) => label(span(text <-- caption), control)))

  /** The help tab's content: `paragraphs`, texts of the digital workbooks' language map, each with its values. */
  def help(fullInfo: FullInfo, paragraphs: (String, Seq[String])*): Element =
    div(cls := "evacuation-panel", paragraphs.map((key, values) => p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key), values))))
}
