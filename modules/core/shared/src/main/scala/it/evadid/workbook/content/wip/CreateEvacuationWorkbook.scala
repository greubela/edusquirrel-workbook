package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.evacuation.*
import it.evadid.workbook.interactions.plot.{CoordinatePlotInteraction, PlotAxis}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.TodoLabel
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors

/** The grid-automaton PDF as a digital workbook; how it follows the PDF: docs/lookandfeel/workbooks/evacuation.md. Its
  * answers keep their IDs ([[keptId]]); boxes and texts follow the edition's scheme.
  */
case class CreateEvacuationWorkbook() extends NativeEditionFactory {
  override val workbookId = WorkbookId("workbookEvacuation")

  override protected def group: String = "evacuationWorkbook"

  override protected def idPrefix: String = "evacuation"

  private def input(name: String) = createTextInput(keptId(name))

  /** The prompt `key` followed by the text answer `name`. */
  private def prompted(scope: String, key: String, name: String): List[WorkbookElement] = List(text(scope, key), input(name))

  private def simulation(name: String, floor: EvacuationFloorPlan) =
    EvacuationSimulationInteraction(keptId(name), EvacuationExperiment(floor))

  private def doorPlot(name: String, title: String): CoordinatePlotInteraction = CoordinatePlotInteraction(keptId(name),
    id(title), id("doorWidthAxis"), id("doorWidthTimeAxis"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10))

  private def relationship(name: String, prompt: String): WorkbookContentChoiceInteraction = contentChoice(keptId(name),
    id(prompt), List("Linear", "Quadratic", "Exponential", "Inverse", "Direct", "Other").map(kind => id(s"relationship$kind")))

  /** p. 6 III and IV: the factors of p. 6 II (at most three) that decide a situation. */
  private def decisiveFactors(name: String, prompt: String) = contentChoice(keptId(name), id(prompt),
    (CreateEvacuationWorkbook.factors :+ "Own").map(factor => id(s"factor$factor")), allowMultiple = true)

  override def createWorkbook: Workbook = workbook(group + "/title", List(foreword, dryRuns, gridAutomaton,
    schoolImprovements, lockers, doorWidth, masterplan, modelAudit, experts, further), User.AndreGreubel)

  private def foreword: WorkbookSection = {
    val s = "foreword"
    section(s, box(s, "foreword", "forewordTitle",
      text(s, "forewordLetter"), text(s, "forewordMotivation"), text(s, "forewordNewspaper"), text(s, "forewordFirstSteps")))
  }

  private def dryRuns: WorkbookSection = {
    val s = "dryRuns"
    section(s,
      box(s, "orderly", "dryRunsTitle", prompted(s, "dryRunsOrderlyTask", "dry-orderly")*),
      box(s, "factors", "dryRunsFactorsTitle", (text(s, "dryRunsFactorsTask") ::
        CreateEvacuationWorkbook.factors.map(factor => checklist(keptId(s"factor-${nameFromKey(factor)}"), group + s"/factor$factor")).toList :::
        prompted(s, "dryRunsOwnFactorsTask", "own-factors"))*),
      box(s, "decisive", "dryRunsDecisiveTitle",
        info(s, "longWalksTodo", "todoTitle", "dryRunsLongWalksMissing", TodoLabel),
        decisiveFactors("decisive-long-walks", "dryRunsLongWalksTask"),
        text(s, "dryRunsSportsHallSketch"),
        decisiveFactors("decisive-sports-hall", "dryRunsSportsHallTask")))
  }

  private def gridAutomaton: WorkbookSection = {
    val s = "gridAutomaton"
    section(s,
      box(s, "classroom", "gridAutomatonClassroomTitle",
        text(s, "gridAutomatonClassroomTask"), EvacuationConstructFloorInteraction(keptId("own-floor"))),
      box(s, "sportsHall", "gridAutomatonSportsHallTitle", (
        List(text(s, "gridAutomatonSportsHallTask"), simulation("sports-hall-run", CreateEvacuationWorkbook.sportsHall)) ++
          prompted(s, "gridAutomatonStepsMeaning", "steps-meaning") ++ prompted(s, "gridAutomatonStepsCount", "steps-count"))*),
      box(s, "time", "gridAutomatonTimeTitle", prompted(s, "gridAutomatonTimeTask", "time-derivation")*),
      box(s, "assumptions", "gridAutomatonAssumptionsTitle", (
        prompted(s, "gridAutomatonSpeedClaims", "speed-claims") ++ prompted(s, "gridAutomatonSportsHallTime", "sports-hall-time"))*))
  }

  private def schoolImprovements: WorkbookSection = {
    val s = "schoolImprovements"
    section(s, box(s, "saferSchool", "schoolImprovementsTitle", text(s, "schoolImprovementsIntro")))
  }

  private def lockers: WorkbookSection = {
    val s = "lockers"
    section(s,
      box(s, "lockers", "lockersTitle", (
        List(text(s, "lockersTask"), text(s, "lockersFigure"),
          contentChoice(keptId("lockers-choice"), id("lockersChoice"),
            List("TopLeft", "TopRight", "BottomLeft", "BottomRight").map(locker => id(s"lockers$locker")), allowMultiple = true)) ++
          prompted(s, "lockersPredictionQuestion", "lockers-prediction") ++
          List(text(s, "lockersTest"), simulation("lockers-experiment", CreateEvacuationWorkbook.sportsHall)) ++
          prompted(s, "lockersResultsTask", "lockers-results"))*),
      box(s, "gaps", "lockersGapsTitle", (
        prompted(s, "lockersGapsPrediction", "gaps-prediction") ++ prompted(s, "lockersGapsResults", "gaps-results"))*))
  }

  private def doorWidth: WorkbookSection = {
    val s = "doorWidth"
    section(s,
      box(s, "effect", "doorWidthTitle", (
        List(text(s, "doorWidthTask"),
          doorPlot("door-prediction-plot", "doorWidthPredictionPlot"),
          relationship("door-prediction-relationship", "doorWidthPredictedRelationship")) ++
          prompted(s, "doorWidthPrediction", "door-prediction") ++
          List(text(s, "doorWidthTest"),
            simulation("door-experiment", CreateEvacuationWorkbook.sportsHall),
            doorPlot("door-observation-plot", "doorWidthObservationPlot"),
            relationship("door-observation-relationship", "doorWidthObservedRelationship")) ++
          prompted(s, "doorWidthResults", "door-results"))*),
      box(s, "faster", "doorWidthFasterTitle",
        text(s, "doorWidthFasterTask"), text(s, "doorWidthFasterDiagram"), input("faster-research")))
  }

  private def masterplan: WorkbookSection = {
    val s = "masterplan"
    section(s, box(s, "budget", "masterplanTitle", (
      List(text(s, "masterplanTask"), text(s, "masterplanQuote")) ++
        CreateEvacuationWorkbook.budgetMeasures.map(measure => checklist(keptId(s"budget-$measure"), group + s"/budget$measure")) ++
        prompted(s, "masterplanJustification", "budget-plan"))*))
  }

  private def modelAudit: WorkbookSection = {
    val s = "modelAudit"

    /** p. 18–19: one movement difference between the model's dots and real people. */
    def movementFactor(n: Int, extra: Seq[WorkbookElement]) = {
      val factor = s"factor$n"
      def prompt(part: String) = textAs(s, s"$factor-$part-prompt", s"modelAuditFactor${part.capitalize}")
      box(s, factor, s"modelAuditFactor${n}Title", (extra ++ List(
        prompt("description"), input(s"$factor-description"),
        contentChoice(keptId(s"$factor-direction"), id("modelAuditFactorDirection"),
          List(id("modelAuditFaster"), id("modelAuditSlower"))),
        prompt("amount"), input(s"$factor-amount"),
        prompt("rating"), input(s"$factor-rating")))*)
    }

    section(s,
      box(s, "audit", "modelAuditTitle", (text(s, "modelAuditIntro") :: prompted(s, "modelAuditOrderTask", "order"))*),
      box(s, "movement", "modelAuditMovementTitle", text(s, "modelAuditMovementTask"), text(s, "modelAuditFactor1Example")),
      movementFactor(2, List(text(s, "modelAuditNeighbourTask"),
        simulation("neighbours-experiment", CreateEvacuationWorkbook.diagonalRoom))),
      movementFactor(3, prompted(s, "modelAuditFactorName", "factor3-name")))
  }

  private def experts: WorkbookSection = {
    val s = "experts"
    section(s, box(s, "stumble", "expertsStumbleTitle", (
      List(text(s, "expertsStumbleTask"),
        contentChoice(keptId("stumble-possible"), id("expertsStumblePossible"), List(id("expertsStumbleYes"), id("expertsStumbleNo")))) ++
        prompted(s, "expertsStumbleChange", "stumble-analysis"))*))
  }

  private def further: WorkbookSection = {
    val s = "further"
    section(s,
      box(s, "prediction", "furtherPredictionTitle", prompted(s, "furtherPrediction", "prediction")*),
      // The simulator's card and the test workbook show the same title and task.
      container(eid(s, "corridor-box"), DigitalWorkbooks("evacuationSimulationTitle").fullId, List(
        contentDisplay(eid(s, "experiment-task"), DigitalWorkbooks("evacuationExperimentTask").fullId),
        simulation("layout-experiment", CreateEvacuationWorkbook.corridor)) ++ prompted(s, "furtherComparison", "comparison")),
      box(s, "limits", "furtherLimitsTitle", (
        prompted(s, "furtherLimitsTask", "model-limits") ++ prompted(s, "furtherTransferTask", "transfer"))*),
      box(s, "proposals", "schoolImprovementsTitle", prompted(s, "furtherSchoolTask", "school-proposals")*))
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
