package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.facades.{SnapJs, SnapPrototypePatch}
import scala.scalajs.js

/** Shows Snap's directions as Eva runs them: 0 points right and angles grow counterclockwise, as in Python's turtle.
  * Snap's own executor is never used, so its convention (0 up, clockwise) would only mislead: the `point in direction`
  * menu offers the turtle's values, the dial draws and picks them, and the block's default faces right. Installed once
  * on Snap's shared prototypes and its label table, so every editor and preview shows the same.
  */
private[snap] object SnapHeadingConvention:
  private val PatchKey = "heading"
  private val MenuMethod = "eduHeadingMenu"

  /** Snap's direction menu labels with the turtle's value for each; the label's number is replaced in the translation. */
  private val Directions = Seq(("(90) right", 90, 0), ("(-90) left", -90, 180), ("(0) up", 0, 90), ("(180) down", 180, -90))

  /** The turtle's direction for Snap's (and back: the conversion is its own inverse), within `[0, 360)`. */
  def mirrored(degrees: Double): Double =
    val turned = (90 - degrees) % 360
    if turned < 0 then turned + 360 else turned + 0.0

  def install(): Unit =
    val global = js.Dynamic.global.globalThis
    if SnapJs.isAbsent(global.InputSlotMorph) || SnapJs.isAbsent(global.DialMorph) then return
    val slot = global.InputSlotMorph.prototype
    if SnapJs.isAbsent(slot.selectDynamic(MenuMethod)) then
      slot.updateDynamic(MenuMethod)(((self: js.Dynamic, searching: js.Any) => menu(searching)): js.ThisFunction1[js.Dynamic, js.Any, js.Any])
    val label = global.SyntaxElementMorph.prototype.labelParts.selectDynamic("%dir")
    if !SnapJs.isAbsent(label) then label.updateDynamic("menu")(MenuMethod)
    val dial = global.DialMorph.prototype
    // The dial keeps the turtle's value; it is drawn mirrored at the diagonal from top right to bottom left, which
    // turns Snap's "clockwise from up" into "counterclockwise from right", and reads the pointer accordingly.
    // Snap's own "math" dial (a custom block's angle input) already counts this way and stays as it is.
    def isCompass(dial: js.Dynamic): Boolean = (dial.bearings: Any) == "compass"
    SnapPrototypePatch.wrap(dial, "render", PatchKey) { original =>
      ((self: js.Dynamic, ctx: js.Dynamic) =>
        ctx.save()
        if isCompass(self) then
          val size = 2 * self.radius.asInstanceOf[Double]
          ctx.transform(0, -1, -1, 0, size, size)
        try original.applyDynamic("call")(self, ctx)
        finally ctx.restore()
        ): js.ThisFunction1[js.Dynamic, js.Dynamic, js.Any]
    }
    SnapPrototypePatch.wrap(dial, "getValueOf", PatchKey) { original =>
      ((self: js.Dynamic, point: js.Any) =>
        val value = original.applyDynamic("call")(self, point).asInstanceOf[Double]
        if isCompass(self) then mirrored(value) else value
        ): js.ThisFunction1[js.Dynamic, js.Any, js.Any]
    }

  /** Makes `point in direction` face right by default in Snap's primitive table `blocks`. */
  def faceRight(blocks: js.Dynamic): Unit =
    val info = blocks.selectDynamic("setHeading")
    if !SnapJs.isAbsent(info) then info.updateDynamic("defaults")(js.Array(0))

  /** The choices of a direction slot, as Snap's `menuFromDict` takes them. */
  private def menu(searching: js.Any): js.Any =
    val choices = js.Dictionary.empty[js.Any]
    if !(searching: Any).equals(true) then choices("§_dir") = null
    Directions.foreach { (key, snap, turtle) =>
      choices(js.Dynamic.global.localize(key).toString.replace(s"($snap)", s"($turtle)")) = turtle
    }
    choices("random") = js.Array("random")
    choices
