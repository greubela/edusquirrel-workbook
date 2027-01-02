package it.evadid.homepage.webElements.editor.code.snap.execution

import it.evadid.vm.blocks.snap.SnapAddedBlocks
import it.evadid.core.util.io.JsonText
import it.evadid.facades.{Snap, SnapJs, SnapPrototypePatch}

import it.evadid.homepage.webElements.editor.code.snap.SnapHeadingConvention

import it.evadid.vm.state.snap.SnapBlockCatalog
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** What the bundled Snap lacks: the blocks of [[SnapBlockCatalog.ExtraPrimitives]] (turtle circle, home and backward,
  * the robot's blocks), TurtleStitch's category and stitch blocks ([[SnapAddedBlocks.categories]],
  * [[SnapAddedBlocks.stitches]]), and `point in direction` facing right by default ([[SnapHeadingConvention]]).
  *
  * Snap rebuilds its primitive table with `SpriteMorph.prototype.initBlocks()` whenever a loaded project
  * has a `<primitives>` element, as every saved project does. The primitives therefore follow every
  * rebuild; otherwise loaded scripts using them turn into `errorObsolete` blocks.
  *
  * `tools/dev/generate-native-snap-fixtures.mjs` repeats this install in JavaScript, because Node cannot run this
  * Scala code; a change here belongs there too.
  */
object SnapExtraPrimitives {
  private val PatchKey = "extraPrimitives"

  /** Adds the categories and primitives now and the primitives after every later primitive-table rebuild. Idempotent. */
  def install(): Unit = {
    val sprite = js.Dynamic.global.globalThis.selectDynamic("SpriteMorph")
    if SnapJs.isAbsent(sprite) then return
    val prototype = sprite.selectDynamic("prototype")
    addCategories(prototype)
    SnapPrototypePatch.wrap(prototype, "initBlocks", PatchKey) { original =>
      val wrapped: js.ThisFunction0[js.Dynamic, js.Any] = (self: js.Dynamic) => {
        val value = original.applyDynamic("call")(self)
        inject(prototype)
        value.asInstanceOf[js.Any]
      }
      wrapped
    }
    if SnapJs.isAbsent(prototype.selectDynamic("blocks")) then
      prototype.applyDynamic("initBlocks")()
    else inject(prototype)
  }

  /** Snap's categories list the palette's built-in categories; `blockColor` colors their blocks. */
  private def addCategories(prototype: js.Dynamic): Unit = {
    val categories = prototype.selectDynamic("categories").asInstanceOf[js.UndefOr[js.Array[String]]]
    val colors = prototype.selectDynamic("blockColor")
    SnapAddedBlocks.categories.foreach { (category, color) =>
      categories.filterNot(_.contains(category.xml)).foreach(_.push(category.xml))
      if SnapJs.isAbsent(colors.selectDynamic(category.xml)) then
        colors.updateDynamic(category.xml)(new Snap.SnapColor(color.red, color.green, color.blue))
    }
  }

  /** Adds the block's labels in other languages to Snap's dictionary. Injection follows every primitive-table rebuild,
    * including the one after a language is loaded ([[Snap.useLanguage]]), so the loaded language has its labels.
    */
  private def translate(spec: SnapBlockCatalog.ExtraBlockSpec): Unit =
    spec.translations.foreach((language, label) => Snap.addTranslation(language, spec.spec, label))

  private def inject(prototype: js.Dynamic): Unit = {
    val blocks = prototype.selectDynamic("blocks")
    SnapHeadingConvention.faceRight(blocks)
    SnapAddedBlocks.all.foreach { (selector, spec) =>
      val info = js.Dynamic.literal(`type` = spec.blockType, category = spec.category, spec = spec.spec,
        only = js.Dynamic.global.SpriteMorph)
      if spec.defaults.nonEmpty then
        info.updateDynamic("defaults")(spec.defaults.map(value => js.JSON.parse(JsonText.render(value))).toJSArray)
      blocks.updateDynamic(selector)(info)
      translate(spec)
    }
  }
}
