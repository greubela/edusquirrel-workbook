package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.basic.HtmlTabElement
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.content.SimulatorMode
import it.evadid.workbook.elements.display.ResourceLocation
import it.evadid.workbook.interactions.evacuation.{EvacuationBuildings, EvacuationFloorPlan}

/** evacuationGrid's scenario editor bound to a saved floor: the floor alone on the left, its editing ([[EvaFloorEditing]])
  * in the Edit and Scenario tabs. It plays nothing, so it has no settings.
  */
case class ScenarioEditor(fullInfo: FullInfo, answer: Var[EvacuationFloorPlan], reset: AnswerReset)
  extends Editor[EvacuationFloorPlan] {
  private val editing = EvaFloorEditing(fullInfo, answer, reset)
  private val modes = EvacuationTab.modes(fullInfo, Some(SimulatorMode.Build))

  override def getDomElement(): Element = modes.area()(_ => editing.canvas)

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = modes.sideTabs(
    EvacuationTab.Edit.inMode(fullInfo, () => editing.controls),
    EvacuationTab.Scenario.inMode(fullInfo, () => editing.scenario))

  override def dismissOnOutsideClick: Boolean = false
}

object ScenarioEditor {

  /** Where the workbook serves evacuationGrid's images (`img/tiles`, `img/icons`). */
  def resourceRoot(fullInfo: FullInfo): String =
    fullInfo.contentControl.fileFactory.resolve(ResourceLocation.WorkbookResources, "evacuation/evacuationGrid/").asUrlString

  /** The sprite map `id` with the workbook's images. A floor plan names only sprite maps defined in core (`SpriteMapDefinitions`),
    * so loading one cannot fail.
    */
  def spriteMap(fullInfo: FullInfo, id: SpriteMapResourceIdentifier): EvaSpriteMap = EvaSpriteMaps.load(id, resourceRoot(fullInfo)).get

  /** evacuationGrid's scenario manager presets and the workbook's real buildings ([[EvacuationBuildings]]), by their
    * label's text key.
    */
  val presets: Seq[(String, String)] = List(
    "evacuationPresetDefault" -> DefaultFloors.default,
    "evacuationPresetSportsHallTopdown" -> DefaultFloors.tdSportsHall40,
    "evacuationPresetSportsHallDefault" -> DefaultFloors.dfSportsHall120,
    "evacuationPresetWhiteHouse" -> EvacuationBuildings.whiteHouse,
    "evacuationPresetDidacticsCentre" -> EvacuationBuildings.didacticsCentre,
    "evacuationPresetLibraryCentre" -> EvacuationBuildings.libraryCentre)

}
