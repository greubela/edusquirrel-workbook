package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.storage.{AsyncDataCache, SyncCacheFunction}
import it.evadid.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext

/** Snap XML's reader: one [[SnapSource]] per text, whose steps are lazy values (`structured`, `syntax`, `project`,
  * `parsed`). Java and Python text is read by the conversion pipelines
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter]]). Recent sources are reused from an [[AsyncDataCache]];
  * parsing itself stays synchronous.
  */
object SourceParsing {
  // Snap projects can embed large assets. Their owner keeps the stages; the shared cache must not retain them.
  private val maxCachedCharacters = 256 * 1024

  /** The latest parsed sources. Parsing happens on the caller's thread. */
  private val recent = AsyncDataCache[String, SnapSource](ConsoleLogger("SourceParsing"),
    SyncCacheFunction(SnapSource(_)), capacity = Some(32))

  def snap(source: String): SnapSource =
    if source.length > maxCachedCharacters then SnapSource(source)
    else recent.tryLoadingSync(source)(using ExecutionContext.global).get
}
