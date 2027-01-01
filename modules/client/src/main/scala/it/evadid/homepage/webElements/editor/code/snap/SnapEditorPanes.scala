package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.facades.SnapPrototypePatch
import scala.scalajs.js

/** The exercise's [[SnapEditorParts]] alone decide which panes an editor shows. Snap decides it again for every project
  * it opens, by the project's own `blocksonly` setting, and adds zoom buttons, which float over the scripts and
  * resize the canvas `SnapCanvasLayout` sizes.
  */
private[snap] object SnapEditorPanes:
  private val PatchKey = "exerciseParts"

  def install(): Unit =
    val ide = js.Dynamic.global.IDE_Morph.prototype
    SnapPrototypePatch.wrap(ide, "hideSpritePanes", PatchKey) { _ =>
      ((self: js.Dynamic) =>
        if (self.config.noSprites: Any) == true then self.applyPaneHidingConfigurations()
        self.fixLayout()
        ): js.ThisFunction0[js.Dynamic, js.Any]
    }
    // Snap lays the bar out and shows it again with the other panes, so it stays, without buttons.
    SnapPrototypePatch.wrap(ide, "createZoomBar", PatchKey) { _ =>
      ((self: js.Dynamic) => self.zoomBar = js.Dynamic.newInstance(js.Dynamic.global.AlignmentMorph)("row")
        ): js.ThisFunction0[js.Dynamic, Unit]
    }
