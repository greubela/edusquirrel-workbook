package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowInteraction, EvacuationFlowScenario}

/** The whole flow simulator on `editor`'s answer: building it in `editor` and simulating it in [[EvacuationFlowPlayer]],
  * which plays the network as it is when it opens. `mode` shows only one of them ([[SimulatorMode]]); without one, a
  * button for each switches between them.
  */
final case class EvacuationFlowSimulator(fullInfo: FullInfo, interaction: EvacuationFlowInteraction, editor: EvacuationFlowEditor,
    mode: Option[SimulatorMode]) extends Editor[EvacuationFlowScenario] {
  override def answer: Var[EvacuationFlowScenario] = editor.answer

  private val shown = Var(mode.getOrElse(SimulatorMode.Build))

  override def getDomElement(): Element = div(cls := "evacuation-flow-simulator",
    when(mode.isEmpty)(div(cls := "evacuation-tools", role := "group",
      SimulatorMode.values.toSeq.map(option => button(typ := "button",
        text <-- fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuationFlow${option.toString}")),
        aria.pressed <-- shown.signal.map(current => (current == option).toString), onClick --> (_ => shown.set(option)))))),
    child <-- shown.signal.map {
      case SimulatorMode.Build => editor.getDomElement()
      case SimulatorMode.Simulate => EvacuationFlowPlayer(fullInfo, interaction, answer.now()).getDomElement()
    })

  override def dismissOnOutsideClick: Boolean = false
}
