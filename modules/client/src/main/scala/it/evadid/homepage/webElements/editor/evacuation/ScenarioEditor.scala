package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.evacuationGrid.model.{DefaultFloors, EvaFloorMap}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.workbook.elements.display.ResourceLocation
import it.evadid.workbook.interactions.evacuation.{EvacuationFloorPlan, EvacuationFloorRequirements}

/** evacuationGrid's scenario editor bound to a saved floor: [[EvaScenarioEditor]] edits a `Var[EvaFloorMap]` in the floor's sprite map,
  * and the control area adds evacuationGrid's "Scenario as String" with its presets (as in evacuationGrid's scenario manager). */
case class ScenarioEditor(fullInfo: FullInfo, answer: Var[EvacuationFloorPlan], initial: EvacuationFloorPlan, locked: Signal[Boolean],
    requirements: EvacuationFloorRequirements = EvacuationFloorRequirements())
  extends HtmlAppElement {
  private val isLocked = Var(false)
  /** The scenario text box: what Load reads, Store writes and presets fill, as in evacuationGrid. */
  private val draft = Var(answer.now().scenario)


  /** One editor per sprite map, as evacuationGrid reloads its controls when the sprite map changes. */
  private def editor(id: SpriteMapResourceIdentifier): HtmlElement = {
    val spriteMap = EvaSpriteMaps.load(id, ScenarioEditor.resourceRoot(fullInfo)).get
    val floorMap = Var(answer.now().floorMap)
    EvaScenarioEditor(spriteMap, floorMap, isLocked.signal, Some(EvacuationFloorPlan.maxDimension),
      floorMap.signal.changes --> (floor => if (!floor.sameLayout(answer.now().floorMap)) answer.set(EvacuationFloorPlan.of(spriteMap, floor))),
      answer.signal.changes --> (plan => if (plan.spriteMap.id == id && !plan.floorMap.sameLayout(floorMap.now())) floorMap.set(plan.floorMap)),
      scenarioPanel)
  }

  private def scenarioPanel: HtmlElement = {
    // Decoding a large scenario takes a moment, so the status follows typing after a pause.
    val parsed = draft.signal.composeChanges(_.debounce(300)).map(EvacuationFloorPlan.fromScenario)
    div(cls := "eva-scenario-string",
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationScenarioString"))),
        textArea(rows := 5, spellCheck := false, value <-- draft.signal, onInput.mapToValue --> draft)),
      p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(parsed,
        Seq("evacuationScenarioSummary", "evacuationScenarioInvalid"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(plan => Some(plan.fold(_ => "evacuationScenarioInvalid" -> Nil,
        plan => "evacuationScenarioSummary" -> Seq(plan.cols.toString, plan.rows.toString, plan.peopleCount.toString, plan.exitCount.toString, plan.spriteMap.id.description))))),
      div(cls := "evacuation-tools",
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationScenarioLoad")),
          disabled <-- locked.combineWith(parsed).map((disabled, plan) => disabled || plan.isFailure),
          onClick --> (_ => EvacuationFloorPlan.fromScenario(draft.now()).foreach(plan => {
            answer.set(plan);
            draft.set(plan.scenario)
          }))),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationScenarioStore")), onClick --> (_ => draft.set(answer.now().scenario))),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationReset")), disabled <-- locked,
          onClick --> (_ => {
            answer.set(initial);
            draft.set(initial.scenario)
          }))),
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationScenarioPresets"))),
      div(cls := "eva-scenario-presets", ScenarioEditor.presets.map((key, scenario) =>
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key)), onClick --> (_ => draft.set(scenario))))))
  }

  override def getDomElement(): Element = div(cls := "evacuation-editor",
    onMountCallback(ctx => locked.foreach(isLocked.set)(using ctx.owner)),
    h2(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationTitle"))), p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationTask"), Seq(requirements.minExits.toString, requirements.minPeople.toString))),
    child <-- answer.signal.map(_.spriteMap.id).distinct.map(editor))

  override def dismissOnOutsideClick: Boolean = false
}

object ScenarioEditor {

  /** Where the workbook serves evacuationGrid's images (`img/tiles`, `img/icons`). */
  def resourceRoot(fullInfo: FullInfo): String =
    fullInfo.contentControl.fileFactory.resolve(ResourceLocation.WorkbookResources, "evacuation/evacuationGrid/").asUrlString

  /** evacuationGrid's scenario manager presets that fit the workbook's floor size, by their label's text key. */
  val presets: Seq[(String, String)] = List(
    "evacuationPresetDefault" -> DefaultFloors.default,
    "evacuationPresetSportsHallTopdown" -> DefaultFloors.tdSportsHall40,
    "evacuationPresetSportsHallDefault" -> DefaultFloors.dfSportsHall120)

}
