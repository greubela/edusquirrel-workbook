package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps}
import it.evadid.evacuation.core.graphic.sprites.traits.OverlaySprite
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes.ScenarioEditorMode
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.interactions.evacuation.EvacuationFloorPlan
import org.scalajs.dom

/** evacuationGrid's floor editing on a saved floor `answer`, in the parts its editors show: the drawing area
  * ([[canvas]], evacuationGrid's canvas floor map), the Edit tab ([[controls]], evacuationGrid's extension and removal
  * controls and sprite selection) and the Scenario tab ([[scenario]], evacuationGrid's "Scenario as String" with its
  * presets, as in its scenario manager). Editing is [[ScenarioEditorMode]]'s, with injected state; there is one editing
  * session per sprite map, as evacuationGrid reloads its controls when the sprite map changes, shared by the parts.
  */
final class EvaFloorEditing(fullInfo: FullInfo, answer: Var[EvacuationFloorPlan], reset: AnswerReset) {
  private final case class Session(spriteMap: EvaSpriteMap, floorMap: Var[EvaFloorMap], overlays: Var[List[(PositionInMatrix, OverlaySprite)]],
      mode: ScenarioEditorMode)

  private def open(spriteMap: EvaSpriteMap): Session = {
    val floorMap = Var(answer.now().floorMap)
    val overlays = Var(List.empty[(PositionInMatrix, OverlaySprite)])
    lazy val mode: ScenarioEditorMode = ScenarioEditorMode(() => floorMap.now(), floorMap.set, () => spriteMap,
      () => overlays.set(mode.getOverlays()), maxDimension = Some(EvacuationFloorPlan.maxDimension))
    Session(spriteMap, floorMap, overlays, mode)
  }

  private val session: Signal[Session] = answer.signal.map(_.spriteMap.id).distinct
    .map(id => open(EvaSpriteMaps.load(id, ScenarioEditor.resourceRoot(fullInfo)).get))

  private def sized(spriteMap: EvaSpriteMap): Modifier[HtmlElement] =
    styleAttr := s"--eva-tile-size: ${spriteMap.spriteSize}px; --eva-selection-cols: ${spriteMap.id.desiredColsInSelection}"

  /** The floor to edit: clicks change it as the Edit tab's controls choose. */
  def canvas: Element = div(cls := "eva-floor-editing", child <-- session.map { current =>
    val id = current.spriteMap.id
    div(cls := "eva-scenario-editor", sized(current.spriteMap),
      onMountUnmountCallback(_ => current.mode.onEnteringMode(), _ => current.mode.onLeavingMode()),
      current.floorMap.signal.changes --> (floor => if (!floor.sameLayout(answer.now().floorMap)) answer.set(EvacuationFloorPlan.of(current.spriteMap, floor))),
      answer.signal.changes --> (plan => if (plan.spriteMap.id == id && !plan.floorMap.sameLayout(current.floorMap.now())) current.floorMap.set(plan.floorMap)),
      EvaFloorCanvas(current.spriteMap, current.floorMap.signal, current.overlays.signal, current.mode.mainAreaTileMapController))
  })

  /** The Edit tab: a card enlarging and shrinking the floor and one choosing the tile or person a click places. */
  def controls: Element = div(cls := "evacuation-panel eva-control", child <-- session.map(current =>
    div(cls := "evacuation-panel", sized(current.spriteMap),
      EvacuationTab.card(fullInfo, "evacuationCardResize", foreignHtmlElement(current.mode.resizeControls.asInstanceOf[dom.html.Element])),
      EvacuationTab.card(fullInfo, "evacuationCardPlaceTile", foreignHtmlElement(current.mode.tileSelection.asInstanceOf[dom.html.Element])))))

  /** The Scenario tab, in cards: presets to load, starting over, and the floor as evacuationGrid's scenario text (Load
    * reads it, Store writes it). The text box is the tab's own and starts from the floor.
    */
  def scenario: Element = {
    val draft = Var(answer.now().scenario)
    // Decoding a large scenario takes a moment, so the status follows typing after a pause.
    val parsed = draft.signal.composeChanges(_.debounce(300)).map(EvacuationFloorPlan.fromScenario)

    def t(key: String): Signal[String] = fullInfo.signals.textSignal(DigitalWorkbooks(key))

    def load(scenario: String): Unit = EvacuationFloorPlan.fromScenario(scenario).foreach(plan => {
      answer.set(plan);
      draft.set(plan.scenario)
    })

    div(cls := "evacuation-panel",
      EvacuationTab.card(fullInfo, "evacuationCardPresets", div(cls := "evacuation-tools", ScenarioEditor.presets.map((key, scenario) =>
        button(typ := "button", text <-- t(key), onClick --> (_ => load(scenario)))))),
      EvacuationTab.card(fullInfo, "evacuationCardRestart", div(cls := "evacuation-tools",
        reset.button(t("evacuationReset"), after = () => draft.set(answer.now().scenario)))),
      EvacuationTab.card(fullInfo, "evacuationScenarioString",
        textArea(rows := 5, spellCheck := false, aria.label <-- t("evacuationScenarioString"), value <-- draft.signal, onInput.mapToValue --> draft),
        p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(parsed,
          Seq("evacuationScenarioSummary", "evacuationScenarioInvalid"), t)(plan => Some(plan.fold(_ => "evacuationScenarioInvalid" -> Nil,
          plan => "evacuationScenarioSummary" -> Seq(plan.cols.toString, plan.rows.toString, plan.peopleCount.toString, plan.exitCount.toString, plan.spriteMap.id.description))))),
        div(cls := "evacuation-tools",
          button(typ := "button", text <-- t("evacuationScenarioLoad"), disabled <-- parsed.map(_.isFailure), onClick --> (_ => load(draft.now()))),
          button(typ := "button", text <-- t("evacuationScenarioStore"), onClick --> (_ => draft.set(answer.now().scenario))))))
  }
}
