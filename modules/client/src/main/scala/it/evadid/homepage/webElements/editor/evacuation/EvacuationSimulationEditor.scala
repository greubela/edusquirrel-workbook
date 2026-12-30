package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMaps
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, LabelSelection, NumberSpinner}
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.{Editor, EditorSettings}
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.content.SimulatorMode
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction
import it.evadid.workbook.interactions.evacuation.*

/** The evacuation experiment: building its floor and simulating and measuring it. The drawing area shows the floor
  * being built or the prepared run being played; building is in the Edit and Scenario tabs ([[EvaFloorEditing]]),
  * preparing, playing and recording runs in the Simulate tab. `mode` shows only one of them ([[SimulatorMode]]);
  * simulating alone shows the floor unchanged until a run is prepared. Runs play at the user's playback speed.
  */
case class EvacuationSimulationEditor(fullInfo: FullInfo, answer: Var[EvacuationExperiment], initial: EvacuationExperiment,
    mode: Option[SimulatorMode] = None)
  extends Editor[EvacuationExperiment] {
  private val building = SimulatorMode.shows(mode, SimulatorMode.Build)
  private val config = fullInfo.homepage.evacuationConfig
  private val editing = Var(true)
  private val plan = Var(answer.now().floor)
  private val floorEditing = EvaFloorEditing(fullInfo, plan, AnswerReset.toValue(plan, initial.floor))
  private val speed = TextDraft.ofValue[EvacuationExperiment, Double](answer, _.settings.speedMetresPerSecond,
    (e, value) => e.copy(settings = e.settings.copy(speedMetresPerSecond = value)), _.toString, EvacuationSettings.parseSpeed)
  private val speedField = input(typ := "text", onInput --> (_ => resetPlayback()), speed.binders)
  private val labelDraft = Var("")
  private val error = Var("")
  private val playback = new EvacuationPlayback(config.signal.map(_.playbackSpeed))

  private def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  private def resetPlayback(): Unit = {
    playback.clear();
    editing.set(true);
    error.set("")
  }

  /** The floor of the answer drawn in its sprite map, as `floor` shows it. */
  private def floorCanvas(floor: StrictSignal[it.evadid.evacuation.evacuationGrid.model.EvaFloorMap]): Element =
    div(child <-- answer.signal.map(_.floor.spriteMap.id).distinct.map(id => EvaFloorCanvas(
      ScenarioEditor.spriteMap(fullInfo, id), floor, Val(Nil), TileMapController.noopController)))

  override def getDomElement(): Element = div(cls := "evacuation-editor",
    onMountCallback(ctx => {
      plan.signal.changes.foreach(floor => if (answer.now().floor != floor) {
        resetPlayback();
        answer.update(_.copy(floor = floor))
      })(using ctx.owner)
      answer.signal.changes.foreach(value => {
        if (plan.now() != value.floor) plan.set(value.floor)
        if (playback.ready.now() && playback.run.now().exists(run => run.result.floor != value.floor || run.result.settings != value.settings)) resetPlayback()
      })(using ctx.owner)
    }), playback.timer.binder,
    child <-- editing.signal.distinct.map(edit =>
      if (edit && building) floorEditing.canvas
      else if (edit) floorCanvas(plan.signal.mapLazy(_.floorMap))
      else floorCanvas(playback.floor.signal)))

  /** The Simulate tab, in cards: the run's settings, preparing and playing it, recording it and the recorded runs. */
  private def simulation: Element = div(cls := "evacuation-panel",
    EvacuationTab.card(fullInfo, "evacuationCardRunSettings", EvacuationTab.fields(
      t("evacuationNeighbourhood") -> select(
        value <-- answer.signal.map(_.settings.neighbourhood.toString),
        option(value := "Four", text <-- t("evacuationFour")), option(value := "Eight", text <-- t("evacuationEight")),
        onChange.mapToValue --> (value => {
          resetPlayback();
          answer.update(e => e.copy(settings = e.settings.copy(
            neighbourhood = EvacuationNeighbourhood.valueOf(value))))
        })),
      t("evacuationSpeed") -> speed.withUncommittedMark(NumberSpinner(speedField, up => {
          resetPlayback();
          speed.typed(LabeledNumberInteraction.step(speedField.ref.value, if (up) EvacuationSettings.speedStep else -EvacuationSettings.speedStep,
            LabeledNumberInteraction.NumberType.FractionLike));
          speed.flush()
        }), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))),
    EvacuationTab.card(fullInfo, "evacuationCardRun",
      div(cls := "evacuation-tools",
        button(typ := "button", text <-- t("evacuationPrepare"),
          disabled <-- speed.invalid,
          onClick --> (_ => {
            if (playback.prepare(answer.now())) {
              error.set("");
              editing.set(false)
            } else error.set("evacuationRunLimit")
          })),
        when(building)(button(typ := "button", text <-- t("evacuationEdit"),
          onClick --> (_ => resetPlayback())))),
      p(cls := "evacuation-error", role := "alert", text <-- LabelSelection.formatted(error.signal.combineWith(speed.invalid),
        Seq("evacuationSpeedInvalid", "evacuationRunLimit"), (key => t(key)))((key, invalid) =>
        if (invalid) Some("evacuationSpeedInvalid" -> Nil) else Option.when(key.nonEmpty)(key ->
          Seq(EvacuationRun.maxCells.toString, EvacuationRun.maxPeople.toString)))),
      child.maybe <-- editing.signal.map(edit => Option.unless(edit)(div(cls := "evacuation-card",
        div(cls := "evacuation-tools",
          button(typ := "button", text <-- t("evacuationPrevious"), disabled <-- playback.step.signal.map(_ == 0), onClick --> (_ => playback.previous())),
          button(typ := "button", text <-- t("evacuationNext"), disabled <-- playback.atEnd.signal, onClick --> (_ => playback.next())),
          button(typ := "button", text <-- t("evacuationPlay"), disabled <-- playback.timer.playing.combineWith(playback.atEnd.signal).map(_ || _), onClick --> (_ => playback.play())),
          button(typ := "button", text <-- t("evacuationPause"), disabled <-- playback.timer.playing.map(!_), onClick --> (_ => playback.pause())),
          button(typ := "button", text <-- t("evacuationRestart"), onClick --> (_ => playback.reset()))),
        p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(
          playback.step.signal.combineWith(playback.floor.signal, playback.atEnd.signal, playback.run.signal),
          "evacuationPlaying" +: EvacuationOutcome.values.toSeq.map(outcome => s"evacuation$outcome"), (key => t(key)))((step, floor, done, result) =>
          Some(result.filter(_ => done).fold("evacuationPlaying")(run => s"evacuation${run.result.outcome}") -> Seq(step.toString, floor.persons.size.toString)))))))),
    EvacuationTab.card(fullInfo, "evacuationCardMeasurements",
      EvacuationTab.fields(t("evacuationRunLabel") -> input(typ := "text", maxLength := 80, value <-- labelDraft.signal, onInput.mapToValue --> labelDraft)),
      div(cls := "evacuation-tools", button(typ := "button", text <-- t("evacuationRecord"),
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
            onClick --> (_ => {
              resetPlayback();
              answer.update(_.copy(floor = run.floor, settings = run.settings))
            })),
            button(typ := "button", text <-- t("evacuationRemoveRun"),
              onClick --> (_ => answer.update(e => e.copy(measurements = e.measurements.patch(index, Nil, 1)))))))))))),
        p(text <-- t("evacuationMeasurementsNote"))))

  override def sideTabs: Seq[HtmlTabElement[Any]] = Seq(
    EvacuationTab.Edit.in(fullInfo, mode)(floorEditing.controls),
    EvacuationTab.Scenario.in(fullInfo, mode)(floorEditing.scenario),
    EvacuationTab.Simulate.in(fullInfo, mode)(simulation)).flatten

  override def settings: Option[EditorSettings] = Some(EditorSettings.Evacuation(config))

  override def dismissOnOutsideClick: Boolean = false
}
