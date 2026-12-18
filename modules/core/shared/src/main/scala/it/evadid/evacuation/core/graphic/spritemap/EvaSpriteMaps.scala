package it.evadid.evacuation.core.graphic.spritemap

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.evacuation.core.io.instances.eva.SpriteMapConfigDecoder
import it.evadid.evacuation.core.io.instances.eva.config.{DefaultMetaConfig, SpriteMapDefinitions, TopDownMetaConfig}
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext
import scala.util.Try

/** evacuationGrid's sprite maps, decoded from [[SpriteMapDefinitions]] once per identifier and resource root. */
object EvaSpriteMaps {

  private val decoded = EvaDataCache[(SpriteMapResourceIdentifier, String), EvaSpriteMap](ConsoleLogger("EvaSpriteMaps"),
    SyncCacheFunction((id, resourceRoot) => id.layout match {
      case "default" => SpriteMapConfigDecoder(id, DefaultMetaConfig, resourceRoot).decode(SpriteMapDefinitions.default.split("\n").toList)
      case "topdown" => SpriteMapConfigDecoder(id, TopDownMetaConfig, resourceRoot).decode(SpriteMapDefinitions.topdown.split("\n").toList)
      case other => throw new IllegalArgumentException(s"Unknown sprite map layout '$other'")
    }))

  /** The sprite map whose images lie below `resourceRoot` (the standalone application's directory is "./"). */
  def load(id: SpriteMapResourceIdentifier, resourceRoot: String = "./"): Try[EvaSpriteMap] =
    decoded.tryLoadingSync((id, resourceRoot))(using ExecutionContext.global)

}
