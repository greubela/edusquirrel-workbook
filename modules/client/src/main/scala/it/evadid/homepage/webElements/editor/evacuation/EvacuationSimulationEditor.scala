package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.homepage.webElements.editor.AnswerHistory
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.player.{PlayerConfig, PlayerMove}
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.evacuation.core.graphic.spritemap.EvaSpriteMaps
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, LabelSelection, NumberSpinner, StepPlayer, UiIcon}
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
import scala.concurrent.Future
import scala.concurrent.duration.DurationInt

/** The evacuation experiment: building its floor and simulating and measuring it, the two modes of the drawing area
  * ([[EvacuationTab.modes]]; `mode` shows only one of them). Building shows the floor being built, with the Edit and
  * Scenario tabs ([[EvaFloorEditing]]); simulating runs the floor as it is with its settings, which is the answer's
  * annotation ([[EvacuationGridAnnotator]]), and plays the run ([[EvacuationRun]]), with the Simulate tab for the
  * settings, playing and recording runs. A change of the floor or the settings runs it again. Runs play
  * ([[StepPlayer]]) at the user's playback speed, and over again if they chose that.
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

  /** The icon of `neighbourhood`: the cells a person may move to, around the cell it stands on. */
  private def neighbourhoodIcon(neighbourhood: EvacuationNeighbourhood): UiIcon = neighbourhood match {
    case EvacuationNeighbourhood.Four => UiIcon.NeighboursFour
    case EvacuationNeighbourhood.Eight => UiIcon.NeighboursEight
  }

  private def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  /** While simulating, the run of the floor with its settings as they are now, which each change of them and choosing the
    * mode ask for: the run the answer's annotation measured. The one place that runs it.
    */
  private val run: Signal[Loadable[Option[EvacuationRun]]] = LoadableSignals.latestOf(
    answer.signal.distinctBy(value => (value.floor, value.settings)).combineWith(modes.chosen)
      .map((value, chosen) => Option.when(chosen == SimulatorMode.Simulate)(value)).distinct) {
    case None => Future.successful(None)
    case Some(asked) => fullInfo.interactions.feedback(interaction).annotationReader(asked)
      .annotation(AnnotationFormat.EvacuationGridRunFormat, AnnotationRequest.OfAnswer, force = true)
      .flatMap(EvacuationRun.of).map(Some(_))
  }

  /** The run that can be played: none before it is computed and while building. */
  private val played: Signal[Option[EvacuationRun]] = run.map(_.toOption.flatten)

  /** Plays the run's steps as the user's settings say, 350 ms a step at normal speed. */
  private val player = StepPlayer.keepingPosition(played.map(_.fold(0)(_.result.steps)),
    config.signal.map(settings => PlayerConfig(loop = settings.loop, interval = 350.millis / settings.playbackSpeed.max(1))))

  /** The run while its end is shown. */
  private val ended: Signal[Option[EvacuationRun]] = played.combineWith(player.atEnd).map((run, end) => run.filter(_ => end))

  /** The run shown to its end last. */
  private val watched = Var(Option.empty[EvacuationRun])

  /** The run once it was shown to its end, also while it plays over again: it can be recorded. */
  private val recordable: Signal[Option[EvacuationRun]] = played.combineWith(watched.signal).map((run, seen) => run.filter(seen.contains))

  /** The floor at the step shown, before a run the answer's. */
  private val floor: Signal[EvaFloorMap] = played.combineWith(player.position, answer.signal)
    .map((run, step, value) => run.fold(value.floor.floorMap)(_.floorAfter(step))).distinct

  /** How far the shown run is, or how it ended. */
  private def position: Signal[String] = LabelSelection.formatted(
    player.position.combineWith(floor, ended),
    "evacuationPlaying" +: EvacuationOutcome.values.toSeq.map(outcome => s"evacuation$outcome"), (key => t(key)))((step, floor, result) =>
    Some(result.fold("evacuationPlaying")(run => s"evacuation${run.result.outcome}") -> Seq(step.toString, floor.persons.size.toString)))

  /** The floor the player shows, drawn in a sprite map of the answer's layout. */
  private def floorCanvas: Element =
    div(onMountInsert(context => child <-- answer.signal.map(_.floor.spriteMap.id.layout).distinct.map(layout => EvaFloorCanvas(
      fullInfo, layout, floor.observe(context.owner), Val(Nil), TileMapController.noopController))))

  override def getDomElement(): Element = modes.area(
    onMountCallback(ctx => {
      plan.signal.changes.foreach(floor => if (answer.now().floor != floor) answer.update(_.copy(floor = floor)))(using ctx.owner)
      answer.signal.changes.foreach(value => if (plan.now() != value.floor) plan.set(value.floor))(using ctx.owner)
    }), player.binder, ended.changes.collectSome --> watched.someWriter) {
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
          AnswerHistory.button(UiIcon.Reset, t("evacuationRestart"), disabled <-- player.atStart, onClick.mapTo(PlayerMove.First) --> player.move),
          AnswerHistory.button(UiIcon.HistoryBack, t("evacuationPrevious"), disabled <-- player.atStart, onClick.mapTo(PlayerMove.Previous) --> player.move),
          AnswerHistory.button(UiIcon.Run, t("evacuationPlay"), disabled <-- player.playing.combineWith(player.last).map((playing, last) => playing || last == 0), onClick.mapToUnit --> player.toggle),
          AnswerHistory.button(UiIcon.Pause, t("evacuationPause"), disabled <-- player.playing.map(!_), onClick.mapToUnit --> player.toggle),
          AnswerHistory.button(UiIcon.HistoryForward, t("evacuationNext"), disabled <-- player.atEnd, onClick.mapTo(PlayerMove.Next) --> player.move)),
        p(role := "status", aria.live := "polite", text <-- run.flatMapSwitch {
          case Loadable.Pending => t("evacuationComputing")
          case Loadable.Ready(_) => position
          case failed: Loadable.Failed => fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFailed"), Seq(failed.message))
        }))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardMeasurements"),
      SideTabControls.fields(t("evacuationRunLabel") -> input(typ := "text", maxLength := 80, value <-- labelDraft.signal, onInput.mapToValue --> labelDraft)),
      SideTabControls.tools(SideTabControls.iconButton(UiIcon.Save, t("evacuationRecord"),
        disabled <-- recordable.combineWith(labelDraft.signal, answer.signal)
          .map((run, label, value) => run.isEmpty || label.trim.isEmpty || value.measurements.size >= EvacuationExperiment.maxMeasurements),
        onClick.compose(_.sample(recordable, labelDraft.signal)) --> { (run, label) =>
          run.foreach(shown => answer.update(_.record(shown.measurement(label))))
          labelDraft.set("")
        })),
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
