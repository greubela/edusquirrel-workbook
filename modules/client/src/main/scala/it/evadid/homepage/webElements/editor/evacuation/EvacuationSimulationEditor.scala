package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.evacuation.*
import it.evadid.workbook.content.SimulatorMode
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMaps
import it.evadid.homepage.webElements.editor.evacuation.grid.control.traits.TileMapController

/** The evacuation experiment: building its floor and simulating and measuring it. `mode` shows only one of them
  * ([[SimulatorMode]]); simulating alone shows the floor unchanged until a run is prepared.
  */
case class EvacuationSimulationEditor(fullInfo: FullInfo, answer: Var[EvacuationExperiment], initial: EvacuationExperiment,
    mode: Option[SimulatorMode] = None)
  extends Editor[EvacuationExperiment] {
  private val building = SimulatorMode.shows(mode, SimulatorMode.Build)
  private val simulating = SimulatorMode.shows(mode, SimulatorMode.Simulate)
  private val editing = Var(true)
  private val plan = Var(answer.now().floor)
  private val speed = TextDraft.ofValue[EvacuationExperiment, Double](answer, _.settings.speedMetresPerSecond,
    (e, value) => e.copy(settings = e.settings.copy(speedMetresPerSecond = value)), _.toString, EvacuationSettings.parseSpeed)
  private val labelDraft = Var("")
  private val error = Var("")
  private val playback = new EvacuationPlayback


  private def resetPlayback(): Unit = {
    playback.clear();
    editing.set(true);
    error.set("")
  }


  override def getDomElement(): Element = div(cls := "evacuation-experiment",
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
    h2(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationSimulationTitle"))), p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRules"))),
    when(simulating)(
      div(cls := "evacuation-tools",
        label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationNeighbourhood"))), select(
          value <-- answer.signal.map(_.settings.neighbourhood.toString),
          option(value := "Four", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFour"))), option(value := "Eight", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationEight"))),
          onChange.mapToValue --> (value => {
            resetPlayback();
            answer.update(e => e.copy(settings = e.settings.copy(
              neighbourhood = EvacuationNeighbourhood.valueOf(value))))
          }))),
        label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationSpeed"))), speed.withUncommittedMark(input(typ := "text",
          onInput --> (_ => resetPlayback()), speed.binders), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted")))),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPrepare")),
          disabled <-- speed.invalid,
          onClick --> (_ => {
            if (playback.prepare(answer.now())) {
              error.set("");
              editing.set(false)
            } else error.set("evacuationRunLimit")
          })),
        when(building)(button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationEdit")),
          onClick --> (_ => resetPlayback())))),
      p(cls := "evacuation-error", role := "alert", text <-- LabelSelection.formatted(error.signal.combineWith(speed.invalid),
        Seq("evacuationSpeedInvalid", "evacuationRunLimit"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))((key, invalid) =>
        if (invalid) Some("evacuationSpeedInvalid" -> Nil) else Option.when(key.nonEmpty)(key ->
          Seq(EvacuationRun.maxCells.toString, EvacuationRun.maxPeople.toString))))),
    child <-- editing.signal.map(edit => if (edit && building) ScenarioEditor(fullInfo, plan, AnswerReset.toValue(plan, initial.floor)).getDomElement()
    else if (edit) div(cls := "evacuation-editor", child <-- plan.signal.map(_.spriteMap.id).distinct.map(id => EvaFloorCanvas(
      EvaSpriteMaps.load(id, ScenarioEditor.resourceRoot(fullInfo)).get, plan.signal.mapLazy(_.floorMap), Val(Nil), TileMapController.noopController)))
    else div(cls := "evacuation-editor evacuation-playback",
      div(cls := "evacuation-tools",
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPrevious")), disabled <-- playback.step.signal.map(_ == 0), onClick --> (_ => playback.previous())),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationNext")), disabled <-- playback.atEnd.signal, onClick --> (_ => playback.next())),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPlay")), disabled <-- playback.timer.playing.combineWith(playback.atEnd.signal).map(_ || _), onClick --> (_ => playback.play())),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationPause")), disabled <-- playback.timer.playing.map(!_), onClick --> (_ => playback.pause())),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRestart")), onClick --> (_ => playback.reset()))),
      p(role := "status", aria.live := "polite", text <-- LabelSelection.formatted(
        playback.step.signal.combineWith(playback.floor.signal, playback.atEnd.signal, playback.run.signal),
        "evacuationPlaying" +: EvacuationOutcome.values.toSeq.map(outcome => s"evacuation$outcome"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))((step, floor, done, result) =>
        Some(result.filter(_ => done).fold("evacuationPlaying")(run => s"evacuation${run.result.outcome}") -> Seq(step.toString, floor.persons.size.toString)))),
      child <-- answer.signal.map(_.floor.spriteMap.id).distinct.map(id => EvaFloorCanvas(
        EvaSpriteMaps.load(id, ScenarioEditor.resourceRoot(fullInfo)).get, playback.floor.signal, Val(Nil), TileMapController.noopController)))),
    when(simulating)(
      div(cls := "evacuation-tools", label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRunLabel"))),
        input(typ := "text", maxLength := 80, value <-- labelDraft.signal, onInput.mapToValue --> labelDraft)),
        button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRecord")),
          disabled <-- playback.atEnd.signal.combineWith(labelDraft.signal, answer.signal)
            .map((done, label, value) => !done || label.trim.isEmpty || value.measurements.size >= EvacuationExperiment.maxMeasurements),
          onClick --> (_ => {
            answer.update(_.record(playback.measurement(labelDraft.now())));
            labelDraft.set("")
          }))),
      div(cls := "evacuation-measurements", child <-- answer.signal.map(value => table(
        thead(tr(List("evacuationRunLabel", "evacuationSetup", "evacuationSteps", "evacuationSeconds", "evacuationRemaining", "evacuationOutcome", "evacuationAction").map(key => th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key)))))),
        tbody(value.measurements.zipWithIndex.map((run, index) => tr(td(run.label), td(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRunSetup")).combineWith(fullInfo.signals.textSignal(DigitalWorkbooks(if (run.settings.neighbourhood == EvacuationNeighbourhood.Four) "evacuationFour" else "evacuationEight")))
          .map((template, neighbours) => template.filledIn(Seq(run.floor.cols.toString, run.floor.rows.toString, run.floor.peopleCount.toString, run.floor.exitCount.toString, neighbours, run.settings.speedMetresPerSecond.toString)))), td(run.steps.toString), td(f"${run.seconds}%.2f"),
          td(run.remainingPeople.toString), td(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuation${run.outcome}Name"))),
          td(button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRestoreRun")),
            onClick --> (_ => {
              resetPlayback();
              answer.update(_.copy(floor = run.floor, settings = run.settings))
            })),
            button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationRemoveRun")),
              onClick --> (_ => answer.update(e => e.copy(measurements = e.measurements.patch(index, Nil, 1)))))))))))),
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationMeasurementsNote")))))

  override def dismissOnOutsideClick: Boolean = false
}
