package it.evadid.evacuation.evacuationGrid.io

import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.{ExecutionContext, Future}

/** Decoded floor maps of evacuation scenarios, each loaded once by an [[EvaDataCache]]; sprite maps come from [[EvaSpriteMaps]]. */
class ScenarioCache(resourceRoot: String) {

  private val floorMaps = EvaDataCache[(String, EvaSpriteMap), EvaFloorMap](ConsoleLogger("ScenarioFloorMaps"),
    SyncCacheFunction(key => FloorMapIO(key._2).deserialize(key._1)))

  def loadScenario(str: String): (Option[SpriteMapResourceIdentifier], Future[EvaSpriteMap], Future[EvaFloorMap]) = {
    val spriteMap = FloorMapIO.spriteMapOf(str, resourceRoot)
    (spriteMap.toOption.map(_.id), Future.fromTry(spriteMap), Future.fromTry(spriteMap).flatMap(loadFloorMap(str, _))(using ExecutionContext.global))
  }

  def loadSpriteMap(id: SpriteMapResourceIdentifier): Future[EvaSpriteMap] = Future.fromTry(EvaSpriteMaps.load(id, resourceRoot))

  def loadFloorMap(str: String, spriteMap: EvaSpriteMap): Future[EvaFloorMap] = floorMaps.loadAsFuture((str, spriteMap))(using ExecutionContext.global)

  def loadSpriteMapByName(str: String, size: Int): Future[EvaSpriteMap] = loadSpriteMap(SpriteMapResourceIdentifier.getFrom(str, size).get)

}

object ScenarioCache {

  /** The standalone application's scenarios, with evacuationGrid's resources next to its page. */
  val instance = new ScenarioCache("./")

}
