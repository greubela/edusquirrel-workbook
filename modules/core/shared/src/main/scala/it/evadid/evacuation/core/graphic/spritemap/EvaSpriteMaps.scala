package it.evadid.evacuation.core.graphic.spritemap

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext
import scala.util.Try

/** evacuationGrid's sprite maps, decoded from [[SpriteMapDefinitions]] once per identifier and resource root. */
object EvaSpriteMaps {

  private val decoded = EvaDataCache[(SpriteMapResourceIdentifier, String), EvaSpriteMap](ConsoleLogger("EvaSpriteMaps"),
    SyncCacheFunction((id, resourceRoot) => id.layout match {
      case "default" => decode(id, DefaultMetaConfig, SpriteMapDefinitions.default, resourceRoot)
      case "topdown" => decode(id, TopDownMetaConfig, SpriteMapDefinitions.topdown, resourceRoot)
      case other => throw new IllegalArgumentException(s"Unknown sprite map layout '$other'")
    }))

  private def decode(id: SpriteMapResourceIdentifier, config: SpriteMapMetaConfig, definition: String, resourceRoot: String): EvaSpriteMap = {
    val spriteMapConfig = SpriteMapConfig(definition.split("\n").toList, config)
    // SpriteMapConfig requires its columns and rows, so it always has a dimension to show.
    EvaSpriteMap(id, spriteMapConfig.sprites, config.getEmptySprite(spriteMapConfig.sprites), config, spriteMapConfig.getShowDimension().get, resourceRoot)
  }

  /** The sprite map whose images lie below `resourceRoot` (the standalone application's directory is "./"). */
  def load(id: SpriteMapResourceIdentifier, resourceRoot: String = "./"): Try[EvaSpriteMap] =
    decoded.tryLoadingSync((id, resourceRoot))(using ExecutionContext.global)

}
