package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.evacuation.evacuationFlow.graphic.panes.EvacuationAnimationDrawer
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.Playback
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowAnnotator, EvacuationFlowInteraction, EvacuationFlowResult, EvacuationFlowScenario}

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration.DurationInt

/** The flow scenario player: shows how `scenario`, the current answer of `interaction`, evacuates with the chosen
  * strategy. Its figures are that strategy's annotation ([[EvacuationFlowAnnotator]]), recorded or requested. The
  * animation plays the same simulation ([[EvacuationFlowResult.simulation]]); playback is not part of the answer.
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
  private val loop = Var(false)
  private val speed = Var(1)

  /** The chosen strategy's completed annotation of the scenario. */
  private val result: Signal[Option[EvacuationFlowResult]] =
    fullInfo.interactions.historySignal(interaction).combineWith(strategy.signal, arrived.signal).map((history, chosen, here) =>
      history.recordedAnnotation(format, scenario, Some(AnnotationRequest.SimulateFlow(chosen))).collect {
          case FeedbackRecord(_, _, FeedbackOutcome.Completed(value), _) => value
        }
        .orElse(here.get(chosen))).distinct
  /** The chosen strategy's simulation once it is ready. */
  private val shown: Signal[Option[(EvacuationFlowResult, EvacuationFlowSimulation)]] =
    result.combineWith(simulation.signal).map((value, run) => value.zip(run.filter((ran, _) => value.exists(_.strategy == ran)).map(_._2))).distinct


  private def seconds(ms: Long): String = f"${ms / 1000.0}%.1f"

  /** Shows `chosen`: gets its annotation, recorded or new, and simulates it for the animation. */
  private def choose(chosen: EvacuationFlowStrategy): Unit = {
    playback.pause()
    time.set(0)
    failed.set(None)
    // A recorded result of the strategy is reused (FeedbackControl.getOrCalculateAnnotation).
    fullInfo.interactions.feedback(interaction).getOrCalculateAnnotation(format, request = AnnotationRequest.SimulateFlow(chosen))
      .foreach(record => record.outcome match {
        case FeedbackOutcome.Completed(value) => arrived.update(_.updated(chosen, value))
        case FeedbackOutcome.Failed(failure, _) => failed.set(Some(failure.detail))
        case stopped: FeedbackOutcome.Stopped[?] => failed.set(Some(stopped.toString))
      })
    EvacuationFlowResult.simulation(scenario.graph, chosen).foreach(run => if (strategy.now() == chosen) simulation.set(Some(chosen -> run)))
  }

  /** Advances the animation by a tick at the chosen speed; at the end it starts over when looping, else stops. */
  private val playback = Playback[Option[(EvacuationFlowStrategy, EvacuationFlowSimulation)]](simulation.signal,
    Val(EvacuationFlowPlayer.tickMs.millis), _.exists((_, run) =>
      if (time.now() >= run.durationInMs && loop.now()) {
        time.set(0)
        true
      } else {
        time.set((time.now() + EvacuationFlowPlayer.tickMs * speed.now()).min(run.durationInMs))
        time.now() < run.durationInMs || loop.now()
      }))

  private def play(): Unit = simulation.now().foreach((_, run) => {
    if (time.now() >= run.durationInMs) time.set(0)
    playback.play()
  })

  private val ready: Signal[Boolean] = shown.map(_.isDefined)

  override def getDomElement(): Element = div(cls := "evacuation-editor evacuation-flow-player",
    strategy.signal --> (chosen => choose(chosen)),
    playback.binder,
    h2(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowPlayerTitle"))),
    div(cls := "evacuation-tools", role := "radiogroup", aria.label <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowStrategy")),
      EvacuationFlowStrategy.values.toSeq.map(option => label(cls := "evacuation-flow-checkbox",
        input(typ := "radio", nameAttr := s"${interaction.elementId}-strategy", checked <-- strategy.signal.map(_ == option),
          onChange.mapToChecked --> (isChecked => if (isChecked) strategy.set(option))),
        span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(option.textKey)))))),
    div(cls := "evacuation-tools",
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPlay")),
        disabled <-- ready.combineWith(playback.playing).map((isReady, isRunning) => !isReady || isRunning), onClick --> (_ => play())),
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPause")), disabled <-- playback.playing.map(!_), onClick --> (_ => playback.pause())),
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRestart")), disabled <-- ready.map(!_),
        onClick --> (_ => {
          playback.pause();
          time.set(0)
        })),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowPlaybackSpeed"))), select(value <-- speed.signal.map(_.toString),
        EvacuationFlowPlayer.speeds.map(factor => option(value := factor.toString, s"$factor×")),
        onChange.mapToValue --> (value => value.toIntOption.foreach(speed.set)))),
      label(cls := "evacuation-flow-checkbox", input(typ := "checkbox", checked <-- loop.signal, onChange.mapToChecked --> loop.writer),
        span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowLoop"))))),
    label(cls := "evacuation-flow-time", span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowTime"))),
      input(typ := "range", minAttr := "0", stepAttr := "10", disabled <-- ready.map(!_),
        maxAttr <-- shown.map(_.fold("0")(_._2.durationInMs.toString)), value <-- time.signal.map(_.toString),
        onInput.mapToValue --> (value => value.toLongOption.foreach(ms => {
          playback.pause();
          time.set(ms)
        })))),
    p(role := "status", aria.live := "polite", text <-- failed.signal.combineWith(shown).flatMapSwitch {
      case (Some(reason), _) => fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowFailed"), Seq(reason))
      case (None, None) => fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowComputing"))
      case (None, Some((value, _))) => fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowStatus")).combineWith(time.signal).map((template, ms) => template.filledIn(Seq(seconds(ms), seconds(value.durationInMs), value.evacuatedAt(ms).toString, value.people.toString, value.movementEvents.toString)))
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
