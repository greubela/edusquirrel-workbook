package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import com.raquo.laminar.api.L.*
import it.evadid.evacuation.core.datastructures.matrix.PositionInMatrix
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps}
import it.evadid.evacuation.core.graphic.sprites.traits.{OverlaySprite, Sprite}
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{LabelSelection, PointerDrag, UiIcon}
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes.ScenarioEditorMode
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.interactions.evacuation.EvacuationFloorPlan
import org.scalajs.dom

/** evacuationGrid's floor editing on a saved floor `answer`, in the parts its editors show: the drawing area
  * ([[canvas]], evacuationGrid's canvas floor map), the Edit tab ([[controls]], evacuationGrid's extension and removal
  * controls and the selection of tiles to place) and the Scenario tab ([[scenario]], evacuationGrid's "Scenario as String" with its
  * presets, as in its scenario manager). Editing is [[ScenarioEditorMode]]'s, with injected state; there is one editing
  * session per sprite map, as evacuationGrid reloads its controls when the sprite map changes, shared by the parts.
  */
final class EvaFloorEditing(fullInfo: FullInfo, answer: Var[EvacuationFloorPlan], reset: AnswerReset) {
  /** `selection` holds the tiles and persons to choose from, in the order of evacuationGrid's selection; `chosen` is
    * the index of the one a click places, which `mode` reads.
    */
  private final case class Session(spriteMap: EvaSpriteMap, selection: Seq[Sprite], chosen: Var[Option[Int]], floorMap: Var[EvaFloorMap],
      overlays: Var[List[(PositionInMatrix, OverlaySprite)]], mode: ScenarioEditorMode) {
    def choose(index: Int): Unit = if (selection.isDefinedAt(index)) chosen.set(Some(index))
  }

  private def open(spriteMap: EvaSpriteMap): Session = {
    val selection = spriteMap.selectionDim.positions.map(position => spriteMap.config.selectorSpriteAtPosition(position, spriteMap))
    val chosen = Var(Option.empty[Int])
    val floorMap = Var(answer.now().floorMap)
    val overlays = Var(List.empty[(PositionInMatrix, OverlaySprite)])
    lazy val mode: ScenarioEditorMode = ScenarioEditorMode(() => floorMap.now(), floorMap.set, () => spriteMap,
      () => overlays.set(mode.getOverlays()), () => chosen.now().flatMap(selection.lift), maxDimension = Some(EvacuationFloorPlan.maxDimension))
    Session(spriteMap, selection, chosen, floorMap, overlays, mode)
  }

  private val session: Signal[Session] = answer.signal.map(_.spriteMap.id).distinct
    .map(id => open(ScenarioEditor.spriteMap(fullInfo, id)))

  private def sized(spriteMap: EvaSpriteMap): Modifier[HtmlElement] =
    styleAttr := s"--eva-tile-size: ${spriteMap.spriteSize}px; --eva-selection-cols: ${spriteMap.id.desiredColsInSelection}"

  /** The floor to edit: clicks change it as the Edit tab's controls choose. */
  def canvas: Element = div(cls := "eva-floor-editing", child <-- session.map { current =>
    val id = current.spriteMap.id
    div(cls := "eva-scenario-editor", sized(current.spriteMap),
      onMountUnmountCallback(_ => current.mode.onEnteringMode(), _ => { current.mode.onLeavingMode(); current.chosen.set(None) }),
      current.floorMap.signal.changes --> (floor => if (!floor.sameLayout(answer.now().floorMap)) answer.set(EvacuationFloorPlan.of(current.spriteMap, floor))),
      answer.signal.changes --> (plan => if (plan.spriteMap.id == id && !plan.floorMap.sameLayout(current.floorMap.now())) current.floorMap.set(plan.floorMap)),
      EvaFloorCanvas(fullInfo, id.layout, current.floorMap.signal, current.overlays.signal, current.mode.mainAreaTileMapController))
  })

  /** The Edit tab: a card enlarging and shrinking the floor and one choosing the tile or person a click places. */
  def controls: Element = SideTabControls.panel(cls := "eva-control", child <-- session.map(current =>
    SideTabControls.panel( sized(current.spriteMap),
      SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardResize"), foreignHtmlElement(current.mode.resizeControls.asInstanceOf[dom.html.Element])),
      SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardPlaceTile"), tileSelection(current)))))

  /** The tiles and persons to place: a click chooses one for the next click into the floor; dragging one chooses it and
    * drops it into the floor cell under the pointer, through the floor canvas's own click ([[PointerDrag]], so it works
    * on tablets too).
    */
  private def tileSelection(current: Session): Element = {
    val drag = PointerDrag[Int]()
    div(cls := "eva-tile-selection", role := "radiogroup", aria.label <-- EvacuationTab.textOf(fullInfo, "evacuationCardPlaceTile"),
      drag.dragged.changes --> (_.foreach(current.choose)),
      drag.documentBindings((_, event) => dropAt(event)),
      current.selection.zipWithIndex.map((sprite, index) => div(cls := "eva-tile", role := "radio", tabIndex := 0,
        aria.checked <-- current.chosen.signal.map(chosen => chosen.contains(index).toString), title := sprite.name,
        img(src := current.spriteMap.getFullSpritePath(sprite.frameData), alt := sprite.name, draggable := false),
        onClick --> (_ => current.choose(index)),
        onKeyDown.filter(key => key.key == "Enter" || key.key == " ").preventDefault --> (_ => current.choose(index)),
        drag.source(index))))
  }

  /** Clicks the floor canvas under the pointer where a dragged tile was released; anywhere else the drop does nothing. */
  private def dropAt(event: dom.PointerEvent): Unit =
    Option(dom.document.elementFromPoint(event.clientX, event.clientY)).collect { case canvas: dom.html.Canvas => canvas }
      .filter(_.closest(".eva-floor-editing") != null)
      .foreach(_.dispatchEvent(new dom.MouseEvent("click", new dom.MouseEventInit {
        clientX = event.clientX
        clientY = event.clientY
        bubbles = true
      })))

  /** The Scenario tab, in cards: presets to load, starting over, and the floor as evacuationGrid's scenario text (Load
    * reads it, Store writes it). The text box is the tab's own and starts from the floor.
    */
  def scenario: Element = {
    val draft = Var(answer.now().scenario)
    // Decoding a large scenario takes a moment, so the status follows typing after a pause.
    val parsed = draft.signal.composeChanges(_.debounce(300)).map(EvacuationFloorPlan.fromScenario)

    def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

    def load(scenario: String): Unit = EvacuationFloorPlan.fromScenario(scenario).foreach(plan => {
      answer.set(plan);
      draft.set(plan.scenario)
    })

    SideTabControls.panel(
      SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardPresets"), SideTabControls.tools(ScenarioEditor.presets.map((key, scenario) =>
        button(typ := "button", text <-- t(key), onClick --> (_ => load(scenario)))))),
      SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardRestart"), SideTabControls.tools(
        reset.button(t("evacuationReset"), after = () => draft.set(answer.now().scenario)))),
      SideTabControls.card(fullInfo, EvacuationTab.label("evacuationScenarioString"),
        textArea(rows := 5, spellCheck := false, aria.label <-- t("evacuationScenarioString"), value <-- draft.signal, onInput.mapToValue --> draft),
        p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(parsed,
          Seq("evacuationScenarioSummary", "evacuationScenarioInvalid"), t)(plan => Some(plan.fold(_ => "evacuationScenarioInvalid" -> Nil,
          plan => "evacuationScenarioSummary" -> Seq(plan.cols.toString, plan.rows.toString, plan.peopleCount.toString, plan.exitCount.toString, plan.spriteMap.id.description))))),
        SideTabControls.tools(
          SideTabControls.iconButton(UiIcon.Upload, t("evacuationScenarioLoad"), disabled <-- parsed.map(_.isFailure), onClick --> (_ => load(draft.now()))),
          SideTabControls.iconButton(UiIcon.Download, t("evacuationScenarioStore"), onClick --> (_ => draft.set(answer.now().scenario))))))
  }
}
