package it.evadid.homepage.webElements.editor.code.snap.execution

import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory
import munit.FunSuite
import scala.scalajs.js

/** The extra primitives survive Snap's primitive-table rebuild, which every project load performs. */
class SnapExtraPrimitivesSpec extends FunSuite {
  private val globals = js.Dynamic.global.globalThis
  private val names = List("SpriteMorph", "Color")
  private val saved = names.map(name => name -> globals.selectDynamic(name))

  /** Snap's shape: `initBlocks` replaces `blocks` with a fresh table of the built-in primitives. */
  private def installSnap(): js.Dynamic = {
    val sprite = js.eval("(function SpriteMorph() {})").asInstanceOf[js.Dynamic]
    val prototype = sprite.selectDynamic("prototype")
    prototype.updateDynamic("initBlocks")(js.eval("(function () { this.blocks = {forward: {spec: 'move %n steps'}}; return 'rebuilt'; })").asInstanceOf[js.Any])
    prototype.updateDynamic("blockColor")(js.Dynamic.literal())
    prototype.updateDynamic("categories")(js.Array("motion", "other"))
    globals.updateDynamic("Color")(js.eval("(function Color(r, g, b) { this.r = r; this.g = g; this.b = b; })").asInstanceOf[js.Any])
    globals.updateDynamic("SpriteMorph")(sprite)
    prototype
  }

  override def afterEach(context: AfterEach): Unit = saved.foreach((name, value) => globals.updateDynamic(name)(value))

  private def selectors(prototype: js.Dynamic): Set[String] = js.Object.keys(prototype.selectDynamic("blocks").asInstanceOf[js.Object]).toSet

  test("installing adds every extra primitive with its spec, category and defaults") {
    val prototype = installSnap()
    SnapExtraPrimitives.install()
    assertEquals(selectors(prototype), Set("forward") ++ SnapBlockCatalog.InjectedBlocks.map(_._1))
    val backward = prototype.blocks.backward
    assertEquals((backward.`type`.asInstanceOf[String], backward.category.asInstanceOf[String], backward.spec.asInstanceOf[String]),
      ("command", "motion", "move back %n steps"))
    assertEquals(backward.defaults.asInstanceOf[js.Array[Double]].toList, List(10.0))
    assert(backward.only eq globals.SpriteMorph)
    assert(js.isUndefined(prototype.blocks.home.defaults), "a primitive without inputs has no defaults")
    assertEquals(prototype.blocks.tatamiStitch.category.asInstanceOf[String], "embroidery")
    assertEquals(prototype.categories.asInstanceOf[js.Array[String]].toList, List("motion", "other", "embroidery"))
    assertEquals(prototype.blockColor.embroidery.g.asInstanceOf[Int], SnapBlockCatalog.ExtraCategories(BlockCategory.Embroidery).green)
  }

  test("a later rebuild of the primitive table, as during a project load, keeps the extra primitives") {
    val prototype = installSnap()
    SnapExtraPrimitives.install()
    assertEquals(prototype.applyDynamic("initBlocks")().asInstanceOf[String], "rebuilt", "the original rebuild still runs and returns")
    assertEquals(selectors(prototype), Set("forward") ++ SnapBlockCatalog.InjectedBlocks.map(_._1))
  }

  test("installing again neither wraps the rebuild twice nor replaces native category colours") {
    val prototype = installSnap()
    prototype.blockColor.updateDynamic("motion")("kept")
    SnapExtraPrimitives.install()
    val wrapped = prototype.selectDynamic("initBlocks")
    SnapExtraPrimitives.install()
    assert(prototype.selectDynamic("initBlocks") eq wrapped)
    assertEquals(prototype.categories.asInstanceOf[js.Array[String]].count(_ == "embroidery"), 1)
    assertEquals(prototype.blockColor.motion.asInstanceOf[String], "kept")
  }

  test("installing before Snap has built its table builds it first; without Snap nothing happens") {
    val prototype = installSnap()
    assert(js.isUndefined(prototype.selectDynamic("blocks")))
    SnapExtraPrimitives.install()
    assert(selectors(prototype).contains("circle"))
    globals.updateDynamic("SpriteMorph")(js.undefined)
    SnapExtraPrimitives.install()
  }
}
