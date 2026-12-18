package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext

/** Snap XML's reader: one [[SnapSource]] per text, whose steps are lazy values (`structured`, `syntax`, `project`).
  * Java and Python text is read by their frontends. Recent sources are reused from an [[EvaDataCache]]; parsing itself
  * stays synchronous.
  */
private[vm] object SourceParsing {
  // Snap projects can embed large assets. Their owner keeps the stages; the shared cache must not retain them.
  private val maxCachedCharacters = 256 * 1024

  /** The latest parsed sources. Parsing happens on the caller's thread. */
  private val recent = EvaDataCache[String, SnapSource](ConsoleLogger("SourceParsing"),
    SyncCacheFunction(SnapSource(_)), capacity = Some(32))

  def snap(source: String): SnapSource =
    if source.length > maxCachedCharacters then SnapSource(source)
    else recent.tryLoadingSync(source)(using ExecutionContext.global).get
}
