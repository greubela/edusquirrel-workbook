package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.facades.Snap.*
import it.evadid.facades.{SnapJs, SnapPrototypePatch}
import scala.scalajs.js
import scala.util.control.NonFatal

/** Lets custom block definitions be duplicated and deleted although `noOwnBlocks` hides the palette's Make-a-Block
  * button. The patch lives on Snap's prototypes, so it must be restored when the editor is released. `mountedEditor` is the last resort for
  * finding a block's IDE.
  */
private[snap] final class SnapCustomBlockMenus(mountedEditor: () => Option[IDEMorph]):
  /** Snap's three custom block morphs; Scala.js forbids looking these up by name. */
  private def customBlockMorphs: List[js.Dynamic] =
    List(
      js.Dynamic.global.CustomCommandBlockMorph,
      js.Dynamic.global.CustomReporterBlockMorph,
      js.Dynamic.global.CustomHatBlockMorph
    )

  private val PatchKey = "customBlockMenus"

  /**
    * `noOwnBlocks` hides the Make-a-Block button, but Snap reads the same flag to strip
    * "duplicate block definition..." and "delete block definition..." from a custom block's context menu
    * (`byob.js`, `CustomCommandBlockMorph.prototype.userMenu`). Clear it for the duration
    * of `userMenu` only: the palette stays free of create UI while [[SnapInteractions]] decides which of
    * these entries show. Each block kind keeps its own menu — they are not interchangeable.
    */
  def wrap(): Unit =
    customBlockPrototypes.foreach(proto => SnapPrototypePatch.wrap(proto, "userMenu", PatchKey)(withOwnBlocks))

  def restore(): Unit =
    customBlockPrototypes.foreach(proto => SnapPrototypePatch.restore(proto, "userMenu", PatchKey))

  private def customBlockPrototypes: List[js.Dynamic] =
    customBlockMorphs.filterNot(SnapJs.isAbsent).flatMap(ctor => SnapJs.present(ctor.selectDynamic("prototype")))

  private def withOwnBlocks(original: js.Dynamic): js.Any =
    ((self: js.Dynamic) => {
      val config = ideConfigOf(self)
      val hadNoOwnBlocks =
        !SnapJs.isAbsent(config) && {
          val flag = config.selectDynamic("noOwnBlocks")
          !SnapJs.isAbsent(flag) && flag.asInstanceOf[Boolean]
        }
      if hadNoOwnBlocks then config.updateDynamic("noOwnBlocks")(false)
      try original.applyDynamic("call")(self)
      finally if hadNoOwnBlocks then config.updateDynamic("noOwnBlocks")(true)
    }): js.ThisFunction0[js.Dynamic, js.Any]

  /**
    * The IDE owning a block. Inside the Block Editor dialog the block has no IDE_Morph
    * ancestor, which is why Snap itself goes through `scriptTarget()`; the mounted
    * editor is the last resort.
    */
  private def ideConfigOf(block: js.Dynamic): js.Dynamic = {
    val ideMorph = js.Dynamic.global.IDE_Morph


    def attempt(resolve: () => js.Dynamic): Option[js.Dynamic] =
      try SnapJs.present(resolve())
      catch case NonFatal(_) => None

    val viaScriptTarget = attempt(() => block.applyDynamic("scriptTarget")(true))
      .flatMap(target => attempt(() => target.applyDynamic("parentThatIsA")(ideMorph)))
    val viaParent = attempt(() => block.applyDynamic("parentThatIsA")(ideMorph))
    val mounted = mountedEditor().map(_.asInstanceOf[js.Dynamic])

    viaScriptTarget
      .orElse(viaParent)
      .orElse(mounted)
      .flatMap(ide => SnapJs.present(ide.selectDynamic("config")))
      .getOrElse(null.asInstanceOf[js.Dynamic])
  }
