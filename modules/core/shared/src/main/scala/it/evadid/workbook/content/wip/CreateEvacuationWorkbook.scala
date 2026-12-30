package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.evacuation.*
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.plot.PlotAxis
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors

/** Partial adaptation of the original grid-automaton PDF. The classic PDF remains available. */
case class CreateEvacuationWorkbook() extends WorkbookFactory {
  override val workbookId = WorkbookId("workbookEvacuation")

  private def doorPlot(id: String, title: String): CoordinatePlotInteraction = CoordinatePlotInteraction(ElementId(id),
    LanguageMapContentId(s"digitalWorkbooks/$title"), LanguageMapContentId("digitalWorkbooks/evacuationDoorWidth"),
    LanguageMapContentId("digitalWorkbooks/evacuationDoorTime"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10))

  private def relationship(id: String, prompt: String): WorkbookContentChoiceInteraction = contentChoice(ElementId(id),
    LanguageMapContentId(s"digitalWorkbooks/$prompt"),
    List("Linear", "Quadratic", "Exponential", "Inverse", "Direct", "Other")
      .map(kind => LanguageMapContentId(s"digitalWorkbooks/plotRelationship$kind")))

  override def createWorkbook: Workbook = workbook("digitalWorkbooks/evacuationWorkbookTitle", List(
    section(ElementId("evacuation-introduction"), "digitalWorkbooks/evacuationIntroduction", List(
      container(ElementId("evacuation-model-prediction"), "digitalWorkbooks/evacuationIntroduction", List(
        contentDisplay(ElementId("evacuation-prediction-question"), "digitalWorkbooks/evacuationPrediction"), createTextInput(ElementId("evacuation-prediction")))))),
    section(ElementId("evacuation-experiment"), "digitalWorkbooks/evacuationSimulationTitle", List(
      container(ElementId("evacuation-corridor-experiment"), "digitalWorkbooks/evacuationSimulationTitle", List(
        contentDisplay(ElementId("evacuation-simulation-instructions"), "digitalWorkbooks/evacuationExperimentTask"),
        EvacuationSimulationInteraction(ElementId("evacuation-layout-experiment"), EvacuationExperiment(CreateEvacuationWorkbook.corridor)),
        contentDisplay(ElementId("evacuation-comparison-question"), "digitalWorkbooks/evacuationComparison"), createTextInput(ElementId("evacuation-comparison")))))),
    section(ElementId("evacuation-model-time"), "digitalWorkbooks/evacuationTimeTitle", List(
      container(ElementId("evacuation-steps-to-time"), "digitalWorkbooks/evacuationTimeTitle", List(
        contentDisplay(ElementId("evacuation-time-derivation-task"), "digitalWorkbooks/evacuationTimeTask"), createTextInput(ElementId("evacuation-time-derivation")),
        contentDisplay(ElementId("evacuation-speed-claims-task"), "digitalWorkbooks/evacuationSpeedClaims"), createTextInput(ElementId("evacuation-speed-claims")))))),
    section(ElementId("evacuation-construction"), "digitalWorkbooks/evacuationTitle", List(
      container(ElementId("evacuation-construct-floor-box"), "digitalWorkbooks/evacuationTitle", List(
        contentDisplay(ElementId("evacuation-construct-floor-instructions"), "digitalWorkbooks/evacuationExampleTask"),
        EvacuationConstructFloorInteraction(ElementId("evacuation-own-floor")))))),
    section(ElementId("evacuation-limits"), "digitalWorkbooks/evacuationLimitsTitle", List(
      container(ElementId("evacuation-question-model"), "digitalWorkbooks/evacuationLimitsTitle", List(
        contentDisplay(ElementId("evacuation-model-limits-question"), "digitalWorkbooks/evacuationLimitsTask"), createTextInput(ElementId("evacuation-model-limits")),
        contentDisplay(ElementId("evacuation-transfer-question"), "digitalWorkbooks/evacuationTransferTask"), createTextInput(ElementId("evacuation-transfer")))))),
    section(ElementId("evacuation-school-improvements"), "digitalWorkbooks/evacuationSchoolTitle", List(
      container(ElementId("evacuation-safer-school"), "digitalWorkbooks/evacuationSchoolTitle", List(
        contentDisplay(ElementId("evacuation-school-proposals-task"), "digitalWorkbooks/evacuationSchoolTask"), createTextInput(ElementId("evacuation-school-proposals")))))),
    section(ElementId("evacuation-lockers"), "digitalWorkbooks/evacuationLockersTitle", List(
      container(ElementId("evacuation-lockers-or-gaps"), "digitalWorkbooks/evacuationLockersTitle", List(
        contentDisplay(ElementId("evacuation-lockers-layout-provenance"), "digitalWorkbooks/evacuationLayoutProvenance"),
        contentDisplay(ElementId("evacuation-lockers-figure"), "digitalWorkbooks/evacuationLockersFigure"),
        contentDisplay(ElementId("evacuation-lockers-prediction-question"), "digitalWorkbooks/evacuationLockersPrediction"), createTextInput(ElementId("evacuation-lockers-prediction")),
        EvacuationSimulationInteraction(ElementId("evacuation-lockers-experiment"), EvacuationExperiment(CreateEvacuationWorkbook.sportsHall)),
        contentDisplay(ElementId("evacuation-lockers-results-task"), "digitalWorkbooks/evacuationLockersResults"), createTextInput(ElementId("evacuation-lockers-results")),
        contentDisplay(ElementId("evacuation-gaps-prediction-question"), "digitalWorkbooks/evacuationGapsPrediction"), createTextInput(ElementId("evacuation-gaps-prediction")),
        contentDisplay(ElementId("evacuation-gaps-results-task"), "digitalWorkbooks/evacuationGapsResults"), createTextInput(ElementId("evacuation-gaps-results")))))),
    section(ElementId("evacuation-door-width"), "digitalWorkbooks/evacuationDoorTitle", List(
      container(ElementId("evacuation-door-width-effect"), "digitalWorkbooks/evacuationDoorTitle", List(
        contentDisplay(ElementId("evacuation-door-layout-provenance"), "digitalWorkbooks/evacuationLayoutProvenance"),
        contentDisplay(ElementId("evacuation-door-prediction-question"), "digitalWorkbooks/evacuationDoorPrediction"), createTextInput(ElementId("evacuation-door-prediction")),
        doorPlot("evacuation-door-prediction-plot", "evacuationDoorPredictionPlot"),
        relationship("evacuation-door-prediction-relationship", "plotPredictedRelationship"),
        EvacuationSimulationInteraction(ElementId("evacuation-door-experiment"), EvacuationExperiment(CreateEvacuationWorkbook.sportsHall)),
        contentDisplay(ElementId("evacuation-door-results-task"), "digitalWorkbooks/evacuationDoorResults"), createTextInput(ElementId("evacuation-door-results")),
        doorPlot("evacuation-door-observation-plot", "evacuationDoorObservationPlot"),
        relationship("evacuation-door-observation-relationship", "plotObservedRelationship"))))),
    section(ElementId("evacuation-masterplan"), "digitalWorkbooks/evacuationBudgetTitle", List(
      container(ElementId("evacuation-budget"), "digitalWorkbooks/evacuationBudgetTitle", List(
        contentDisplay(ElementId("evacuation-budget-task"), "digitalWorkbooks/evacuationBudgetTask")) ++
        CreateEvacuationWorkbook.budgetMeasures.map { id =>
          checklist(ElementId(s"evacuation-budget-$id"), s"digitalWorkbooks/evacuationBudget$id")
        } ++ List(contentDisplay(ElementId("evacuation-budget-justification-task"), "digitalWorkbooks/evacuationBudgetJustification"), createTextInput(ElementId("evacuation-budget-plan")))))),
    section(ElementId("evacuation-model-audit"), "digitalWorkbooks/evacuationAuditTitle", List(
      container(ElementId("evacuation-audit"), "digitalWorkbooks/evacuationAuditTitle", List(
        contentDisplay(ElementId("evacuation-order-question"), "digitalWorkbooks/evacuationOrderTask"), createTextInput(ElementId("evacuation-order")),
        contentDisplay(ElementId("evacuation-neighbours-task"), "digitalWorkbooks/evacuationNeighbourTask"),
        EvacuationSimulationInteraction(ElementId("evacuation-neighbours-experiment"), EvacuationExperiment(CreateEvacuationWorkbook.diagonalRoom)),
        createTextInput(ElementId("evacuation-neighbours-analysis")),
        contentDisplay(ElementId("evacuation-third-factor-task"), "digitalWorkbooks/evacuationThirdFactor"), createTextInput(ElementId("evacuation-third-factor")),
        contentDisplay(ElementId("evacuation-stumble-question"), "digitalWorkbooks/evacuationStumbleTask"), createTextInput(ElementId("evacuation-stumble-analysis"))))))
  ), User.AndreGreubel)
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

  /** The source PDF's sports hall (pp. 7–15): its locker corridor is the figure on p. 11, and 41 steps at 1 m/s give the
    * 20 s the PDF marks for the current door on p. 13. Its door is 1.0 m (two cells) instead of the PDF's 1.2 m. */
  // A constant preset: decoding it can only fail if DefaultFloors breaks, which the run spec catches.
  lazy val sportsHall = EvacuationFloorPlan.fromScenario(DefaultFloors.dfSportsHall40).get
  lazy val diagonalRoom = room(7, 7, Set((5, 5)), Set.empty, Set((1, 1)))

  // Stable selection IDs; the translated labels contain the quotation's costs (PDF p. 16).
  val budgetMeasures: Seq[String] = List("Training", "MoveAssembly", "AddAssembly", "WidenDoor",
    "RemoveObstacles", "HalfPeople", "AddObstacles", "Custom")
}
