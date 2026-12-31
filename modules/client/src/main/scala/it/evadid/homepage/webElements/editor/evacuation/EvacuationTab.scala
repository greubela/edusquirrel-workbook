package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.webElements.editor.controls.EditorModes
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode

/** The side tabs of the evacuation simulators' editors ([[it.evadid.homepage.webElements.editor.abstractions.Editor.sideTabs]]),
  * holding their controls ([[it.evadid.homepage.webElements.editor.controls.SideTabControls]]). `part` is the mode
  * whose tabs a tab is among ([[EvacuationTab.modes]]).
  */
enum EvacuationTab(key: String, icon: UiIcon, val part: SimulatorMode) {
  /** Changing the floor or the network: tools, tiles, the selection. */
  case Edit extends EvacuationTab("evacuation-edit", UiIcon.Edit, SimulatorMode.Build)
  /** The scenario as a whole: presets, import and export, reset. */
  case Scenario extends EvacuationTab("evacuation-scenario", UiIcon.Source, SimulatorMode.Build)
  /** Playing and measuring runs. */
  case Simulate extends EvacuationTab("evacuation-simulate", UiIcon.Run, SimulatorMode.Simulate)

  /** This tab with `content`, created whenever the tab is selected. */
  def of(fullInfo: FullInfo, content: () => Element): HtmlTabElement[Any] =
    HtmlTabElement.of(key, icon, EvacuationTab.textOf(fullInfo, s"evacuationTab$this"), content)

  /** This tab with `content` among the side tabs of its mode ([[EditorModes.sideTabs]]). */
  def inMode(fullInfo: FullInfo, content: () => Element): (SimulatorMode, HtmlTabElement[Any]) = part -> of(fullInfo, content)
}

object EvacuationTab {
  /** The id of a text of the digital workbooks' language map, where the simulators' texts are. */
  def label(key: String): LanguageMapContentId = LanguageMapContentId(s"digitalWorkbooks/$key")

  /** A text of the digital workbooks' language map, as the simulators' controls show it. */
  def textOf(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(DigitalWorkbooks(key))

  /** The modes of an evacuation simulator, building and simulating ([[SimulatorMode]]), as tabs with their texts; `only`
    * shows only one of them.
    */
  def modes(fullInfo: FullInfo, only: Option[SimulatorMode]): EditorModes[SimulatorMode] = {
    val (first, others) = only.fold((SimulatorMode.Build, SimulatorMode.values.toSeq.filterNot(_ == SimulatorMode.Build)))(mode => (mode, Nil))
    EditorModes("evacuation", first, others, _.name, icon, mode => textOf(fullInfo, s"evacuationMode$mode"), textOf(fullInfo, "evacuationModes"))
  }

  private def icon(mode: SimulatorMode): UiIcon = mode match {
    case SimulatorMode.Build => UiIcon.Edit
    case SimulatorMode.Simulate => UiIcon.Run
  }
}
