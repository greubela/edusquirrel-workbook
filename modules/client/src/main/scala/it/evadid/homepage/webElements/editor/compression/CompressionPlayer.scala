package it.evadid.homepage.webElements.editor.compression

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.player.PlayerConfig
import it.evadid.homepage.webElements.basic.StepPlayer
import it.evadid.workbook.interactions.compression.{CompressionExperiment, SteppedExperiment}

/** The [[StepPlayer]] of an experiment that runs step by step: its position is the answer's step. */
object CompressionPlayer {
  /** Plays `answer` as `config` says; an answer without steps stays as it is. */
  def apply(answer: Var[CompressionExperiment], config: Signal[PlayerConfig]): StepPlayer = {
    def stepped(read: SteppedExperiment => Int): Signal[Int] = answer.signal.map {
      case experiment: SteppedExperiment => read(experiment)
      case _ => 0
    }.distinct

    StepPlayer(stepped(_.step), stepped(_.lastStep), Observer(step => answer.now() match {
      case experiment: SteppedExperiment => answer.set(experiment.at(step))
      case _ => ()
    }), config)
  }
}
