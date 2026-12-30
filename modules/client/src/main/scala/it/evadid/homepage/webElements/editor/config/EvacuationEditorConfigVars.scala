package it.evadid.homepage.webElements.editor.config

import com.raquo.laminar.api.L.*
import it.evadid.evacuation.core.graphic.spritemap.SpriteMapResourceIdentifier
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.session.user.EvacuationEditorConfig

/** Views of one part of an [[EvacuationEditorConfig]] Var; writing them updates the configuration. */
object EvacuationEditorConfigVars {
  extension (config: Var[EvacuationEditorConfig]) {
    def playbackSpeedVar: Var[Int] = config.zoomLazy(_.playbackSpeed)((current, speed) => current.copy(playbackSpeed = speed))
    def loopVar: Var[Boolean] = config.zoomLazy(_.loop)((current, loop) => current.copy(loop = loop))
    def strategyVar: Var[EvacuationFlowStrategy] = config.zoomLazy(_.strategy)((current, strategy) => current.copy(strategy = strategy))
    def spriteMapVar(layout: String): Var[Option[SpriteMapResourceIdentifier]] =
      config.zoomLazy(_.spriteMapOf(layout))((current, spriteMap) => current.withSpriteMap(layout, spriteMap))
  }
}
