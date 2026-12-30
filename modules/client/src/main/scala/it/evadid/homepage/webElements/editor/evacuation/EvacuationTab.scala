package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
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
  /** The help tab's content: `paragraphs`, texts of the digital workbooks' language map, each with its values. */
  def help(fullInfo: FullInfo, paragraphs: (String, Seq[String])*): Element =
    div(cls := "evacuation-panel", paragraphs.map((key, values) => p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key), values))))
}
