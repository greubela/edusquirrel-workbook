package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.facades.Snap.WorldMorph
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapFeature.*
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** Enforces a mounted editor's [[SnapInteractions]]. The checks are installed once on Snap's shared prototypes and
  * ask the world a morph belongs to, so they stay in place: a world given no interactions (previews, standalone Snap)
  * behaves natively, and several editors never undo each other's patches.
  */
private[SnapEditor] object SnapInteractionGuard:
  private val PatchKey = "interactions"
  private val WorldField = "eduInteractions"

  def limit(world: WorldMorph, interactions: SnapInteractions): Unit =
    install()
    world.asInstanceOf[js.Dynamic].updateDynamic(WorldField)(interactions.asInstanceOf[js.Any])

  private def install(): Unit =
    // Morphic asks a morph and then its parents for a menu; WorldMorph overrides the general one.
    limitMenu(js.Dynamic.global.Morph.prototype)
    limitMenu(js.Dynamic.global.WorldMorph.prototype)
    // Clicking a script or palette block toggles its process; nothing else calls this.
    guard(js.Dynamic.global.ThreadManager.prototype, "toggleProcess", RunScripts, (_, block) => block)
    guardBy(js.Dynamic.global.StageMorph.prototype, "fireKeyEvent", (stage, _) => stage, key => _.allowsKey(key.toString.toLowerCase))
    guard(js.Dynamic.global.SpriteMorph.prototype, "searchBlocks", BlockSearch)
    guard(js.Dynamic.global.StageMorph.prototype, "searchBlocks", BlockSearch)
    guard(js.Dynamic.global.ScriptsMorph.prototype, "undrop", UndoRedo)
    guard(js.Dynamic.global.ScriptsMorph.prototype, "redrop", UndoRedo)
    hideUndoArrows()
    // Keyboard entry starts from a shift-clicked block or script area, the keyboard button or shift-enter.
    guard(js.Dynamic.global.BlockMorph.prototype, "focus", KeyboardEntry)
    guard(js.Dynamic.global.ScriptsMorph.prototype, "edit", KeyboardEntry)
    guard(js.Dynamic.global.ScriptsMorph.prototype, "toggleKeyboardEntry", KeyboardEntry)
    guard(js.Dynamic.global.StageMorph.prototype, "editScripts", KeyboardEntry)
    hideDropButtons()

  /** The scripting area's undo and redo arrows stay hidden in an editor with interactions: Eva's toolbar holds the
    * answer's history, and two kinds of «back» confuse. Ctrl+Z still undoes a drop where [[UndoRedo]] is allowed.
    */
  private def hideDropButtons(): Unit =
    SnapPrototypePatch.wrap(js.Dynamic.global.ScriptsMorph.prototype, "updateToolbar", PatchKey) { original =>
      ((self: js.Dynamic) =>
        val result = original.call(self)
        if interactionsOf(self).nonEmpty then
          SnapJs.present(self.applyDynamic("parentThatIsA")(js.Dynamic.global.ScrollFrameMorph))
            .flatMap(frame => SnapJs.present(frame.selectDynamic("toolBar"))).foreach { toolBar =>
              Seq("undoButton", "redoButton").flatMap(name => SnapJs.present(toolBar.selectDynamic(name)))
                .foreach(button => if button.selectDynamic("isVisible").asInstanceOf[Boolean] then button.applyDynamic("hide")())
            }
        result
        ): js.ThisFunction0[js.Dynamic, js.Any]
    }

  /** Snap shows the arrows after each drop; once it has updated its scripts area tool bar, they are hidden again. */
  private def hideUndoArrows(): Unit =
    SnapPrototypePatch.wrap(js.Dynamic.global.ScriptsMorph.prototype, "updateToolbar", PatchKey) { original =>
      ((self: js.Dynamic) =>
        val result = original.call(self)
        if interactionsOf(self).exists(!_.allows(UndoArrows)) then
          for
            frame <- SnapJs.present(self.applyDynamic("parentThatIsA")(js.Dynamic.global.ScrollFrameMorph))
            toolBar <- SnapJs.present(frame.selectDynamic("toolBar"))
          do
            Seq("undoButton", "redoButton").flatMap(name => SnapJs.present(toolBar.selectDynamic(name))).foreach(_.applyDynamic("hide")())
            toolBar.applyDynamic("fixLayout")()
            frame.applyDynamic("adjustToolBar")()
        result
        ): js.ThisFunction0[js.Dynamic, js.Any]
    }

  private def limitMenu(proto: js.Dynamic): Unit =
    SnapPrototypePatch.wrap(proto, "contextMenu", PatchKey) { original =>
      ((self: js.Dynamic) =>
        val menu = original.call(self)
        if SnapJs.isAbsent(menu) then menu else interactionsOf(self).fold(menu: js.Any)(shown(menu, _))
        ): js.ThisFunction0[js.Dynamic, js.Any]
    }

  /** The allowed items of `menu`; a menu left without items is replaced by one that does not open, so Morphic does not
    * fall back to a parent's menu.
    */
  private def shown(menu: js.Dynamic, interactions: SnapInteractions): js.Any =
    val items = menu.selectDynamic("items").asInstanceOf[js.Array[js.Array[js.Any]]].toSeq
    val localize = (key: String) => js.Dynamic.global.localize(key).toString
    val kept = interactions.shownMenuItems(items, view, localize)
    if kept.isEmpty then js.Dynamic.literal(popUpAtHand = (_: js.Any) => ())
    else
      menu.updateDynamic("items")(kept.toJSArray)
      menu

  /** Snap's menu item: `[0, width]` for a line, else `[label, action, hint, ...]` with a text, a `[symbol, text]`
    * pair or a picture as label.
    */
  private def view(item: js.Array[js.Any]): SnapMenuItem =
    val label = item(0)

    def text(value: js.Any): Option[String] = Option.when(js.typeOf(value) == "string")(value.toString)

    if js.typeOf(label) == "number" then SnapMenuItem.Line
    else SnapMenuItem.Entry(
      text(label).orElse(Option.when(js.Array.isArray(label))(label.asInstanceOf[js.Array[js.Any]]).flatMap(_.lift(1).flatMap(text))),
      item.lift(2).flatMap(text))

  private def guard(proto: js.Dynamic, method: String, feature: SnapFeature,
      morph: (js.Dynamic, js.Any) => js.Any = (self, _) => self): Unit =
    guardBy(proto, method, morph, _ => _.allows(feature))

  /** Calls the original unless the world of `morph(this, first argument)` forbids it for that argument. Snap calls
    * these methods with at most two arguments.
    */
  private def guardBy(proto: js.Dynamic, method: String, morph: (js.Dynamic, js.Any) => js.Any,
      allowed: js.Any => SnapInteractions => Boolean): Unit =
    SnapPrototypePatch.wrap(proto, method, PatchKey) { original =>
      ((self: js.Dynamic, first: js.Any, second: js.Any) =>
        if interactionsOf(morph(self, first).asInstanceOf[js.Dynamic]).forall(allowed(first)) then
          original.call(self, first, second)
        else js.undefined
        ): js.ThisFunction2[js.Dynamic, js.Any, js.Any, js.Any]
    }

  private def interactionsOf(morph: js.Dynamic): Option[SnapInteractions] =
    if SnapJs.isAbsent(morph) || js.typeOf(morph.selectDynamic("world")) != "function" then None
    else
      SnapJs.present(morph.applyDynamic("world")())
        .flatMap(world => SnapJs.present(world.selectDynamic(WorldField)))
        .map(_.asInstanceOf[SnapInteractions])
