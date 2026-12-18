package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.EvacuationMetaData
import it.evadid.evacuation.evacuationGrid.configuration.ui.ShowMovementOption
import it.evadid.evacuation.evacuationGrid.control.modes.ScenarioPlayerMode
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.workbook.interactions.evacuation.*

/** Playback delegates state navigation to evacuationGrid. Scheduler injection makes cancellation testable. */
class EvacuationPlayback(schedule: (() => Unit) => (() => Unit)) {
  val floor = Var(EvacuationFloorPlan.empty().floorMap)
  val step = Var(0)
  val ready = Var(false)
  val running = Var(false)
  val atEnd = Var(false)
  val run = Var(Option.empty[EvacuationRun])
  private val player = Var(Option.empty[ScenarioPlayerMode])
  private val cancelScheduled = Var[() => Unit](() => ())
  /** Ticks of an earlier run see a newer generation and stop. */
  private val generation = Var(0)

  def pause(): Unit = {
    generation.update(_ + 1)
    cancelScheduled.now()()
    cancelScheduled.set(() => ())
    running.set(false)
  }

  def clear(): Unit = {
    pause();
    player.set(None);
    ready.set(false);
    atEnd.set(false);
    run.set(None);
    step.set(0)
  }

  /** Prepares playing `value`'s run ([[EvacuationRun.of]]); false if its floor exceeds the simulation budget. */
  def prepare(value: EvacuationExperiment): Boolean = {
    clear()
    EvacuationRun.of(value).exists { prepared =>
      run.set(Some(prepared))
      val mode = ScenarioPlayerMode(value.floor.floorMap, prepared.simulation,
        EvacuationMetaData(prepared.simulation, 0, prepared.neighbourhood.name, EvacuationRun.strategyName),
        next => player.now().foreach { current =>
          floor.set(next)
          step.set(prepared.stepsUntil(current.currentStateIndex))
          atEnd.set(prepared.isLastState(current.currentStateIndex))
        },
        () => false, () => ShowMovementOption.SHOW_NO_MOVEMENTS, () => (), () => ())
      player.set(Some(mode))
      ready.set(true)
      mode.changeStatus(_ => 0)
      true
    }
  }

  def next(): Unit = {
    pause();
    advance()
  }

  private def advance(): Unit = player.now().foreach(mode => mode.changeStatus(mode.evacuationSimulation.nextStep))

  def previous(): Unit = {
    pause();
    player.now().foreach(mode => mode.changeStatus(mode.evacuationSimulation.previousStep))
  }

  def reset(): Unit = {
    pause();
    player.now().foreach(_.changeStatus(_ => 0))
  }

  def play(): Unit = if (ready.now() && !atEnd.now() && !running.now()) {
    running.set(true)
    val token = generation.now()

    def tick(): Unit = if (token == generation.now() && running.now()) {
      advance()
      if (atEnd.now()) pause() else cancelScheduled.set(schedule(() => tick()))
    }

    cancelScheduled.set(schedule(() => tick()))
  }

  def measurement(label: String): EvacuationMeasurement = {
    require(ready.now() && atEnd.now(), "Finish playback before recording the run")
    run.now().get.measurement(label)
  }
}
