package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlTabElement
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}
import it.evadid.workbook.content.SimulatorMode
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationFlowScenario}

/** The flow simulator on `answer`: building the network ([[EvacuationFlowEditing]], with the Edit and Scenario tabs) and
  * simulating it ([[EvacuationFlowPlayer]], with the Simulate tab), the two modes of the drawing area
  * ([[EvacuationTab.modes]]; `mode` shows only one of them). Simulating prepares the player of the network as it is then,
  * and again whenever the network changes.
  */
final case class EvacuationFlowSimulator(fullInfo: FullInfo, interaction: EvacuationFlowInteraction, answer: Var[EvacuationFlowScenario],
    reset: AnswerReset, mode: Option[SimulatorMode]) extends Editor[EvacuationFlowScenario] {
  private val modes = EvacuationTab.modes(fullInfo, mode)
  private val config = fullInfo.homepage.evacuationConfig
  private val editing = EvacuationFlowEditing(fullInfo, answer, reset)

  /** The player of the network as it was prepared; none while building. */
  private val player = Var(Option.empty[EvacuationFlowPlayer])

  private def prepare(): Unit = player.set(Option.when(modes.chosen.now() == SimulatorMode.Simulate)(
    EvacuationFlowPlayer(fullInfo, interaction, answer.now(), config)))

  override def getDomElement(): Element = div(cls := "editor-drawing-area",
    answer.signal.changes --> (_ => prepare()),
    modes.chosen.distinct --> (_ => prepare()),
    modes.area {
      case SimulatorMode.Build => editing.canvas
      case SimulatorMode.Simulate => div(child.maybe <-- player.signal.map(_.map(_.canvas)))
    })

  /** The Simulate tab: playing the prepared network. The strategy is the user's setting, chosen in the settings tab. */
  private def simulation: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardRun"), child.maybe <-- player.signal.map(_.map(_.controls))))

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = modes.sideTabs(
    EvacuationTab.Edit.inMode(fullInfo, () => editing.controls),
    EvacuationTab.Scenario.inMode(fullInfo, () => editing.scenario),
    EvacuationTab.Simulate.inMode(fullInfo, () => simulation))

  override def settings: Option[EditorSettings] = Some(EditorSettings.Evacuation(config))

  override def dismissOnOutsideClick: Boolean = false
}
