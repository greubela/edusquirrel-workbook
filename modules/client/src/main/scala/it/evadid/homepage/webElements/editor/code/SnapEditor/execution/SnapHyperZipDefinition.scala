package it.evadid.homepage.webElements.editor.code.SnapEditor.execution

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapJs
import it.evadid.core.util.logging.derived.ConsoleLogger

import scala.concurrent.ExecutionContext
import scala.scalajs.js

/** Snap's `initHyperZip`, part of every `initBlocks` (each new IDE, each project loaded with `<primitives>`), compiles
  * the definition of `reportHyperZip`, the one primitive written in blocks, from source: about 20 ms each time. The
  * compiled definition depends only on Snap's language (its blocks carry translated labels), so it is compiled once
  * per language and every rebuild gets its own copy (about 1 ms), which a project customizing that primitive may change
  * without affecting other editors.
  */
object SnapHyperZipDefinition {
  private val OriginalInitHyperZip = "_eduCachedInitHyperZip"

  /** The compiled definition per Snap language code, kept unshared: only its copies are handed out. */
  private val compiled = EvaDataCache[String, js.Dynamic](ConsoleLogger("SnapHyperZipDefinition"),
    SyncCacheFunction(_ => compileWithOriginal()), capacity = Some(16))

  private def prototype: js.Dynamic = js.Dynamic.global.selectDynamic("SpriteMorph").selectDynamic("prototype")

  private def hyperZipInfo: js.Dynamic = prototype.selectDynamic("blocks").selectDynamic("reportHyperZip")

  /** Runs Snap's own `initHyperZip` and returns the definition it installed. */
  private def compileWithOriginal(): js.Dynamic = {
    prototype.selectDynamic(OriginalInitHyperZip).applyDynamic("call")(prototype)
    hyperZipInfo.selectDynamic("definition")
  }

  /** Makes later `initHyperZip` calls take the cached definition. Idempotent; does nothing before Snap is loaded. */
  def install(): Unit = {
    val sprite = js.Dynamic.global.globalThis.selectDynamic("SpriteMorph")
    if SnapJs.isAbsent(sprite) then return
    val original = sprite.selectDynamic("prototype").selectDynamic("initHyperZip")
    if js.isUndefined(prototype.selectDynamic(OriginalInitHyperZip)) && js.typeOf(original) == "function" then {
      prototype.updateDynamic(OriginalInitHyperZip)(original)
      val cached: js.ThisFunction0[js.Dynamic, Unit] = (_: js.Dynamic) => {
        val info = hyperZipInfo
        val language = js.Dynamic.global.selectDynamic("SnapTranslator").selectDynamic("language").toString
        // Without a primitive entry Snap's own code reports the error; a failed compilation is retried next time.
        if SnapJs.isAbsent(info) then compileWithOriginal()
        else compiled.tryLoadingSync(language)(using ExecutionContext.global).fold(
          _ => compileWithOriginal(),
          definition => info.updateDynamic("definition")(definition.applyDynamic("copyAndBindTo")(null)))
        ()
      }
      prototype.updateDynamic("initHyperZip")(cached)
    }
  }
}
