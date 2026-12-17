package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.evacuation.evacuationFlow.graphic.panes.EvacuationAnimationDrawer
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationStatus}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowAnnotator, EvacuationFlowInteraction, EvacuationFlowResult, EvacuationFlowScenario}

import scala.concurrent.ExecutionContext.Implicits.global

/** The flow scenario player: shows how `scenario`, the current answer of `interaction`, evacuates with the chosen
  * strategy. Its figures are that strategy's annotation ([[EvacuationFlowAnnotator]]): a recorded one is shown,
  * otherwise it is requested. The animation plays the same simulation ([[EvacuationFlowResult.simulation]]); playback
  * is not part of the answer.
  */
case class EvacuationFlowPlayer(fullInfo: FullInfo, interaction: EvacuationFlowInteraction, scenario: EvacuationFlowScenario)
    extends HtmlAppElement {

  private val format = AnnotationFormat.EvacuationFlowResultFormat
  private val strategy = Var(EvacuationFlowAnnotator.defaultStrategy)
  /** Results that arrived here, in case the history shows them later. */
  private val arrived = Var(Map.empty[EvacuationFlowStrategy, EvacuationFlowResult])
  private val failed = Var(Option.empty[String])
  private val simulation = Var(Option.empty[(EvacuationFlowStrategy, EvacuationFlowSimulation)])
  private val time = Var(0L)
  private val running = Var(false)
  private val loop = Var(false)
  private val speed = Var(1)

  /** The chosen strategy's completed annotation of the scenario. */
  private val result: Signal[Option[EvacuationFlowResult]] =
    fullInfo.interactions.historySignal(interaction).combineWith(strategy.signal, arrived.signal).map((history, chosen, here) =>
      history.completedAnnotation(format, scenario, _.strategy == chosen).filter(_.status == AnnotationStatus.Completed).map(_.value)
        .orElse(here.get(chosen))).distinct
  /** The chosen strategy's simulation once it is ready. */
  private val shown: Signal[Option[(EvacuationFlowResult, EvacuationFlowSimulation)]] =
    result.combineWith(simulation.signal).map((value, run) => value.zip(run.filter((ran, _) => value.exists(_.strategy == ran)).map(_._2))).distinct

  private def textFor(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(s"digitalWorkbooks/$key"))

  private def seconds(ms: Long): String = f"${ms / 1000.0}%.1f"

  /** Shows `chosen`: requests its annotation unless one is recorded, and simulates it for the animation. */
  private def choose(chosen: EvacuationFlowStrategy): Unit = {
    running.set(false)
    time.set(0)
    failed.set(None)
    val recorded = fullInfo.interactions.historySignal(interaction).now().completedAnnotation(format, scenario, _.strategy == chosen)
      .exists(_.status == AnnotationStatus.Completed)
    if (!recorded) fullInfo.interactions.feedback(interaction).getOrCalculateAnnotation(format, request = AnnotationRequest.SimulateFlow(chosen))
      .foreach(record => if (record.status == AnnotationStatus.Completed) arrived.update(_.updated(chosen, record.value))
        else failed.set(Some(record.status.toString)))
    EvacuationFlowResult.simulation(scenario.graph, chosen).foreach(run => if (strategy.now() == chosen) simulation.set(Some(chosen -> run)))
  }

  private def advance(ms: Long): Unit = simulation.now().foreach((_, run) =>
    if (time.now() >= run.durationInMs && loop.now()) time.set(0)
    else {
      time.set((time.now() + ms).min(run.durationInMs))
      if (time.now() >= run.durationInMs && !loop.now()) running.set(false)
    })

  private def play(): Unit = simulation.now().foreach((_, run) => {
    if (time.now() >= run.durationInMs) time.set(0)
    running.set(true)
  })

  private val ready: Signal[Boolean] = shown.map(_.isDefined)

  override def getDomElement(): Element = div(cls := "evacuation-editor evacuation-flow-player",
    strategy.signal --> (chosen => choose(chosen)),
    onUnmountCallback(_ => running.set(false)),
    running.signal.flatMapSwitch(isRunning => if (isRunning) EventStream.periodic(EvacuationFlowPlayer.tickMs) else EventStream.empty)
      --> (_ => advance(EvacuationFlowPlayer.tickMs * speed.now())),
    h2(text <-- textFor("evacuationFlowPlayerTitle")),
    div(cls := "evacuation-tools", role := "radiogroup", aria.label <-- textFor("evacuationFlowStrategy"),
      EvacuationFlowStrategy.values.toSeq.map(option => label(cls := "evacuation-flow-checkbox",
        input(typ := "radio", nameAttr := s"${interaction.elementId}-strategy", checked <-- strategy.signal.map(_ == option),
          onChange.mapToChecked --> (isChecked => if (isChecked) strategy.set(option))),
        span(text <-- textFor(option.textKey))))),
    div(cls := "evacuation-tools",
      button(typ := "button", text <-- textFor("evacuationPlay"),
        disabled <-- ready.combineWith(running.signal).map((isReady, isRunning) => !isReady || isRunning), onClick --> (_ => play())),
      button(typ := "button", text <-- textFor("evacuationPause"), disabled <-- running.signal.map(!_), onClick --> (_ => running.set(false))),
      button(typ := "button", text <-- textFor("evacuationRestart"), disabled <-- ready.map(!_),
        onClick --> (_ => { running.set(false); time.set(0) })),
      label(span(text <-- textFor("evacuationFlowPlaybackSpeed")), select(value <-- speed.signal.map(_.toString),
        EvacuationFlowPlayer.speeds.map(factor => option(value := factor.toString, s"$factor×")),
        onChange.mapToValue --> (value => value.toIntOption.foreach(speed.set)))),
      label(cls := "evacuation-flow-checkbox", input(typ := "checkbox", checked <-- loop.signal, onChange.mapToChecked --> loop.writer),
        span(text <-- textFor("evacuationFlowLoop")))),
    label(cls := "evacuation-flow-time", span(text <-- textFor("evacuationFlowTime")),
      input(typ := "range", minAttr := "0", stepAttr := "10", disabled <-- ready.map(!_),
        maxAttr <-- shown.map(_.fold("0")(_._2.durationInMs.toString)), value <-- time.signal.map(_.toString),
        onInput.mapToValue --> (value => value.toLongOption.foreach(ms => { running.set(false); time.set(ms) })))),
    p(role := "status", aria.live := "polite", text <-- failed.signal.combineWith(shown).flatMapSwitch {
      case (Some(reason), _) => textFor("evacuationFlowFailed").map(_.replace("{reason}", reason))
      case (None, None) => textFor("evacuationFlowComputing")
      case (None, Some((value, _))) => textFor("evacuationFlowStatus").combineWith(time.signal).map((template, ms) => template
        .replace("{time}", seconds(ms)).replace("{duration}", seconds(value.durationInMs))
        .replace("{evacuated}", value.evacuatedAt(ms).toString).replace("{people}", value.people.toString)
        .replace("{movements}", value.movementEvents.toString))
    }),
    div(cls := "evacuation-flow-main",
      EvacuationFlowCanvas(shown.combineWith(time.signal), _ => scenario, (canvas, value) => value match {
        case (Some((_, run)), ms) => EvacuationAnimationDrawer.getStandardDrawer(canvas).visualizeSituation(ms, run)
        case (None, _) => EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)
      })))

  override def dismissOnOutsideClick: Boolean = false
}

object EvacuationFlowPlayer {
  private val tickMs = 40
  private val speeds = List(1, 2, 5, 10)
}
