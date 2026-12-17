package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.ClosestGoalStrategy
import it.evadid.evacuation.evacuationFlow.graphic.panes.EvacuationAnimationDrawer
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

/** evacuationFlow's scenario player: simulates `graph` with evacuationFlow's closest-goal flow strategy and plays the evacuation over time.
  * Playback is not part of the answer. */
case class EvacuationFlowPlayer(fullInfo: FullInfo, graph: EvaGraphModel) extends HtmlAppElement {

  private val simulation = Var(Option.empty[EvacuationFlowSimulation])
  private val time = Var(0L)
  private val running = Var(false)
  private val speed = Var(1)

  private def textFor(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(s"digitalWorkbooks/$key"))

  private def seconds(ms: Long): String = f"${ms / 1000.0}%.1f"

  private def advance(ms: Long): Unit = simulation.now().foreach(run => {
    time.set((time.now() + ms).min(run.durationInMs))
    if (time.now() >= run.durationInMs) running.set(false)
  })

  private def play(): Unit = simulation.now().foreach(run => {
    if (time.now() >= run.durationInMs) time.set(0)
    running.set(true)
  })

  override def getDomElement(): Element = div(cls := "evacuation-editor evacuation-flow-player",
    onMountCallback(_ => Future(EvacuationFlowSimulation.simulateEvacuation(graph, ClosestGoalStrategy)).foreach(run => simulation.set(Some(run)))),
    onUnmountCallback(_ => running.set(false)),
    running.signal.flatMapSwitch(isRunning => if (isRunning) EventStream.periodic(EvacuationFlowPlayer.tickMs) else EventStream.empty)
      --> (_ => advance(EvacuationFlowPlayer.tickMs * speed.now())),
    h2(text <-- textFor("evacuationFlowPlayerTitle")),
    div(cls := "evacuation-tools",
      button(typ := "button", text <-- textFor("evacuationPlay"),
        disabled <-- simulation.signal.combineWith(running.signal).map((run, isRunning) => run.isEmpty || isRunning), onClick --> (_ => play())),
      button(typ := "button", text <-- textFor("evacuationPause"), disabled <-- running.signal.map(!_), onClick --> (_ => running.set(false))),
      button(typ := "button", text <-- textFor("evacuationRestart"), disabled <-- simulation.signal.map(_.isEmpty),
        onClick --> (_ => { running.set(false); time.set(0) })),
      label(span(text <-- textFor("evacuationFlowPlaybackSpeed")), select(value <-- speed.signal.map(_.toString),
        EvacuationFlowPlayer.speeds.map(factor => option(value := factor.toString, s"$factor×")),
        onChange.mapToValue --> (value => value.toIntOption.foreach(speed.set))))),
    label(cls := "evacuation-flow-time", span(text <-- textFor("evacuationFlowTime")),
      input(typ := "range", minAttr := "0", stepAttr := "10", disabled <-- simulation.signal.map(_.isEmpty),
        maxAttr <-- simulation.signal.map(_.fold("0")(_.durationInMs.toString)), value <-- time.signal.map(_.toString),
        onInput.mapToValue --> (value => value.toLongOption.foreach(ms => { running.set(false); time.set(ms) })))),
    p(role := "status", aria.live := "polite", text <-- simulation.signal.flatMapSwitch {
      case None => textFor("evacuationFlowComputing")
      case Some(run) => textFor("evacuationFlowStatus").combineWith(time.signal).map((template, ms) => template
        .replace("{time}", seconds(ms)).replace("{duration}", seconds(run.durationInMs))
        .replace("{evacuated}", run.evacuatedAt(ms).toString).replace("{people}", graph.peopleCount.toString))
    }),
    div(cls := "evacuation-flow-main",
      EvacuationFlowCanvas(simulation.signal.combineWith(time.signal), (canvas, value) => value match {
        case (Some(run), ms) => EvacuationAnimationDrawer.getStandardDrawer(canvas).visualizeSituation(ms, run)
        case (None, _) => EvacuationFlowCanvas.drawGraph(canvas, graph)
      })))

  override def dismissOnOutsideClick: Boolean = false
}

object EvacuationFlowPlayer {
  private val tickMs = 40
  private val speeds = List(1, 2, 5, 10)
}
