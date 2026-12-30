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
import it.evadid.workbook.elements.display.LabeledWorkbookElement.TodoLabel
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors

/** The grid-automaton PDF (`20211110EvakuierungGitterautomat.pdf`) section by section, its texts word for word in the
  * du form; the simulators stand where the PDF sends learners to the grid automaton. Tasks of this edition that the PDF
  * lacks follow in "Weitere Aufgaben". The classic PDF remains available. */
case class CreateEvacuationWorkbook() extends WorkbookFactory {
  override val workbookId = WorkbookId("workbookEvacuation")

  private def t(key: String): String = s"digitalWorkbooks/$key"

  private def lc(key: String): LanguageMapContentId = LanguageMapContentId(t(key))

  private def show(id: String, key: String) = contentDisplay(ElementId(id), t(key))

  private def text(id: String) = createTextInput(ElementId(id))

  private def box(id: String, title: String, elements: WorkbookElement*) = container(ElementId(id), t(title), elements)

  private def simulation(id: String, floor: EvacuationFloorPlan) =
    EvacuationSimulationInteraction(ElementId(id), EvacuationExperiment(floor))

  private def doorPlot(id: String, title: String): CoordinatePlotInteraction = CoordinatePlotInteraction(ElementId(id),
    lc(title), lc("evacuationDoorWidth"), lc("evacuationDoorTime"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10))

  private def relationship(id: String, prompt: String): WorkbookContentChoiceInteraction = contentChoice(ElementId(id),
    lc(prompt), List("Linear", "Quadratic", "Exponential", "Inverse", "Direct", "Other").map(kind => lc(s"plotRelationship$kind")))

  /** p. 6 III and IV: the factors of p. 6 II (at most three) that decide a situation. */
  private def decisiveFactors(id: String, prompt: String) = contentChoice(ElementId(id), lc(prompt),
    (CreateEvacuationWorkbook.factors :+ "Own").map(factor => lc(s"evacuationFactor$factor")), allowMultiple = true)

  /** p. 18–19: one movement difference between the model's dots and real people. */
  private def movementFactor(n: Int, extra: Seq[WorkbookElement]) = {
    val id = s"evacuation-factor$n"
    box(s"$id-box", s"evacuationFactor${n}Title", (extra ++ List(
      show(s"$id-description-prompt", "evacuationFactorDescription"), text(s"$id-description"),
      contentChoice(ElementId(s"$id-direction"), lc("evacuationFactorDirection"),
        List(lc("evacuationFactorFaster"), lc("evacuationFactorSlower"))),
      show(s"$id-amount-prompt", "evacuationFactorAmount"), text(s"$id-amount"),
      show(s"$id-rating-prompt", "evacuationFactorRating"), text(s"$id-rating")))*)
  }

  override def createWorkbook: Workbook = workbook(t("evacuationWorkbookTitle"), List(
    section(ElementId("evacuation-foreword"), t("evacuationForewordTitle"), List(
      box("evacuation-foreword-box", "evacuationForewordTitle",
        show("evacuation-foreword-text", "evacuationForeword"),
        show("evacuation-motivation", "evacuationMotivation"),
        show("evacuation-newspaper", "evacuationNewspaper"),
        show("evacuation-first-steps", "evacuationFirstSteps")))),
    section(ElementId("evacuation-dry-runs"), t("evacuationDryRunsTitle"), List(
      box("evacuation-dry-orderly-box", "evacuationDryRunsTitle",
        show("evacuation-dry-orderly-task", "evacuationDryOrderlyTask"), text("evacuation-dry-orderly")),
      box("evacuation-dry-factors-box", "evacuationDryFactorsTitle", (
        show("evacuation-dry-factors-task", "evacuationDryFactorsTask") ::
          CreateEvacuationWorkbook.factors.map(factor => checklist(ElementId(s"evacuation-factor-$factor"), t(s"evacuationFactor$factor"))).toList :::
          List(show("evacuation-own-factors-task", "evacuationOwnFactorsTask"), text("evacuation-own-factors")))*),
      box("evacuation-decisive-box", "evacuationDecisiveTitle",
        labeledInstruction(ElementId("evacuation-decisive-long-walks-todo"), t("evacuationTodoTitle"), t("evacuationLongWalksMissing"), TodoLabel),
        decisiveFactors("evacuation-decisive-long-walks", "evacuationLongWalksTask"),
        show("evacuation-sports-hall-sketch", "evacuationSportsHallSketch"),
        decisiveFactors("evacuation-decisive-sports-hall", "evacuationSportsHallFactorsTask")))),
    section(ElementId("evacuation-grid-automaton"), t("evacuationGridAutomatonTitle"), List(
      box("evacuation-construct-floor-box", "evacuationClassroomTitle",
        show("evacuation-construct-floor-instructions", "evacuationClassroomTask"),
        EvacuationConstructFloorInteraction(ElementId("evacuation-own-floor"))),
      box("evacuation-sports-hall-box", "evacuationSportsHallTitle",
        show("evacuation-sports-hall-task", "evacuationSportsHallTask"),
        simulation("evacuation-sports-hall-run", CreateEvacuationWorkbook.sportsHall),
        show("evacuation-steps-meaning-prompt", "evacuationStepsMeaning"), text("evacuation-steps-meaning"),
        show("evacuation-steps-count-prompt", "evacuationStepsCount"), text("evacuation-steps-count")),
      box("evacuation-steps-to-time", "evacuationTimeTitle",
        show("evacuation-time-derivation-task", "evacuationTimeTask"), text("evacuation-time-derivation")),
      box("evacuation-assumptions", "evacuationAssumptionsTitle",
        show("evacuation-speed-claims-task", "evacuationSpeedClaims"), text("evacuation-speed-claims"),
        show("evacuation-sports-hall-time-task", "evacuationSportsHallTime"), text("evacuation-sports-hall-time")))),
    section(ElementId("evacuation-school-improvements"), t("evacuationSchoolTitle"), List(
      box("evacuation-safer-school", "evacuationSchoolTitle", show("evacuation-school-intro", "evacuationSchoolIntro")))),
    section(ElementId("evacuation-lockers"), t("evacuationLockersTitle"), List(
      box("evacuation-lockers-or-gaps", "evacuationLockersTitle",
        show("evacuation-lockers-task", "evacuationLockersTask"),
        show("evacuation-lockers-figure", "evacuationLockersFigure"),
        contentChoice(ElementId("evacuation-lockers-choice"), lc("evacuationLockersChoice"),
          List("TopLeft", "TopRight", "BottomLeft", "BottomRight").map(locker => lc(s"evacuationLocker$locker")), allowMultiple = true),
        show("evacuation-lockers-prediction-question", "evacuationLockersPrediction"), text("evacuation-lockers-prediction"),
        show("evacuation-lockers-test", "evacuationLockersTest"),
        simulation("evacuation-lockers-experiment", CreateEvacuationWorkbook.sportsHall),
        show("evacuation-lockers-results-task", "evacuationLockersResults"), text("evacuation-lockers-results")),
      box("evacuation-gaps", "evacuationGapsTitle",
        show("evacuation-gaps-prediction-question", "evacuationGapsPrediction"), text("evacuation-gaps-prediction"),
        show("evacuation-gaps-results-task", "evacuationGapsResults"), text("evacuation-gaps-results")))),
    section(ElementId("evacuation-door-width"), t("evacuationDoorTitle"), List(
      box("evacuation-door-width-effect", "evacuationDoorTitle",
        show("evacuation-door-task", "evacuationDoorTask"),
        doorPlot("evacuation-door-prediction-plot", "evacuationDoorPredictionPlot"),
        relationship("evacuation-door-prediction-relationship", "plotPredictedRelationship"),
        show("evacuation-door-prediction-question", "evacuationDoorPrediction"), text("evacuation-door-prediction"),
        show("evacuation-door-test", "evacuationDoorTest"),
        simulation("evacuation-door-experiment", CreateEvacuationWorkbook.sportsHall),
        doorPlot("evacuation-door-observation-plot", "evacuationDoorObservationPlot"),
        relationship("evacuation-door-observation-relationship", "plotObservedRelationship"),
        show("evacuation-door-results-task", "evacuationDoorResults"), text("evacuation-door-results")),
      box("evacuation-faster", "evacuationFasterTitle",
        show("evacuation-faster-task", "evacuationFasterTask"),
        show("evacuation-faster-diagram", "evacuationFasterDiagram"), text("evacuation-faster-research")))),
    section(ElementId("evacuation-masterplan"), t("evacuationBudgetTitle"), List(
      container(ElementId("evacuation-budget"), t("evacuationBudgetTitle"), List(
        show("evacuation-budget-task", "evacuationBudgetTask"), show("evacuation-budget-quote", "evacuationBudgetQuote")) ++
        CreateEvacuationWorkbook.budgetMeasures.map { id =>
          checklist(ElementId(s"evacuation-budget-$id"), t(s"evacuationBudget$id"))
        } ++ List(show("evacuation-budget-justification-task", "evacuationBudgetJustification"), text("evacuation-budget-plan"))))),
    section(ElementId("evacuation-model-audit"), t("evacuationAuditTitle"), List(
      box("evacuation-audit", "evacuationAuditTitle",
        show("evacuation-audit-intro", "evacuationAuditIntro"),
        show("evacuation-order-question", "evacuationOrderTask"), text("evacuation-order")),
      box("evacuation-movement", "evacuationMovementTitle",
        show("evacuation-movement-task", "evacuationMovementTask"),
        show("evacuation-factor1", "evacuationFactor1Example")),
      movementFactor(2, List(show("evacuation-neighbours-task", "evacuationNeighbourTask"),
        simulation("evacuation-neighbours-experiment", CreateEvacuationWorkbook.diagonalRoom))),
      movementFactor(3, List(show("evacuation-factor3-name-prompt", "evacuationFactorName"), text("evacuation-factor3-name"))))),
    section(ElementId("evacuation-experts"), t("evacuationExpertsTitle"), List(
      box("evacuation-stumble", "evacuationStumbleTitle",
        show("evacuation-stumble-question", "evacuationStumbleTask"),
        contentChoice(ElementId("evacuation-stumble-possible"), lc("evacuationStumblePossible"),
          List(lc("evacuationStumbleYes"), lc("evacuationStumbleNo"))),
        show("evacuation-stumble-change-task", "evacuationStumbleChange"), text("evacuation-stumble-analysis")))),
    section(ElementId("evacuation-further"), t("evacuationFurtherTitle"), List(
      box("evacuation-model-prediction", "evacuationIntroduction",
        show("evacuation-prediction-question", "evacuationPrediction"), text("evacuation-prediction")),
      box("evacuation-corridor-experiment", "evacuationSimulationTitle",
        show("evacuation-simulation-instructions", "evacuationExperimentTask"),
        simulation("evacuation-layout-experiment", CreateEvacuationWorkbook.corridor),
        show("evacuation-comparison-question", "evacuationComparison"), text("evacuation-comparison")),
      box("evacuation-question-model", "evacuationLimitsTitle",
        show("evacuation-model-limits-question", "evacuationLimitsTask"), text("evacuation-model-limits"),
        show("evacuation-transfer-question", "evacuationTransferTask"), text("evacuation-transfer")),
      box("evacuation-school-proposals-box", "evacuationSchoolTitle",
        show("evacuation-school-proposals-task", "evacuationSchoolTask"), text("evacuation-school-proposals"))))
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
