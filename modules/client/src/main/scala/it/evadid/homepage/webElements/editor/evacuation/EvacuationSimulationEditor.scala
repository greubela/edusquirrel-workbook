package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.homepage.webElements.editor.AnswerHistory
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMaps
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, LabelSelection, NumberSpinner, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.workbook.interactions.evacuation.*

/** The evacuation experiment: building its floor and simulating and measuring it, the two modes of the drawing area
  * ([[EvacuationTab.modes]]; `mode` shows only one of them). Building shows the floor being built, with the Edit and
  * Scenario tabs ([[EvaFloorEditing]]); simulating runs the floor as it is with its settings at once and plays the run,
  * with the Simulate tab for the settings, playing and recording runs. A change of the floor or the settings runs it
  * again. Runs play at the user's playback speed.
  */
case class EvacuationSimulationEditor(fullInfo: FullInfo, answer: Var[EvacuationExperiment], initial: EvacuationExperiment,
    mode: Option[SimulatorMode] = None)
  extends Editor[EvacuationExperiment] {
  private val modes = EvacuationTab.modes(fullInfo, mode)
  private val config = fullInfo.homepage.evacuationConfig
  private val plan = Var(answer.now().floor)
  private val floorEditing = EvaFloorEditing(fullInfo, plan, AnswerReset.toValue(plan, initial.floor))
  private val speed = TextDraft.ofValue[EvacuationExperiment, Double](answer, _.settings.speedMetresPerSecond,
    (e, value) => e.copy(settings = e.settings.copy(speedMetresPerSecond = value)), _.toString, EvacuationSettings.parseSpeed)
  private val speedField = input(typ := "text", speed.binders)
  private val labelDraft = Var("")
  private val error = Var("")
  private val playback = new EvacuationPlayback(config.signal.map(_.playbackSpeed))

  /** The icon of `neighbourhood`: the cells a person may move to, around the cell it stands on. */
  private def neighbourhoodIcon(neighbourhood: EvacuationNeighbourhood): UiIcon = neighbourhood match {
    case EvacuationNeighbourhood.Four => UiIcon.NeighboursFour
    case EvacuationNeighbourhood.Eight => UiIcon.NeighboursEight
  }

  private def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  /** Drops the run; while simulating, runs the floor with its settings as they are now. The one place that runs it:
    * on choosing a mode and on each change of the floor or its settings.
    */
  private def resetPlayback(): Unit = {
    playback.clear();
    error.set("")
    if (modes.chosen.now() == SimulatorMode.Simulate && !playback.prepare(answer.now())) error.set("evacuationRunLimit")
  }

  /** The floor of the answer drawn in a sprite map of its layout, as `floor` shows it. */
  private def floorCanvas(floor: StrictSignal[it.evadid.evacuation.evacuationGrid.model.EvaFloorMap]): Element =
    div(child <-- answer.signal.map(_.floor.spriteMap.id.layout).distinct.map(layout => EvaFloorCanvas(
      fullInfo, layout, floor, Val(Nil), TileMapController.noopController)))

  override def getDomElement(): Element = div(cls := "editor-drawing-area",
    onMountCallback(ctx => {
      plan.signal.changes.foreach(floor => if (answer.now().floor != floor) answer.update(_.copy(floor = floor)))(using ctx.owner)
      answer.signal.changes.foreach(value => if (plan.now() != value.floor) plan.set(value.floor))(using ctx.owner)
    }), playback.timer.binder,
    answer.signal.map(value => (value.floor, value.settings)).distinct.combineWith(modes.chosen.distinct) --> (_ => resetPlayback()),
    modes.area {
      case SimulatorMode.Build => floorEditing.canvas
      case SimulatorMode.Simulate => div(child <-- playback.ready.signal.distinct.map(ready =>
        if (ready) floorCanvas(playback.floor.signal) else floorCanvas(plan.signal.mapLazy(_.floorMap))))
    })

  /** The Simulate tab, in cards: the run's settings, preparing and playing it, recording it and the recorded runs. */
  private def simulation: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardRunSettings"), SideTabControls.fields(
      t("evacuationNeighbourhood") -> SideTabControls.Choices(EvacuationNeighbourhood.values.toSeq.map(neighbourhood =>
        LanguageSelectionLine.choice(t(s"evacuation$neighbourhood"), answer.signal.map(_.settings.neighbourhood == neighbourhood).distinct,
          () => answer.update(e => e.copy(settings = e.settings.copy(neighbourhood = neighbourhood))), title <-- t(s"evacuation$neighbourhood"), neighbourhoodIcon(neighbourhood).element))),
      t("evacuationSpeed") -> speed.withUncommittedMark(NumberSpinner(speedField, NumberMode.Decimal, () => speedField.ref.value, stepped => {
          speed.typed(stepped)
          speed.flush()
        }), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardRun"),
      p(cls := "evacuation-error", role := "alert", text <-- LabelSelection.formatted(error.signal.combineWith(speed.invalid),
        Seq("evacuationSpeedInvalid", "evacuationRunLimit"), (key => t(key)))((key, invalid) =>
        if (invalid) Some("evacuationSpeedInvalid" -> Nil) else Option.when(key.nonEmpty)(key ->
          Seq(EvacuationRun.maxCells.toString, EvacuationRun.maxPeople.toString)))),
      child.maybe <-- playback.ready.signal.distinct.map(ready => Option.when(ready)(div(cls := "evacuation-card",
        AnswerHistory.group(t("evacuationCardRun"),
          AnswerHistory.button(UiIcon.Reset, t("evacuationRestart"), disabled <-- playback.step.signal.map(_ == 0), onClick --> (_ => playback.reset())),
          AnswerHistory.button(UiIcon.HistoryBack, t("evacuationPrevious"), disabled <-- playback.step.signal.map(_ == 0), onClick --> (_ => playback.previous())),
          AnswerHistory.button(UiIcon.Run, t("evacuationPlay"), disabled <-- playback.timer.playing.combineWith(playback.atEnd.signal).map(_ || _), onClick --> (_ => playback.play())),
          AnswerHistory.button(UiIcon.Pause, t("evacuationPause"), disabled <-- playback.timer.playing.map(!_), onClick --> (_ => playback.pause())),
          AnswerHistory.button(UiIcon.HistoryForward, t("evacuationNext"), disabled <-- playback.atEnd.signal, onClick --> (_ => playback.next()))),
        p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(
          playback.step.signal.combineWith(playback.floor.signal, playback.atEnd.signal, playback.run.signal),
          "evacuationPlaying" +: EvacuationOutcome.values.toSeq.map(outcome => s"evacuation$outcome"), (key => t(key)))((step, floor, done, result) =>
          Some(result.filter(_ => done).fold("evacuationPlaying")(run => s"evacuation${run.result.outcome}") -> Seq(step.toString, floor.persons.size.toString)))))))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardMeasurements"),
      SideTabControls.fields(t("evacuationRunLabel") -> input(typ := "text", maxLength := 80, value <-- labelDraft.signal, onInput.mapToValue --> labelDraft)),
      SideTabControls.tools(SideTabControls.iconButton(UiIcon.Save, t("evacuationRecord"),
        disabled <-- playback.atEnd.signal.combineWith(labelDraft.signal, answer.signal)
          .map((done, label, value) => !done || label.trim.isEmpty || value.measurements.size >= EvacuationExperiment.maxMeasurements),
        onClick --> (_ => {
          answer.update(_.record(playback.measurement(labelDraft.now())));
          labelDraft.set("")
        }))),
      div(cls := "evacuation-measurements", child <-- answer.signal.map(value => table(
        thead(tr(List("evacuationRunLabel", "evacuationSetup", "evacuationSteps", "evacuationSeconds", "evacuationRemaining", "evacuationOutcome", "evacuationAction").map(key => th(text <-- t(key))))),
        tbody(value.measurements.zipWithIndex.map((run, index) => tr(td(run.label), td(text <-- t("evacuationRunSetup").combineWith(t(if (run.settings.neighbourhood == EvacuationNeighbourhood.Four) "evacuationFour" else "evacuationEight"))
          .map((template, neighbours) => template.filledIn(Seq(run.floor.cols.toString, run.floor.rows.toString, run.floor.peopleCount.toString, run.floor.exitCount.toString, neighbours, run.settings.speedMetresPerSecond.toString)))), td(run.steps.toString), td(f"${run.seconds}%.2f"),
          td(run.remainingPeople.toString), td(text <-- t(s"evacuation${run.outcome}Name")),
          td(button(typ := "button", text <-- t("evacuationRestoreRun"),
            onClick --> (_ => answer.update(_.copy(floor = run.floor, settings = run.settings)))),
            button(typ := "button", text <-- t("evacuationRemoveRun"),
              onClick --> (_ => answer.update(e => e.copy(measurements = e.measurements.patch(index, Nil, 1)))))))))))),
        p(text <-- t("evacuationMeasurementsNote"))))

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = modes.sideTabs(
    EvacuationTab.Edit.inMode(fullInfo, () => floorEditing.controls),
    EvacuationTab.Scenario.inMode(fullInfo, () => floorEditing.scenario),
    EvacuationTab.Simulate.inMode(fullInfo, () => simulation))

  override def settings: Option[EditorSettings] = Some(EditorSettings.Evacuation(config))

  override def dismissOnOutsideClick: Boolean = false
}
