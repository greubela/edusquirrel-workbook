package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMap
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.evacuation.evacuationGrid.control.modes.ScenarioEditorMode
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import org.scalajs.dom

/** evacuationGrid's scenario editor on a local `floorMap`: the main area is evacuationGrid's canvas floor map, the control area evacuationGrid's
  * extension and removal controls and sprite selection. Editing is [[ScenarioEditorMode]]'s, with injected state.
  * `side` is shown below the controls, like evacuationGrid's other control panels. */
object EvaScenarioEditor {

  def apply(spriteMap: EvaSpriteMap, floorMap: Var[EvaFloorMap], locked: StrictSignal[Boolean], maxDimension: Option[Int],
      side: Modifier[HtmlElement]*): HtmlElement = {
    val overlays = Var(List.empty[(PositionInMatrix, OverlaySprite)])
    lazy val mode: ScenarioEditorMode = ScenarioEditorMode(() => floorMap.now(), floorMap.set, () => spriteMap,
      () => overlays.set(mode.getOverlays()), () => !locked.now(), maxDimension)
    div(cls := "eva-scenario-editor", cls("eva-scenario-editor--locked") <-- locked,
      styleAttr := s"--eva-tile-size: ${spriteMap.spriteSize}px; --eva-selection-cols: ${spriteMap.id.desiredColsInSelection}",
      onMountUnmountCallback(_ => mode.onEnteringMode(), _ => mode.onLeavingMode()),
      EvaFloorCanvas(spriteMap, floorMap.signal, overlays.signal, mode.mainAreaTileMapController),
      div(cls := "eva-control",
        foreignHtmlElement(mode.getControlElement.asInstanceOf[dom.html.Element]),
        side))
  }

}
