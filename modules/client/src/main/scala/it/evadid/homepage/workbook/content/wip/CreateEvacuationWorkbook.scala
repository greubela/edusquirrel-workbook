package it.evadid.homepage.workbook.content.wip

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.content.WorkbookFactory
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.evacuation.*
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.plot.PlotAxis

/** Partial adaptation of the original grid-automaton PDF. The classic PDF remains available. */
case class CreateEvacuationWorkbook(fullInfo: FullInfo) extends WorkbookFactory {
  override val workbookId = "workbookEvacuation"
  private def doorPlot(id: String, title: String): CoordinatePlotInteraction = CoordinatePlotInteraction(id,
    LanguageMapContentId(s"digitalWorkbooks/$title"), LanguageMapContentId("digitalWorkbooks/evacuationDoorWidth"),
    LanguageMapContentId("digitalWorkbooks/evacuationDoorTime"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10))
  private def relationship(id: String, prompt: String): WorkbookContentChoiceInteraction = contentChoice(id,
    LanguageMapContentId(s"digitalWorkbooks/$prompt"),
    List("Linear", "Quadratic", "Exponential", "Inverse", "Direct", "Other")
      .map(kind => LanguageMapContentId(s"digitalWorkbooks/plotRelationship$kind")))
  override def createWorkbook: Workbook = workbook("digitalWorkbooks/evacuationWorkbookTitle", List(
    section("evacuation-introduction", "digitalWorkbooks/evacuationIntroduction", List(
      container("digitalWorkbooks/evacuationIntroduction", List(
        contentDisplay("digitalWorkbooks/evacuationScope"),
        contentDisplay("digitalWorkbooks/evacuationPrediction"), createTextInput("evacuation-prediction"))))),
    section("evacuation-experiment", "digitalWorkbooks/evacuationSimulationTitle", List(
      container("digitalWorkbooks/evacuationSimulationTitle", List(
        contentDisplay("digitalWorkbooks/evacuationExperimentTask"),
        EvacuationSimulationInteraction("evacuation-layout-experiment", EvacuationExperiment(CreateEvacuationWorkbook.corridor)),
        contentDisplay("digitalWorkbooks/evacuationComparison"), createTextInput("evacuation-comparison"))))),
    section("evacuation-model-time", "digitalWorkbooks/evacuationTimeTitle", List(
      container("digitalWorkbooks/evacuationTimeTitle", List(
        contentDisplay("digitalWorkbooks/evacuationTimeTask"), createTextInput("evacuation-time-derivation"),
        contentDisplay("digitalWorkbooks/evacuationSpeedClaims"), createTextInput("evacuation-speed-claims"))))),
    section("evacuation-construction", "digitalWorkbooks/evacuationTitle", List(
      container("digitalWorkbooks/evacuationTitle", List(
        contentDisplay("digitalWorkbooks/evacuationExampleTask"),
        EvacuationConstructFloorInteraction("evacuation-own-floor"))))),
    section("evacuation-limits", "digitalWorkbooks/evacuationLimitsTitle", List(
      container("digitalWorkbooks/evacuationLimitsTitle", List(
        contentDisplay("digitalWorkbooks/evacuationLimitsTask"), createTextInput("evacuation-model-limits"),
        contentDisplay("digitalWorkbooks/evacuationTransferTask"), createTextInput("evacuation-transfer"))))),
    section("evacuation-school-improvements", "digitalWorkbooks/evacuationSchoolTitle", List(
      container("digitalWorkbooks/evacuationSchoolTitle", List(
        contentDisplay("digitalWorkbooks/evacuationSchoolTask"), createTextInput("evacuation-school-proposals"))))),
    section("evacuation-lockers", "digitalWorkbooks/evacuationLockersTitle", List(
      container("digitalWorkbooks/evacuationLockersTitle", List(
        contentDisplay("digitalWorkbooks/evacuationLayoutProvenance"),
        contentDisplay("digitalWorkbooks/evacuationLockersPrediction"), createTextInput("evacuation-lockers-prediction"),
        EvacuationSimulationInteraction("evacuation-lockers-experiment", EvacuationExperiment(CreateEvacuationWorkbook.lockerHall)),
        contentDisplay("digitalWorkbooks/evacuationLockersResults"), createTextInput("evacuation-lockers-results"),
        contentDisplay("digitalWorkbooks/evacuationGapsPrediction"), createTextInput("evacuation-gaps-prediction"),
        contentDisplay("digitalWorkbooks/evacuationGapsResults"), createTextInput("evacuation-gaps-results"))))),
    section("evacuation-door-width", "digitalWorkbooks/evacuationDoorTitle", List(
      container("digitalWorkbooks/evacuationDoorTitle", List(
        contentDisplay("digitalWorkbooks/evacuationLayoutProvenance"),
        contentDisplay("digitalWorkbooks/evacuationDoorPrediction"), createTextInput("evacuation-door-prediction"),
        doorPlot("evacuation-door-prediction-plot", "evacuationDoorPredictionPlot"),
        relationship("evacuation-door-prediction-relationship", "plotPredictedRelationship"),
        EvacuationSimulationInteraction("evacuation-door-experiment", EvacuationExperiment(CreateEvacuationWorkbook.narrowDoorHall)),
        contentDisplay("digitalWorkbooks/evacuationDoorResults"), createTextInput("evacuation-door-results"),
        doorPlot("evacuation-door-observation-plot", "evacuationDoorObservationPlot"),
        relationship("evacuation-door-observation-relationship", "plotObservedRelationship"))))),
    section("evacuation-masterplan", "digitalWorkbooks/evacuationBudgetTitle", List(
      container("digitalWorkbooks/evacuationBudgetTitle", List(
        contentDisplay("digitalWorkbooks/evacuationBudgetTask")) ++
        CreateEvacuationWorkbook.budgetMeasures.map { id =>
          checklist(s"digitalWorkbooks/evacuationBudget$id", s"evacuation-budget-$id")
        } ++ List(contentDisplay("digitalWorkbooks/evacuationBudgetJustification"), createTextInput("evacuation-budget-plan"))))),
    section("evacuation-model-audit", "digitalWorkbooks/evacuationAuditTitle", List(
      container("digitalWorkbooks/evacuationAuditTitle", List(
        contentDisplay("digitalWorkbooks/evacuationOrderTask"), createTextInput("evacuation-order"),
        contentDisplay("digitalWorkbooks/evacuationNeighbourTask"),
        EvacuationSimulationInteraction("evacuation-neighbours-experiment", EvacuationExperiment(CreateEvacuationWorkbook.diagonalRoom)),
        createTextInput("evacuation-neighbours-analysis"),
        contentDisplay("digitalWorkbooks/evacuationThirdFactor"), createTextInput("evacuation-third-factor"),
        contentDisplay("digitalWorkbooks/evacuationStumbleTask"), createTextInput("evacuation-stumble-analysis")))))
  ), User.AndreGreubel)
}
object CreateEvacuationWorkbook {
  // Narrow corridor: deterministic one-person-wide bottleneck, not a reconstruction of the PDF sports hall.
  val corridor = EvacuationFloorPlan(7, 3,
    List.fill(7)(EvacuationTile.Wall) ++
      List.fill(6)(EvacuationTile.Floor) ++ List(EvacuationTile.Exit) ++ List.fill(7)(EvacuationTile.Wall),
    Set(7, 8, 9, 10))

  // Authored comparison layouts: source PDF sports-hall geometry is not yet reproduced.
  private def room(cols: Int, rows: Int, exits: Set[(Int, Int)], walls: Set[(Int, Int)], people: Set[(Int, Int)]): EvacuationFloorPlan =
    EvacuationFloorPlan(cols, rows, (for (y <- 0 until rows; x <- 0 until cols) yield {
      if (exits((x, y))) EvacuationTile.Exit
      else if (x == 0 || x == cols - 1 || y == 0 || y == rows - 1 || walls((x, y))) EvacuationTile.Wall
      else EvacuationTile.Floor
    }).toList, people.map { case (x, y) => y * cols + x })

  val lockerHall = room(11, 9, Set((10, 4), (10, 5)),
    Set((4, 3), (6, 3), (4, 5), (6, 5)),
    Set((1, 2), (2, 2), (1, 4), (2, 4), (1, 6), (2, 6)))
  val narrowDoorHall = lockerHall.copy(tiles = lockerHall.tiles.updated(5 * 11 + 10, EvacuationTile.Wall))
  val diagonalRoom = room(7, 7, Set((5, 5)), Set.empty, Set((1, 1)))

  // Stable selection IDs; the translated labels contain the quotation's costs (PDF p. 16).
  val budgetMeasures: Seq[String] = List("Training", "MoveAssembly", "AddAssembly", "WidenDoor",
    "RemoveObstacles", "HalfPeople", "AddObstacles", "Custom")
}
