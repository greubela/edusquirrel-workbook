package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.Playback
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.EvacuationMetaData
import it.evadid.evacuation.evacuationGrid.configuration.ui.ShowMovementOption
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes.ScenarioPlayerMode
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.workbook.interactions.evacuation.*

import scala.concurrent.duration.DurationInt

/** Playback delegates state navigation to evacuationGrid; playing steps every 350 ms divided by `speed`, the factor of
  * the user's playback speed ([[timer]], mounted by the editor).
  */
class EvacuationPlayback(speed: Signal[Int]) {
  val floor = Var(EvacuationFloorPlan.empty().floorMap)
  val step = Var(0)
  val ready = Var(false)
  val atEnd = Var(false)
  val run = Var(Option.empty[EvacuationRun])
  private val player = Var(Option.empty[ScenarioPlayerMode])

  val timer: Playback[Option[ScenarioPlayerMode]] = Playback(player.signal, speed.map(factor => 350.millis / factor.max(1)), _.exists { _ =>
    advance()
    !atEnd.now()
  })

  def pause(): Unit = timer.pause()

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
      // The mode reports its own state: preparing may run inside a transaction, where `player` still holds the old mode.
      lazy val mode: ScenarioPlayerMode = ScenarioPlayerMode(value.floor.floorMap, prepared.simulation,
        EvacuationMetaData(prepared.simulation, 0, prepared.neighbourhood.name, EvacuationRun.strategyName),
        next => {
          floor.set(next)
          step.set(prepared.stepsUntil(mode.currentStateIndex))
          atEnd.set(prepared.isLastState(mode.currentStateIndex))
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

  def play(): Unit = if (ready.now() && !atEnd.now()) timer.play()

  def measurement(label: String): EvacuationMeasurement = {
    require(ready.now() && atEnd.now(), "Finish playback before recording the run")
    run.now().get.measurement(label)
  }
}
