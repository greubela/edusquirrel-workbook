package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookId}
import it.evadid.workbook.session.user.User
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.evacuation.*
import it.evadid.workbook.interactions.plot.{CoordinatePlotInteraction, PlotAxis}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.TodoLabel
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
import it.evadid.workbook.abstractions.WorkbookContentLabel

/** The grid-automaton PDF as a digital workbook; how it follows the PDF: docs/lookandfeel/workbooks/evacuation.md. */
case class CreateEvacuationWorkbook() extends WorkbookFactory {
  override val workbookId = WorkbookId("workbookEvacuation")

  private val group = "evacuationWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  private def simulation(elementId: ElementId, floor: EvacuationFloorPlan) =
    EvacuationSimulationInteraction(elementId, EvacuationExperiment(floor))

  private def doorPlot(elementId: ElementId, title: String): CoordinatePlotInteraction = CoordinatePlotInteraction(elementId,
    key(title), key("doorWidthAxis"), key("doorWidthTimeAxis"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10))

  private def relationship(elementId: ElementId, prompt: String): WorkbookContentChoiceInteraction = WorkbookContentChoiceInteraction.of(elementId,
    key(prompt), List("Linear", "Quadratic", "Exponential", "Inverse", "Direct", "Other").map(kind => key(s"relationship$kind")))

  /** p. 6 III and IV: the factors of p. 6 II (at most three) that decide a situation. */
  private def decisiveFactors(elementId: ElementId, prompt: String) = WorkbookContentChoiceInteraction.of(elementId, key(prompt),
    (CreateEvacuationWorkbook.factors :+ "Own").map(factor => key(s"factor$factor")), allowMultiple = true)

  override def createWorkbook: Workbook = workbook(key("title"), List(foreword, dryRuns, gridAutomaton,
    schoolImprovements, lockers, doorWidth, masterplan, modelAudit, experts, further), User.AndreGreubel)

  private def foreword: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-foreword"), key("forewordTitle"), List(
      ExerciseContainer(ElementId("evacuation-foreword-box"), key("forewordTitle"), List(
        ContentDisplay.text(ElementId("evacuation-foreword-letter"), key("forewordLetter")),
        ContentDisplay.text(ElementId("evacuation-foreword-motivation"), key("forewordMotivation")),
        ContentDisplay.text(ElementId("evacuation-foreword-newspaper"), key("forewordNewspaper")),
        ContentDisplay.text(ElementId("evacuation-foreword-first-steps"), key("forewordFirstSteps"))))))
  }

  private def dryRuns: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-dry-runs"), key("dryRunsTitle"), List(
      ExerciseContainer(ElementId("evacuation-dry-runs-orderly-box"), key("dryRunsTitle"), TextInteraction.question(key("dryRunsOrderlyTask"), ElementId("evacuation-dry-orderly"))),
      ExerciseContainer(ElementId("evacuation-dry-runs-factors-box"), key("dryRunsFactorsTitle"), (ContentDisplay.text(ElementId("evacuation-dry-runs-factors-task"), key("dryRunsFactorsTask")) ::
        CreateEvacuationWorkbook.factors.map(factor => LabeledCheckboxInteraction(ElementId(s"evacuation-factor-${nameFromKey(factor)}"), key(s"factor$factor"))).toList :::
        TextInteraction.question(key("dryRunsOwnFactorsTask"), ElementId("evacuation-own-factors")))),
      ExerciseContainer(ElementId("evacuation-dry-runs-decisive-box"), key("dryRunsDecisiveTitle"), List(
        LabeledWorkbookElement.text(ElementId("evacuation-dry-runs-long-walks-todo-box"), key("todoTitle"), key("dryRunsLongWalksMissing"), TodoLabel),
        decisiveFactors(ElementId("evacuation-decisive-long-walks"), "dryRunsLongWalksTask"),
        ContentDisplay.text(ElementId("evacuation-dry-runs-sports-hall-sketch"), key("dryRunsSportsHallSketch")),
        decisiveFactors(ElementId("evacuation-decisive-sports-hall"), "dryRunsSportsHallTask")))))
  }

  private def gridAutomaton: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-grid-automaton"), key("gridAutomatonTitle"), List(
      ExerciseContainer(ElementId("evacuation-grid-automaton-classroom-box"), key("gridAutomatonClassroomTitle"), List(
        ContentDisplay.text(ElementId("evacuation-grid-automaton-classroom-task"), key("gridAutomatonClassroomTask")),
        EvacuationConstructFloorInteraction(ElementId("evacuation-own-floor")))),
      ExerciseContainer(ElementId("evacuation-grid-automaton-sports-hall-box"), key("gridAutomatonSportsHallTitle"), (
        List(ContentDisplay.text(ElementId("evacuation-grid-automaton-sports-hall-task"), key("gridAutomatonSportsHallTask")), simulation(ElementId("evacuation-sports-hall-run"), CreateEvacuationWorkbook.sportsHall)) ++
          TextInteraction.question(key("gridAutomatonStepsMeaning"), ElementId("evacuation-steps-meaning")) ++ TextInteraction.question(key("gridAutomatonStepsCount"), ElementId("evacuation-steps-count")))),
      ExerciseContainer(ElementId("evacuation-grid-automaton-time-box"), key("gridAutomatonTimeTitle"), TextInteraction.question(key("gridAutomatonTimeTask"), ElementId("evacuation-time-derivation"))),
      ExerciseContainer(ElementId("evacuation-grid-automaton-assumptions-box"), key("gridAutomatonAssumptionsTitle"), (
        TextInteraction.question(key("gridAutomatonSpeedClaims"), ElementId("evacuation-speed-claims")) ++ TextInteraction.question(key("gridAutomatonSportsHallTime"), ElementId("evacuation-sports-hall-time"))))))
  }

  private def schoolImprovements: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-school-improvements"), key("schoolImprovementsTitle"), List(
      ExerciseContainer(ElementId("evacuation-school-improvements-safer-school-box"), key("schoolImprovementsTitle"), List(
        ContentDisplay.text(ElementId("evacuation-school-improvements-intro"), key("schoolImprovementsIntro"))))))
  }

  private def lockers: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-lockers"), key("lockersTitle"), List(
      ExerciseContainer(ElementId("evacuation-lockers-box"), key("lockersTitle"), (
        List(ContentDisplay.text(ElementId("evacuation-lockers-task"), key("lockersTask")), ContentDisplay.text(ElementId("evacuation-lockers-figure"), key("lockersFigure")),
          WorkbookContentChoiceInteraction.of(ElementId("evacuation-lockers-choice"), key("lockersChoice"),
            List("TopLeft", "TopRight", "BottomLeft", "BottomRight").map(locker => key(s"lockers$locker")), allowMultiple = true)) ++
          TextInteraction.question(key("lockersPredictionQuestion"), ElementId("evacuation-lockers-prediction")) ++
          List(ContentDisplay.text(ElementId("evacuation-lockers-test"), key("lockersTest")), simulation(ElementId("evacuation-lockers-experiment"), CreateEvacuationWorkbook.sportsHall)) ++
          TextInteraction.question(key("lockersResultsTask"), ElementId("evacuation-lockers-results")))),
      ExerciseContainer(ElementId("evacuation-lockers-gaps-box"), key("lockersGapsTitle"), (
        TextInteraction.question(key("lockersGapsPrediction"), ElementId("evacuation-gaps-prediction")) ++ TextInteraction.question(key("lockersGapsResults"), ElementId("evacuation-gaps-results"))))))
  }

  private def doorWidth: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-door-width"), key("doorWidthTitle"), List(
      ExerciseContainer(ElementId("evacuation-door-width-effect-box"), key("doorWidthTitle"), (
        List(ContentDisplay.text(ElementId("evacuation-door-width-task"), key("doorWidthTask")),
          doorPlot(ElementId("evacuation-door-prediction-plot"), "doorWidthPredictionPlot"),
          relationship(ElementId("evacuation-door-prediction-relationship"), "doorWidthPredictedRelationship")) ++
          TextInteraction.question(key("doorWidthPrediction"), ElementId("evacuation-door-prediction")) ++
          List(ContentDisplay.text(ElementId("evacuation-door-width-test"), key("doorWidthTest")),
            simulation(ElementId("evacuation-door-experiment"), CreateEvacuationWorkbook.sportsHall),
            doorPlot(ElementId("evacuation-door-observation-plot"), "doorWidthObservationPlot"),
            relationship(ElementId("evacuation-door-observation-relationship"), "doorWidthObservedRelationship")) ++
          TextInteraction.question(key("doorWidthResults"), ElementId("evacuation-door-results")))),
      ExerciseContainer(ElementId("evacuation-door-width-faster-box"), key("doorWidthFasterTitle"), List(
        ContentDisplay.text(ElementId("evacuation-door-width-faster-task"), key("doorWidthFasterTask")),
        ContentDisplay.text(ElementId("evacuation-door-width-faster-diagram"), key("doorWidthFasterDiagram")),
        TextInteraction(ElementId("evacuation-faster-research"))))))
  }

  private def masterplan: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-masterplan"), key("masterplanTitle"), List(
      ExerciseContainer(ElementId("evacuation-masterplan-budget-box"), key("masterplanTitle"), (
      List(ContentDisplay.text(ElementId("evacuation-masterplan-task"), key("masterplanTask")), ContentDisplay.text(ElementId("evacuation-masterplan-quote"), key("masterplanQuote"))) ++
        CreateEvacuationWorkbook.budgetMeasures.map(measure => LabeledCheckboxInteraction(ElementId(s"evacuation-budget-$measure"), key(s"budget$measure"))) ++
        TextInteraction.question(key("masterplanJustification"), ElementId("evacuation-budget-plan"))))))
  }

  private def modelAudit: WorkbookSection = {

    /** p. 18–19: one movement difference between the model's dots and real people. */
    def movementFactor(n: Int, extra: Seq[WorkbookElement]) = {
      val factor = s"factor$n"
      def prompt(part: String) = ContentDisplay.text(ElementId(s"evacuation-model-audit-$factor-$part-prompt"), key(s"modelAuditFactor${part.capitalize}"))
      ExerciseContainer(ElementId(s"evacuation-model-audit-$factor-box"), key(s"modelAuditFactor${n}Title"), extra ++ List(
        prompt("description"), TextInteraction(ElementId(s"evacuation-$factor-description")),
        WorkbookContentChoiceInteraction.of(ElementId(s"evacuation-$factor-direction"), key("modelAuditFactorDirection"),
          List(key("modelAuditFaster"), key("modelAuditSlower"))),
        prompt("amount"), TextInteraction(ElementId(s"evacuation-$factor-amount")),
        prompt("rating"), TextInteraction(ElementId(s"evacuation-$factor-rating"))))
    }

    WorkbookSection.titled(ElementId("evacuation-model-audit"), key("modelAuditTitle"), List(
      ExerciseContainer(ElementId("evacuation-model-audit-audit-box"), key("modelAuditTitle"), (ContentDisplay.text(ElementId("evacuation-model-audit-intro"), key("modelAuditIntro")) :: TextInteraction.question(key("modelAuditOrderTask"), ElementId("evacuation-order")))),
      ExerciseContainer(ElementId("evacuation-model-audit-movement-box"), key("modelAuditMovementTitle"), List(
        ContentDisplay.text(ElementId("evacuation-model-audit-movement-task"), key("modelAuditMovementTask")),
        ContentDisplay.text(ElementId("evacuation-model-audit-factor1-example"), key("modelAuditFactor1Example")))),
      movementFactor(2, List(ContentDisplay.text(ElementId("evacuation-model-audit-neighbour-task"), key("modelAuditNeighbourTask")),
        simulation(ElementId("evacuation-neighbours-experiment"), CreateEvacuationWorkbook.diagonalRoom))),
      movementFactor(3, TextInteraction.question(key("modelAuditFactorName"), ElementId("evacuation-factor3-name")))))
  }

  private def experts: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-experts"), key("expertsTitle"), List(
      ExerciseContainer(ElementId("evacuation-experts-stumble-box"), key("expertsStumbleTitle"), (
      List(ContentDisplay.text(ElementId("evacuation-experts-stumble-task"), key("expertsStumbleTask")),
        WorkbookContentChoiceInteraction.of(ElementId("evacuation-stumble-possible"), key("expertsStumblePossible"), List(key("expertsStumbleYes"), key("expertsStumbleNo")))) ++
        TextInteraction.question(key("expertsStumbleChange"), ElementId("evacuation-stumble-analysis"))))))
  }

  private def further: WorkbookSection = {
    WorkbookSection.titled(ElementId("evacuation-further"), key("furtherTitle"), List(
      ExerciseContainer(ElementId("evacuation-further-prediction-box"), key("furtherPredictionTitle"), TextInteraction.question(key("furtherPrediction"), ElementId("evacuation-prediction"))),
      // The simulator's card and the test workbook show the same title and task.
      ExerciseContainer(ElementId("evacuation-further-corridor-box"), WorkbookContentLabel.DigitalWorkbooks("evacuationSimulationTitle"), List(
        ContentDisplay.text(ElementId("evacuation-further-experiment-task"), WorkbookContentLabel.DigitalWorkbooks("evacuationExperimentTask")),
        simulation(ElementId("evacuation-layout-experiment"), CreateEvacuationWorkbook.corridor)) ++ TextInteraction.question(key("furtherComparison"), ElementId("evacuation-comparison"))),
      ExerciseContainer(ElementId("evacuation-further-limits-box"), key("furtherLimitsTitle"), (
        TextInteraction.question(key("furtherLimitsTask"), ElementId("evacuation-model-limits")) ++ TextInteraction.question(key("furtherTransferTask"), ElementId("evacuation-transfer")))),
      ExerciseContainer(ElementId("evacuation-further-proposals-box"), key("schoolImprovementsTitle"), TextInteraction.question(key("furtherSchoolTask"), ElementId("evacuation-school-proposals")))))
  }
}

object CreateEvacuationWorkbook {
  // Authored layouts drawn with evacuationGrid's default sprites, except the sports hall.

  /** A walled room; `open` cells of the border are floor instead of wall. */
  private def room(cols: Int, rows: Int, exits: Set[(Int, Int)], walls: Set[(Int, Int)], people: Set[(Int, Int)],
      open: Set[(Int, Int)] = Set.empty): EvacuationFloorPlan =
    EvacuationFloorPlan.sketched((0 until rows).map(y => (0 until cols).map(x =>
      if (exits((x, y))) 'E'
      else if (people((x, y))) 'P'
      else if ((x == 0 || x == cols - 1 || y == 0 || y == rows - 1) && !open((x, y)) || walls((x, y))) '#'
      else '.').mkString) *)

  // The rooms are built when first used, not when the catalogue first names this factory (every workbook page does).
  // Narrow corridor: deterministic one-person-wide bottleneck.
  lazy val corridor = room(7, 3, Set((6, 1)), Set.empty, Set((0, 1), (1, 1), (2, 1), (3, 1)), open = Set((0, 1)))

  /** The source PDF's sports hall; how it was identified: docs/project/digital-workbook-migration.md. */
  // A constant preset: decoding it can only fail if DefaultFloors breaks, which the run spec catches.
  lazy val sportsHall = EvacuationFloorPlan.fromScenario(DefaultFloors.dfSportsHall40).get
  lazy val diagonalRoom = room(7, 7, Set((5, 5)), Set.empty, Set((1, 1)))

  /** The factors listed on p. 6 II, as stable selection IDs. */
  val factors: Seq[String] = List("People", "AverageSpeed", "SlowestSpeed", "CorridorWidth", "DoorWidth", "DoorCount")

  // Stable selection IDs; the translated labels contain the quotation's costs (PDF p. 16).
  val budgetMeasures: Seq[String] = List("Training", "MoveAssembly", "AddAssembly", "WidenDoor",
    "RemoveObstacles", "HalfPeople", "AddObstacles", "Custom")
}
