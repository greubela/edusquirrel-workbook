package it.evadid.workbook.session.user

import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.interactions.evacuation.EvacuationFlowAnnotator
import upickle.default.ReadWriter

/** Everything configurable in the evacuation simulators' editors: how fast they play a run (`playbackSpeed`, a factor of
  * [[EvacuationEditorConfig.speeds]]), whether the flow player starts over at the end (`loop`), the strategy the
  * flow player shows first (`strategy`), and the sprite maps floors are drawn with (`spriteMaps`, at most one per layout;
  * for a layout without one, the [[SpriteMapResourceIdentifier.fitting]] one). It is part of the user's [[UserConfig]], so it stays the
  * same across exercises and is saved with the profile; the editors observe and change it through a view of the page's user
  * (`HomepageControl.evacuationConfig`). What a run measures (neighbourhood, walking speed) and the floor's layout are part
  * of the answer, not of this configuration, so that recorded runs stay comparable.
  */
final case class EvacuationEditorConfig(
    playbackSpeed: Int = 1,
    loop: Boolean = false,
    strategy: EvacuationFlowStrategy = EvacuationFlowAnnotator.defaultStrategy,
    spriteMaps: Set[SpriteMapResourceIdentifier] = Set.empty
) derives ReadWriter {

  /** The sprite map chosen for `layout`, if one is. */
  def spriteMapOf(layout: String): Option[SpriteMapResourceIdentifier] = spriteMaps.find(_.layout == layout)

  /** Chooses `spriteMap` for `layout`, or none; a sprite map of another layout chooses none. */
  def withSpriteMap(layout: String, spriteMap: Option[SpriteMapResourceIdentifier]): EvacuationEditorConfig =
    copy(spriteMaps = spriteMaps.filterNot(_.layout == layout) ++ spriteMap.filter(_.layout == layout))
}

object EvacuationEditorConfig {
  val Default: EvacuationEditorConfig = EvacuationEditorConfig()

  /** The playback speeds offered, as factors of the normal speed. */
  val speeds: Seq[Int] = List(1, 2, 5, 10)
}
