package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.homepage.webElements.editor.AnswerHistory
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.util.error.SerializedException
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
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.grading.NumberMode
import it.evadid.workbook.interactions.evacuation.*

import scala.concurrent.ExecutionContext.Implicits.global

/** The evacuation experiment: building its floor and simulating and measuring it, the two modes of the drawing area
  * ([[EvacuationTab.modes]]; `mode` shows only one of them). Building shows the floor being built, with the Edit and
  * Scenario tabs ([[EvaFloorEditing]]); simulating runs the floor as it is with its settings, which is the answer's
  * annotation ([[EvacuationGridAnnotator]]), and plays the run ([[EvacuationRun]]), with the Simulate tab for the
  * settings, playing and recording runs. A change of the floor or the settings runs it again. Runs play at the user's playback speed.
  */
case class EvacuationSimulationEditor(fullInfo: FullInfo, interaction: EvacuationSimulationInteraction, answer: Var[EvacuationExperiment],
    mode: Option[SimulatorMode] = None)
  extends Editor[EvacuationExperiment] {
  private val modes = EvacuationTab.modes(fullInfo, mode)
  private val config = fullInfo.homepage.evacuationConfig
  private val plan = Var(answer.now().floor)
  private val floorEditing = EvaFloorEditing(fullInfo, plan, AnswerReset.toValue(plan, interaction.initial.floor))
  private val speed = TextDraft.ofValue[EvacuationExperiment, Double](answer, _.settings.speedMetresPerSecond,
    (e, value) => e.copy(settings = e.settings.copy(speedMetresPerSecond = value)), _.toString, EvacuationSettings.parseSpeed)
  private val speedField = input(typ := "text", speed.binders)
  private val labelDraft = Var("")
  private val playback = new EvacuationPlayback(config.signal.map(_.playbackSpeed))
  /** Why the run failed, if it did. */
  private val failed = Var(Option.empty[String])

  /** The icon of `neighbourhood`: the cells a person may move to, around the cell it stands on. */
  private def neighbourhoodIcon(neighbourhood: EvacuationNeighbourhood): UiIcon = neighbourhood match {
    case EvacuationNeighbourhood.Four => UiIcon.NeighboursFour
    case EvacuationNeighbourhood.Eight => UiIcon.NeighboursEight
  }

  private def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  /** Drops the run; while simulating, runs the floor with its settings as they are now, unless they change before the
    * run is there. The one place that runs it: on choosing a mode and on each change of the floor or its settings.
    */
  private def resetPlayback(): Unit = {
    playback.clear(answer.now().floor)
    failed.set(None)
    if (modes.chosen.now() == SimulatorMode.Simulate) {
      val asked = answer.now()
      fullInfo.interactions.feedback(interaction).annotationReader(asked)
        .annotation(AnnotationFormat.EvacuationGridRunFormat, AnnotationRequest.OfAnswer, force = false)
        .flatMap(measured => EvacuationRun.of(measured.floor, measured.settings))
        .onComplete(run => if (modes.chosen.now() == SimulatorMode.Simulate && answer.now().floor == asked.floor && answer.now().settings == asked.settings)
          run.fold(error => failed.set(Some(SerializedException.messageOf(error))), playback.prepare))
    }
  }

  /** The run's position cannot move back or on; also while there is no run. */
  private val atStart: Signal[Boolean] = playback.step.signal.map(_ == 0)
  private val atEnd: Signal[Boolean] = playback.ready.signal.combineWith(playback.atEnd.signal).map((ready, end) => !ready || end)

  /** How far the shown run is, or how it ended. */
  private def position: Signal[String] = LabelSelection.formatted(
    playback.step.signal.combineWith(playback.floor.signal, playback.atEnd.signal, playback.run.signal),
    "evacuationPlaying" +: EvacuationOutcome.values.toSeq.map(outcome => s"evacuation$outcome"), (key => t(key)))((step, floor, done, result) =>
    Some(result.filter(_ => done).fold("evacuationPlaying")(run => s"evacuation${run.result.outcome}") -> Seq(step.toString, floor.persons.size.toString)))

  /** The floor the playback shows, drawn in a sprite map of the answer's layout. */
  private def floorCanvas: Element =
    div(child <-- answer.signal.map(_.floor.spriteMap.id.layout).distinct.map(layout => EvaFloorCanvas(
      fullInfo, layout, playback.floor.signal, Val(Nil), TileMapController.noopController)))

  override def getDomElement(): Element = modes.area(
    onMountCallback(ctx => {
      plan.signal.changes.foreach(floor => if (answer.now().floor != floor) answer.update(_.copy(floor = floor)))(using ctx.owner)
      answer.signal.changes.foreach(value => if (plan.now() != value.floor) plan.set(value.floor))(using ctx.owner)
    }), playback.timer.binder,
    answer.signal.map(value => (value.floor, value.settings)).distinct.combineWith(modes.chosen.distinct) --> (_ => resetPlayback())) {
      case SimulatorMode.Build => floorEditing.canvas
      case SimulatorMode.Simulate => floorCanvas
    }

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
      p(cls := "side-tab-error", role := "alert", text <-- LabelSelection.formatted(speed.invalid,
        Seq("evacuationSpeedInvalid"), (key => t(key)))(invalid => Option.when(invalid)("evacuationSpeedInvalid" -> Nil))),
      div(cls := "side-tab-card",
        AnswerHistory.group(t("evacuationCardRun"),
          AnswerHistory.button(UiIcon.Reset, t("evacuationRestart"), disabled <-- atStart, onClick --> (_ => playback.reset())),
          AnswerHistory.button(UiIcon.HistoryBack, t("evacuationPrevious"), disabled <-- atStart, onClick --> (_ => playback.previous())),
          AnswerHistory.button(UiIcon.Run, t("evacuationPlay"), disabled <-- playback.timer.playing.combineWith(atEnd).map(_ || _), onClick --> (_ => playback.play())),
          AnswerHistory.button(UiIcon.Pause, t("evacuationPause"), disabled <-- playback.timer.playing.map(!_), onClick --> (_ => playback.pause())),
          AnswerHistory.button(UiIcon.HistoryForward, t("evacuationNext"), disabled <-- atEnd, onClick --> (_ => playback.next()))),
        p(role := "status", aria.live := "polite", text <-- failed.signal.combineWith(playback.ready.signal).distinct.flatMapSwitch {
          case (Some(reason), _) => fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFailed"), Seq(reason))
          case (None, false) => t("evacuationComputing")
          case (None, true) => position
        }))),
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
