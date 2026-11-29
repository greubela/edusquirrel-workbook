package it.evadid.evacuation.eva2.io

import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, SpriteMap, SpriteMapResourceIdentifier}
import it.evadid.evacuation.core.io.util.{LocalResourceReader, ResourceReader}
import it.evadid.evacuation.eva2.model.EvaFloorMap

import it.evadid.core.datastructures.storage.AsyncDataCache
import it.evadid.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.{ExecutionContext, Future}

/** Sprite maps and decoded floor maps of evacuation scenarios, each loaded once by an [[AsyncDataCache]]. */
class ScenarioCache(resourceReader: ResourceReader) {

  private val spriteMaps = new AsyncDataCache[SpriteMapResourceIdentifier, EvaSpriteMap](ConsoleLogger("ScenarioSpriteMaps")) {
    override protected def executeLoading(id: SpriteMapResourceIdentifier)(ec: ExecutionContext): Future[EvaSpriteMap] =
      SpriteMapResourceLoader.loadSpriteMap(id)(using resourceReader)
    override protected def formatInputForLogging(id: SpriteMapResourceIdentifier): String = id.toString
    override protected def formatOutputForLogging(map: EvaSpriteMap): String = "sprite map"
  }

  private val floorMaps = new AsyncDataCache[(String, EvaSpriteMap), EvaFloorMap](ConsoleLogger("ScenarioFloorMaps")) {
    override protected def executeLoading(key: (String, EvaSpriteMap))(ec: ExecutionContext): Future[EvaFloorMap] =
      Future(FloorMapIO(key._2).decode(key._1))(using ec)
    override protected def formatInputForLogging(key: (String, EvaSpriteMap)): String = key._1
    override protected def formatOutputForLogging(map: EvaFloorMap): String = "floor map"
  }


  def loadScenario(str: String): (Option[SpriteMapResourceIdentifier], Future[EvaSpriteMap], Future[EvaFloorMap]) = {
    val parts = str.split(":")
    val sid = SpriteMapResourceIdentifier.getFrom(parts(0))
    assert(parts.length == 3, "String '" + str + "' is not formatted correctly, should be spriteMap:tiles:persons (but has " + str.length + " parts)")

    val failFormat = Future.failed(new IllegalArgumentException("[ScenarioCache::loadScenario] String '" + str + "' is not formatted correctly, should be spriteMap:tiles:persons (but has " + str.length + " parts"))
    val failSid = Future.failed(new IllegalArgumentException("[ScenarioCache::loadScenario] Cannot load spriteMap '" + parts(0) + "'"))
    val failFloorBecauseSid = Future.failed(new IllegalArgumentException("[ScenarioCache::loadScenario] Cannot load floorMap because of missing spriteMap"))
    if (parts.length != 3) {
      (Option.empty, failFormat, failFormat)
    } else if (sid.isEmpty) {
      (Option.empty, failSid, failFloorBecauseSid)
    } else {
      val spriteMap: Future[EvaSpriteMap] = loadSpriteMap(sid.get)
      val floorMap: Future[EvaFloorMap] = spriteMap.flatMap(spriteMap => loadFloorMap(str, spriteMap))
      (sid, spriteMap, floorMap)
    }


  }

  def loadSpriteMap(id: SpriteMapResourceIdentifier): Future[EvaSpriteMap] = spriteMaps.loadAsFuture(id)

  def loadFloorMap(str: String, spriteMap: EvaSpriteMap): Future[EvaFloorMap] = floorMaps.loadAsFuture((str, spriteMap))

  def loadSpriteMapByName(str: String, size: Int): Future[EvaSpriteMap] = loadSpriteMap(SpriteMapResourceIdentifier.getFrom(str, size).get)

}

object ScenarioCache {

  val localInstance = new ScenarioCache(LocalResourceReader)
  val instance = new ScenarioCache(ServerResourceReader)

}
