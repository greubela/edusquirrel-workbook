package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlTabElement
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.homepage.webElements.editor.config.EvacuationEditorConfigVars.strategyVar
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationFlowScenario}

/** The flow simulator on `answer`: building the network ([[EvacuationFlowEditing]], in the Edit and Scenario tabs) and
  * simulating it ([[EvacuationFlowPlayer]], prepared in the Simulate tab from the network as it is then). The drawing
  * area shows the network being built, or the prepared player until the network changes or building is chosen again.
  * `mode` shows only one of them ([[SimulatorMode]]); simulating alone shows the player at once.
  */
final case class EvacuationFlowSimulator(fullInfo: FullInfo, interaction: EvacuationFlowInteraction, answer: Var[EvacuationFlowScenario],
    reset: AnswerReset, mode: Option[SimulatorMode]) extends Editor[EvacuationFlowScenario] {
  private val building = SimulatorMode.shows(mode, SimulatorMode.Build)
  private val config = fullInfo.homepage.evacuationConfig
  private val editing = EvacuationFlowEditing(fullInfo, answer, reset)

  private def prepared: EvacuationFlowPlayer = EvacuationFlowPlayer(fullInfo, interaction, answer.now(), config)

  /** The player of the network as it was prepared; none while building. */
  private val player = Var(Option.unless(building)(prepared))

  private def t(key: String): Signal[String] = fullInfo.signals.textSignal(DigitalWorkbooks(key))

  override def getDomElement(): Element = div(cls := "evacuation-editor",
    answer.signal.changes --> (_ => player.set(Option.unless(building)(prepared))),
    child <-- player.signal.map(_.fold(editing.canvas)(_.canvas)))

  /** The Simulate tab, in cards: the strategy, and preparing, playing and going back to building. */
  private def simulation: Element = div(cls := "evacuation-panel",
    EvacuationTab.card(fullInfo, "evacuationFlowStrategy", div(cls := "evacuation-tools", role := "radiogroup",
      aria.label <-- t("evacuationFlowStrategy"),
      EvacuationFlowStrategy.values.toSeq.map(option => label(cls := "evacuation-flow-checkbox",
        input(typ := "radio", nameAttr := s"${interaction.elementId}-strategy", checked <-- config.strategyVar.signal.map(_ == option),
          onChange.mapToChecked --> (isChecked => if (isChecked) config.strategyVar.set(option))),
        span(text <-- t(option.textKey)))))),
    EvacuationTab.card(fullInfo, "evacuationCardRun",
      when(building)(div(cls := "evacuation-tools",
        button(typ := "button", text <-- t("evacuationPrepare"), onClick --> (_ => player.set(Some(prepared)))),
        button(typ := "button", text <-- t("evacuationFlowEditNetwork"), disabled <-- player.signal.map(_.isEmpty), onClick --> (_ => player.set(None))))),
      child.maybe <-- player.signal.map(_.map(_.controls))))

  override def sideTabs: Seq[HtmlTabElement[Any]] = Seq(
    EvacuationTab.Edit.in(fullInfo, mode)(editing.controls),
    EvacuationTab.Scenario.in(fullInfo, mode)(editing.scenario),
    EvacuationTab.Simulate.in(fullInfo, mode)(simulation),
    EvacuationTab.Help.in(fullInfo, mode)(EvacuationTab.help(fullInfo, "evacuationFlowEditorHelp" -> Nil))).flatten

  override def settings: Option[EditorSettings] = Some(EditorSettings.Evacuation(config))

  override def dismissOnOutsideClick: Boolean = false
}
