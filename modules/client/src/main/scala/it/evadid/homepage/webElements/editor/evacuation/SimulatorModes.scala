package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.workbook.content.SimulatorMode

/** The modes of an evacuation simulator as tabs above its drawing area, as Eva's language tabs: building and
  * simulating, or only the one `only` names ([[SimulatorMode]]), which shows no tabs, as a single language does. The
  * side tabs ([[EvacuationTab]]) follow the chosen mode.
  */
final class SimulatorModes(fullInfo: FullInfo, only: Option[SimulatorMode]) {
  /** The modes there are, in the order of their tabs. */
  val shown: Seq[SimulatorMode] = SimulatorMode.values.toSeq.filter(SimulatorMode.shows(only, _))

  private val current = Var(only.getOrElse(SimulatorMode.Build))

  /** The chosen mode: at first building, or the only one; the tabs choose it. */
  val chosen: Signal[SimulatorMode] = current.signal

  /** The mode chosen now. */
  def now(): SimulatorMode = current.now()

  private def icon(mode: SimulatorMode): UiIcon = mode match {
    case SimulatorMode.Build => UiIcon.Edit
    case SimulatorMode.Simulate => UiIcon.Run
  }

  private def text(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  /** The drawing area: the tabs of the modes above what `content` shows in the chosen one, created when it is chosen. */
  def area(content: SimulatorMode => Element): Element = {
    val tabs = shown.map(mode => mode -> HtmlTabElement.of(s"evacuation-mode-${mode.name}", icon(mode), text(s"evacuationMode$mode"), () => content(mode)))
    HtmlTabbedElement[Any, HtmlTabElement[Any]](Val(tabs.map(_._2)), (), chosen.map(mode => tabs.collectFirst { case (`mode`, tab) => tab }),
      tab => tabs.collectFirst { case (mode, `tab`) => mode }.foreach(current.set), text("evacuationModes"))
      .element(root = Seq(cls := "evacuation-modes"), onlyWithChoice = true)
  }

  /** The side tabs of the chosen mode among `contents`, each tab with what it shows. */
  def sideTabs(contents: (EvacuationTab, () => Element)*): Signal[Seq[HtmlTabElement[Any]]] = {
    val tabs = contents.filter((tab, _) => shown.contains(tab.part)).map((tab, content) => tab.part -> tab.of(fullInfo, content))
    chosen.map(mode => tabs.collect { case (part, tab) if part == mode => tab })
  }
}
