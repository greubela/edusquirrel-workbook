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
  * the editors show only their drawing area and keep every control in these tabs. `part` is the mode whose tabs a tab
  * is among ([[SimulatorModes]]).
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
    HtmlTabElement.of(key, icon, fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuationTab$this")), content)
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

  /** Captioned controls as a table: each caption beside its control. A field's caption is its label; a group of choice
    * buttons ([[choices]]) is named by its caption instead, as a label would pass its clicks on to the first button.
    */
  def fields(rows: (Signal[String], HtmlElement | Choices)*): Element =
    div(cls := "evacuation-fields", rows.map {
      case (caption, Choices(buttons)) => div(role := "group", aria.label <-- caption, span(text <-- caption), div(cls := "evacuation-choices", buttons))
      case (caption, control: HtmlElement @unchecked) => label(span(text <-- caption), control)
    })

  /** A row of buttons, outlined as Eva's toolbar and console buttons are (`eva-editor__segments`); a pressed one is
    * accented.
    */
  def tools(content: Modifier[HtmlElement]*): Element = div(cls := "evacuation-tools eva-editor__segments", role := "toolbar", content)

  /** A button of [[tools]] showing `icon` before `caption`. */
  def iconButton(icon: UiIcon, caption: Signal[String], content: Modifier[HtmlElement]*): HtmlElement =
    button(typ := "button", icon.element, span(text <-- caption), content)

  /** Buttons that change the state of a run, as icons named by their titles in the look of the answer's history
    * ([[it.evadid.homepage.webElements.editor.AnswerHistory.buttons]]), grouped under `label`.
    */
  def states(label: Signal[String], buttons: HtmlElement*): HtmlElement =
    div(cls := "answer-history", role := "group", aria.label <-- label, buttons)

  /** One of the [[states]] buttons. */
  def stateButton(icon: UiIcon, caption: Signal[String], content: Modifier[HtmlElement]*): HtmlElement =
    button(typ := "button", title <-- caption, aria.label <-- caption, icon.element, content)

  /** Choice buttons side by side, one of them chosen, as a row of [[fields]]. */
  final case class Choices(buttons: Seq[HtmlElement])

}
