package it.evadid.homepage.webElements.editor.evacuation.grid.model

import it.evadid.evacuation.evacuationGrid.model.*

import it.evadid.core.datastructures.state.State
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.evacuationGrid.configuration.EvacuationGridConfig
import it.evadid.homepage.webElements.editor.evacuation.grid.configuration.EvacuationGridGraphicConfig
import it.evadid.homepage.webElements.editor.evacuation.grid.control.EvacuationGridControl
import it.evadid.evacuation.evacuationGrid.io.{FloorMapTransformer, ScenarioCache}

import it.evadid.evacuation.core.datastructures.matrix.{Matrix, MatrixDimension}
import it.evadid.workbook.interactions.evacuation.EvacuationFloorPlan

import scala.concurrent.{ExecutionContext, ExecutionContextExecutor}

case class ProgramState(cache: ScenarioCache, spriteMap: State[EvaSpriteMap], floorMap: State[EvaFloorMap], config: EvacuationGridConfig, graphicConfig: EvacuationGridGraphicConfig) {

  private implicit val context: ExecutionContextExecutor = ExecutionContext.global

  def setScenario(sid: SpriteMapResourceIdentifier, sm: EvaSpriteMap, fm: EvaFloorMap): Unit = {

    graphicConfig.spriteMapProperty.set(sid)

    spriteMap.set(sm)
    floorMap.set(fm)
    EvacuationGridControl.adjustSpriteSize()
    EvacuationGridControl.reload()
  }

  def setScenario(scenarioString: String): Unit = {
    val (sidO, spriteMapF, floorMapF) = cache.loadScenario(scenarioString)
    spriteMapF.onComplete(sm => floorMapF.onComplete(fm => sidO.foreach(sid => {
      setScenario(sid, sm.get, fm.get)
    })))
  }

  def changeSpriteMap(id: SpriteMapResourceIdentifier): Unit = {
    val sm = cache.loadSpriteMap(id)
    sm.onComplete(newSpriteMap =>
      if (id.layout == spriteMap.now().id.layout) spriteMap.set(newSpriteMap.get)
      else {
        val newFloor = FloorMapTransformer.basicTransform(spriteMap.now(), newSpriteMap.get, floorMap.now())
        setScenario(id, newSpriteMap.get, newFloor)
      })
  }

}

object ProgramState {

  /** Starts on an empty floor until the application loads its first scenario. */
  val instance: ProgramState = {
    val sprites = EvaSpriteMaps.load(EvacuationFloorPlan.defaultSpriteMap).get
    val emptyFloor = EvaFloorMap(Matrix(MatrixDimension(1, 1), List(sprites.defaultEmpty)), Set.empty)
    new ProgramState(ScenarioCache.instance, State(sprites), State(emptyFloor), new EvacuationGridConfig(), new EvacuationGridGraphicConfig())
  }

}
