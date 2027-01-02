package it.evadid.core.datastructures.vectorShapes

import scala.scalajs.js

/** Deterministic text metrics for layout tests: Node has no canvas to measure with. */
private[evadid] object FlowchartTestPlatform {
  private val globals = js.Dynamic.global.globalThis

  /** Every letter is 7 pixels wide, every text 12 high. */
  def setup(): Unit = measureWith(text => js.Dynamic.literal(
    width = text.length * 7.0,
    actualBoundingBoxAscent = 10.0,
    actualBoundingBoxDescent = 2.0,
    fontBoundingBoxDescent = 2.0
  ))

  def measureWith(metrics: String => js.Dynamic): Unit = {
    val context = js.Dynamic.literal(font = "", textBaseline = "", measureText = metrics: js.Function1[String, js.Dynamic])
    val canvas = js.Dynamic.literal(getContext = ((_: String) => context): js.Function1[String, js.Dynamic])
    // Only a function with a receiver can be called with `new`.
    globals.updateDynamic("OffscreenCanvas")((_ => canvas): js.ThisFunction0[js.Dynamic, js.Dynamic])
  }

  def cleanup(): Unit = js.special.delete(globals, "OffscreenCanvas")
}
