package it.evadid.workbook.session.user

import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.interactions.evacuation.EvacuationFlowAnnotator
import upickle.default.ReadWriter

/** Everything configurable in the evacuation simulators' editors: how fast they play a run (`playbackSpeed`, a factor of
  * [[EvacuationEditorConfig.speeds]]), whether the flow player starts over at the end (`loop`), and the strategy the
  * flow player shows first (`strategy`). It is part of the user's [[UserConfig]], so it stays the same across exercises
  * and is saved with the profile; the editors observe and change it through a view of the page's user
  * (`HomepageControl.evacuationConfig`). What a run measures (neighbourhood, walking speed) is part of the answer,
  * not of this configuration, so that recorded runs stay comparable.
  */
final case class EvacuationEditorConfig(
    playbackSpeed: Int = 1,
    loop: Boolean = false,
    strategy: EvacuationFlowStrategy = EvacuationFlowAnnotator.defaultStrategy
) derives ReadWriter

object EvacuationEditorConfig {
  val Default: EvacuationEditorConfig = EvacuationEditorConfig()

  /** The playback speeds offered, as factors of the normal speed. */
  val speeds: Seq[Int] = List(1, 2, 5, 10)
}
