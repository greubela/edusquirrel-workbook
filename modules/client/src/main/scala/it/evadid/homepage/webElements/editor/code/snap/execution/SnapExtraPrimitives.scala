package it.evadid.homepage.webElements.editor.code.snap.execution

import it.evadid.core.util.io.JsonText

import it.evadid.homepage.webElements.editor.code.snap.{SnapHeadingConvention, SnapJs}

import it.evadid.vm.state.snap.SnapBlockCatalog
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** The blocks the bundled Snap lacks ([[SnapBlockCatalog.ExtraPrimitives]]: turtle circle, home and backward, the robot's blocks), and `point in direction` facing right
  * by default ([[SnapHeadingConvention]]).
  *
  * Snap rebuilds its primitive table with `SpriteMorph.prototype.initBlocks()` whenever a loaded project
  * has a `<primitives>` element, as every saved project does. The primitives therefore follow every
  * rebuild; otherwise loaded scripts using them turn into `errorObsolete` blocks.
  */
object SnapExtraPrimitives {
  private val OriginalInitBlocks = "_eduExtraPrimitivesInitBlocks"

  /** Adds the primitives now and after every later primitive-table rebuild. Idempotent. */
  def install(): Unit = {
    val sprite = js.Dynamic.global.globalThis.selectDynamic("SpriteMorph")
    if SnapJs.isAbsent(sprite) then return
    val prototype = sprite.selectDynamic("prototype")
    val original = prototype.selectDynamic("initBlocks")
    if js.isUndefined(prototype.selectDynamic(OriginalInitBlocks)) && js.typeOf(original) == "function" then {
      prototype.updateDynamic(OriginalInitBlocks)(original)
      val wrapped: js.ThisFunction0[js.Dynamic, js.Any] = (self: js.Dynamic) => {
        val value = original.applyDynamic("call")(self)
        inject(prototype)
        value.asInstanceOf[js.Any]
      }
      prototype.updateDynamic("initBlocks")(wrapped)
    }
    if SnapJs.isAbsent(prototype.selectDynamic("blocks")) then
      prototype.applyDynamic("initBlocks")()
    else inject(prototype)
  }

  /** Adds the block's labels in other languages to Snap's dictionary, which Snap reads when it shows a block. */
  private def translate(spec: SnapBlockCatalog.ExtraBlockSpec): Unit = {
    val dictionary = js.Dynamic.global.globalThis.selectDynamic("SnapTranslator")
    if !SnapJs.isAbsent(dictionary) then spec.translations.foreach { (language, label) =>
      val entries = dictionary.selectDynamic("dict").selectDynamic(language)
      if !SnapJs.isAbsent(entries) then entries.updateDynamic(spec.spec)(label)
    }
  }

  private def inject(prototype: js.Dynamic): Unit = {
    val blocks = prototype.selectDynamic("blocks")
    SnapHeadingConvention.faceRight(blocks)
    SnapBlockCatalog.ExtraPrimitives.foreach { primitive =>
      primitive.extraSpec.foreach { spec =>
        val info = js.Dynamic.literal(`type` = spec.blockType, category = spec.category, spec = spec.spec,
          only = js.Dynamic.global.SpriteMorph)
        if spec.defaults.nonEmpty then
          info.updateDynamic("defaults")(spec.defaults.map(value => js.JSON.parse(JsonText.render(value))).toJSArray)
        blocks.updateDynamic(primitive.snapSelector)(info)
        translate(spec)
      }
    }
  }
}
