package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.grading.NumberMode
import it.evadid.workbook.interactions.basic.NumberInteraction
import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.elements.display.{ContentDisplay, LabeledWorkbookElement}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.Number
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.neuron.{NeuronExample, NeuronParameters, ThresholdNeuronInteraction}
import it.evadid.workbook.interactions.pixel.{BinaryPixelImage, BinaryPixelInteraction, PixelPosition, PixelPreset,
  PixelThresholdProbe}
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent

/** Marcel Schwericke's workbook "Sind autonome Waffensysteme objektiver als menschliche Soldat(inn)en?"
  * (`20260907WorkbookAutonomeWaffensysteme.zip`, learner and teacher edition), word for word in the language map
  * `autonomousWeaponsWorkbook`. Each chapter is a section, each task a box titled with its number as in the original,
  * its parts a) b) … in order; the teacher edition's help cards are hint cards and its solution sketches teacher boxes
  * at the end of their task. The external tools (Teachable Machine, NetVisard, the videos) stay links. The scope of an
  * element ID names the chapter. What differs from the original:
  * [autonomous weapons workbook](docs/lookandfeel/workbooks/autonomous-weapons.md).
  */
case class CreateAutonomousWeaponsWorkbook() extends WorkbookFactory {

  private val group = "autonomousWeaponsWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  override val workbookId: WorkbookId = WorkbookId("workbookAutonomousWeapons")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** Strengths and weaknesses of autonomous weapon systems and soldiers: the original's two columns, each row with
    * its signs (`+ | −` or `− | +`). */
  private def proContra(tableId: ElementId, name: String, columns: Seq[String]): WorkbookElement =
    AnswerTableInteraction.editable(tableId, key(s"${name}Title"), List("plusMinus1", "plusMinus2", "minusPlus1", "minusPlus2").map(key),
      columns.map(key), Some(key("signs")))

  /** The premises of one of Sparrow's partial arguments, each judged in a row. */
  private def premises(tableId: ElementId, name: String, premiseKeys: String*): WorkbookElement =
    AnswerTableInteraction.editable(tableId, key(s"${name}Title"), premiseKeys.map(key), List(key("assessment")), Some(key("premise")))

  override def createWorkbook: Workbook = workbook(key("title"), List(intro, data, effectiveness, transparency,
    neutrality, situation, objectivity, responsibility, outlook),
    User("Marcel Schwericke", UserId("author-autonomous-weapons-marcel-schwericke"), ""))

  private def intro = {
    WorkbookSection.titled(ElementId("aws-intro"), key("introTitle"), List(
      ExerciseContainer.solved(ElementId("aws-intro-iron-man-box"), key("introIronManTitle"), key("solutionTitle"), key("introIronManSolution"), List(
        ContentDisplay.text(ElementId("aws-intro-videos"), key("introVideos")),
        LabeledWorkbookElement.term(ElementId("aws-intro-aws-box"), key("introAws")),
        ContentDisplay.text(ElementId("aws-intro-iron-man"), key("introIronMan")),
        TextInteraction(ElementId("aws-intro-iron-man-answer")))),
      ExerciseContainer.solved(ElementId("aws-intro-slaughterbots-box"), key("introSlaughterbotsTitle"), key("solutionTitle"), key("introSlaughterbotsSolution"), TextInteraction.question(key("introSlaughterbots"), ElementId("aws-intro-slaughterbots-answer"))),
      ExerciseContainer.solved(ElementId("aws-intro-compare-box"), key("introCompareTitle"), key("solutionTitle"), key("introCompareSolution"),
        TextInteraction.question(key("introCompareA"), ElementId("aws-intro-compare-a-answer"))
        ++ TextInteraction.question(key("introCompareB"), ElementId("aws-intro-compare-b-answer"))),
      ExerciseContainer.solved(ElementId("aws-intro-position-box"), key("introPositionTitle"), key("solutionTitle"), key("introPositionSolution"), List(
        ContentDisplay.text(ElementId("aws-intro-quote"), key("introQuote")),
        LabeledWorkbookElement.term(ElementId("aws-intro-duden-box"), key("duden")),
        ContentDisplay.text(ElementId("aws-intro-position"), key("introPosition")),
        TextInteraction(ElementId("aws-intro-position-answer")))),
      ExerciseContainer.text(ElementId("aws-intro-end"), SharedHeadings.next, key("introEnd"))))
  }

  private def data = {
    WorkbookSection.titled(ElementId("aws-data"), key("dataTitle"), List(
      ExerciseContainer.text(ElementId("aws-data-model"), key("dataModelTitle"), key("dataModel")),
      ExerciseContainer.solved(ElementId("aws-data-train-box"), key("dataTrainTitle"), key("solutionTitle"), key("dataTrainSolution"), (ContentDisplay.text(ElementId("aws-data-train-a"), key("dataTrainA")) :: ContentDisplay.text(ElementId("aws-data-train-b"), key("dataTrainB")) :: TextInteraction.question(key("dataTrainC"), ElementId("aws-data-train-c-answer")))),
      ExerciseContainer.solved(ElementId("aws-data-fool-box"), key("dataFoolTitle"), key("solutionTitle"), key("dataFoolSolution"), List(
        ContentDisplay.text(ElementId("aws-data-fool-a"), key("dataFoolA")),
        ContentDisplay.text(ElementId("aws-data-fool-b"), key("dataFoolB")),
        TextInteraction(ElementId("aws-data-fool-b-answer"), hintCards = List(key("dataFoolHint1"), key("dataFoolHint2"), key("dataFoolHint3"))),
        ContentDisplay.text(ElementId("aws-data-criteria"), key("dataCriteria")),
        AnswerTableInteraction.editable(ElementId("aws-data-criteria-table"), key("dataCriteriaTitle"), (1 to 5).map(i => key(s"row$i")), List(key("criterion")), Some(key("nr"))),
        ContentDisplay.text(ElementId("aws-data-purpose"), key("dataPurpose")),
        TextInteraction(ElementId("aws-data-purpose-answer")))),
      ExerciseContainer.solved(ElementId("aws-data-scenarios-box"), key("dataScenariosTitle"), key("solutionTitle"), key("dataScenariosSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-data-representative-box"), key("dataRepresentative"))) ++
        (ContentDisplay.text(ElementId("aws-data-scenarios"), key("dataScenarios")) ::
        TextInteraction.question(key("dataScenarioA"), ElementId("aws-data-scenario-a-answer"))
        ++ TextInteraction.question(key("dataScenarioB"), ElementId("aws-data-scenario-b-answer"))
        ++ TextInteraction.question(key("dataScenarioC"), ElementId("aws-data-scenario-c-answer")))),
      ExerciseContainer.solved(ElementId("aws-data-overfitting-box"), key("dataOverfittingTitle"), key("solutionTitle"), key("dataOverfittingSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-data-accuracy-box"), key("dataAccuracy"))) ++
        (ContentDisplay.text(ElementId("aws-data-diagrams"), key("dataDiagrams")) :: ContentDisplay.text(ElementId("aws-data-diagrams-legend"), key("dataDiagramsLegend")) ::

          TextInteraction.question(key("dataOverfittingA"), ElementId("aws-data-overfitting-a-answer"))
          ++ TextInteraction.question(key("dataOverfittingB"), ElementId("aws-data-overfitting-b-answer"))
          ++ TextInteraction.question(key("dataOverfittingC"), ElementId("aws-data-overfitting-c-answer")) ++
        List(ContentDisplay.text(ElementId("aws-data-overfitting-d"), key("dataOverfittingD")), TextInteraction(ElementId("aws-data-overfitting-d-answer"), hintCards = List(key("dataOverfittingHint1"), key("dataOverfittingHint2"), key("dataOverfittingHint3")))) ++
        TextInteraction.question(key("dataOverfittingE"), ElementId("aws-data-overfitting-e-answer")))),
      ExerciseContainer.text(ElementId("aws-data-end"), SharedHeadings.learned, key("dataEnd"))))
  }

  private def effectiveness = {
    WorkbookSection.titled(ElementId("aws-effect"), key("effectTitle"), List(
      ExerciseContainer.solved(ElementId("aws-effect-video-box"), key("effectVideoTitle"), key("solutionTitle"), key("effectVideoSolution"), (ContentDisplay.text(ElementId("aws-effect-video"), key("effectVideo")) :: ContentDisplay.text(ElementId("aws-effect-network-image"), key("effectNetworkImage")) ::
        TextInteraction.question(key("effectInput"), ElementId("aws-effect-input-answer"))
        ++ TextInteraction.question(key("effectOutput"), ElementId("aws-effect-output-answer"))
        ++ TextInteraction.question(key("effectHidden"), ElementId("aws-effect-hidden-answer"))
        ++ TextInteraction.question(key("effectBias"), ElementId("aws-effect-bias-answer"))
        ++ TextInteraction.question(key("effectWeights"), ElementId("aws-effect-weights-answer"))
        ++ TextInteraction.question(key("effectActivation"), ElementId("aws-effect-activation-answer")))),
      ExerciseContainer.solved(ElementId("aws-effect-neuron-try-box"), key("effectNeuronTryTitle"), key("solutionTitle"), key("effectNeuronTrySolution"), List(
        ContentDisplay.text(ElementId("aws-effect-neuron-try"), key("effectNeuronTry")),
        lightNeuron,
        ContentDisplay.text(ElementId("aws-effect-neuron-try-explain"), key("effectNeuronTryExplain")),
        TextInteraction(ElementId("aws-effect-neuron-try-explain-answer")))),
      ExerciseContainer.solved(ElementId("aws-effect-greyscale-box"), key("effectGreyscaleTitle"), key("solutionTitle"), key("effectGreyscaleSolution"), List(
        ContentDisplay.text(ElementId("aws-effect-greyscale"), key("effectGreyscale")),
        LabeledWorkbookElement.term(ElementId("aws-effect-classify-box"), key("effectClassify")),
        ContentDisplay.text(ElementId("aws-effect-greyscale-steps"), key("effectGreyscaleSteps")),
        ContentDisplay.text(ElementId("aws-effect-greyscale-a"), key("effectGreyscaleA")),
        ContentDisplay.text(ElementId("aws-effect-greyscale-b"), key("effectGreyscaleB")),
        ContentDisplay.text(ElementId("aws-effect-greyscale-c"), key("effectGreyscaleC")),
        AnswerTableInteraction.editable(ElementId("aws-effect-statistics-table"), key("effectStatisticsTitle"), List(key("trainingStatistics"), key("testStatistics")), (1 to 5).map(i => s"run$i").map(key)))),
      ExerciseContainer.solved(ElementId("aws-effect-neurons-box"), key("effectNeuronsTitle"), key("solutionTitle"), key("effectNeuronsSolution"), (ContentDisplay.text(ElementId("aws-effect-neurons"), key("effectNeurons")) :: (
        TextInteraction.question(key("effectNeuronsA"), ElementId("aws-effect-neurons-a-answer"))
        ++ TextInteraction.question(key("effectNeuronsB"), ElementId("aws-effect-neurons-b-answer")) :+
        ContentDisplay.text(ElementId("aws-effect-neurons-hint"), key("effectNeuronsHint"))))),
      ExerciseContainer.solved(ElementId("aws-effect-error-box"), key("effectErrorTitle"), key("solutionTitle"), key("effectErrorSolution"), List(
        ContentDisplay.text(ElementId("aws-effect-error"), key("effectError")),
        ContentDisplay.text(ElementId("aws-effect-error-image"), key("effectNetworkImage")),
        LabeledWorkbookElement.term(ElementId("aws-effect-label-box"), key("effectLabel")),
        ContentDisplay.text(ElementId("aws-effect-error-a"), key("effectErrorA")),
        TextInteraction(ElementId("aws-effect-error-a-answer")),
        ContentDisplay.text(ElementId("aws-effect-error-b"), key("effectErrorB")),
        LabeledWorkbookElement.group(ElementId("aws-effect-mountains-box"), key("effectMountainsTitle"), TermLabel, List(
        ContentDisplay.text(ElementId("aws-effect-mountains"), key("effectMountains")),
        ContentDisplay.text(ElementId("aws-effect-mountains-image"), key("effectMountainsImage")),
        ContentDisplay.text(ElementId("aws-effect-mountains-end"), key("effectMountainsEnd")))),
        ContentDisplay.text(ElementId("aws-effect-error-c"), key("effectErrorC")),
        NumberInteraction(ElementId("aws-effect-error-c-answer"), NumberMode.Decimal, Some(TextCheck(List(Number(BigDecimal("0.8")))))),
        ContentDisplay.text(ElementId("aws-effect-changes"), key("effectChanges")),
        AnswerTableInteraction.editable(ElementId("aws-effect-changes-table"), key("effectChangesTitle"), (1 to 2).map(i => key(s"row$i")), List(key("change")), Some(key("nr"))),
        ContentDisplay.text(ElementId("aws-effect-error-e"), key("effectErrorE")),
        TextInteraction(ElementId("aws-effect-error-e-answer")),
        LabeledWorkbookElement.term(ElementId("aws-effect-backpropagation-box"), key("effectBackpropagation")),
        ContentDisplay.text(ElementId("aws-effect-steps"), key("effectSteps")),
        AnswerTableInteraction.editable(ElementId("aws-effect-steps-table"), key("effectStepsTitle"), (1 to 5).map(i => key(s"row$i")), List(key("step")), Some(key("nr"))))),
      ExerciseContainer.solved(ElementId("aws-effect-data-box"), key("effectDataTitle"), key("solutionTitle"), key("effectDataSolution"), List(
        ContentDisplay.text(ElementId("aws-effect-epochs"), key("effectEpochs")),
        TextInteraction(ElementId("aws-effect-epochs-answer")),
        ContentDisplay.text(ElementId("aws-effect-split"), key("effectSplit")),
        TextInteraction(ElementId("aws-effect-split-answer"), hintCards = List(key("effectSplitHint1"), key("effectSplitHint2"), key("effectSplitHint3"))))),
      ExerciseContainer.solved(ElementId("aws-effect-factors-box"), key("effectFactorsTitle"), key("solutionTitle"), key("effectFactorsSolution"), (ContentDisplay.text(ElementId("aws-effect-back"), key("effectBack")) ::
        ContentDisplay.text(ElementId("aws-effect-factors"), key("effectFactors")) ::
        TextInteraction.question(key("effectFactorsA"), ElementId("aws-effect-factors-a-answer"))
        ++ TextInteraction.question(key("effectFactorsB"), ElementId("aws-effect-factors-b-answer"))
        ++ TextInteraction.question(key("effectFactorsC"), ElementId("aws-effect-factors-c-answer"))
        ++ TextInteraction.question(key("effectFactorsD"), ElementId("aws-effect-factors-d-answer")))),
      ExerciseContainer.solved(ElementId("aws-effect-flags-box"), key("effectFlagsTitle"), key("solutionTitle"), key("effectFlagsSolution"), List(
        ContentDisplay.text(ElementId("aws-effect-flags"), key("effectFlags")),
        ContentDisplay.text(ElementId("aws-effect-flags-a"), key("effectFlagsA")),
        ContentDisplay.text(ElementId("aws-effect-flags-b"), key("effectFlagsB")),
        TextInteraction(ElementId("aws-effect-flags-b-answer")),
        ContentDisplay.text(ElementId("aws-effect-flags-canvas"), key("effectFlagsCanvas")),
        flagCanvas,
        TextInteraction(ElementId("aws-effect-flags-canvas-answer")))),
      ExerciseContainer.text(ElementId("aws-effect-end"), SharedHeadings.learned, key("effectEnd"))))
  }

  /** Not in the original: a single neuron over the four pixels of a 2×2 image, set by hand before NetVisard trains a
    * whole network on such images; it takes an image with at least three light pixels as light.
    */
  private def lightNeuron = ThresholdNeuronInteraction(ElementId("aws-effect-light-neuron"),
    List("pixelTopLeft", "pixelTopRight", "pixelBottomLeft", "pixelBottomRight").map(key),
    List(
      NeuronExample(key("imageA"), List(1, 1, 1, 1), true),
      NeuronExample(key("imageB"), List(1, 0, 1, 1), true),
      NeuronExample(key("imageC"), List(1, 0, 0, 1), false),
      NeuronExample(key("imageD"), List(0, 1, 0, 0), false),
      NeuronExample(key("imageE"), List(1, 1, 1, 0), true)
    ), NeuronParameters(List(1, 1, 1, 1), 1))

  /** Not in the original: the flags of NetVisard's dataset "Flaggen 6x6" on an ungraded canvas with two fixed
    * detectors, the full left column for vertical and the full top row for horizontal flags, to set against the
    * trained network's robustness to noise.
    */
  private def flagCanvas = {
    val vertical = BinaryPixelImage.fromRows(List.fill(6)("110011"))
    val horizontal = BinaryPixelImage.fromRows(List("111111", "111111", "000000", "000000", "111111", "111111"))
    BinaryPixelInteraction(ElementId("aws-effect-flag-canvas"), key("effectFlagsCanvasTitle"), BinaryPixelImage.blank(6, 6),
      probes = List(
        PixelThresholdProbe(key("probeLeftColumn"), (0 until 6).map(PixelPosition(_, 0)), 6),
        PixelThresholdProbe(key("probeTopRow"), (0 until 6).map(PixelPosition(0, _)), 6)),
      presets = List(PixelPreset(key("flagVertical"), vertical), PixelPreset(key("flagHorizontal"), horizontal)))
  }

  private def transparency = {
    WorkbookSection.titled(ElementId("aws-transparency"), key("transparencyTitle"), List(
      ExerciseContainer.solved(ElementId("aws-transparency-reasons-box"), key("transparencyReasonsTitle"), key("solutionTitle"), key("transparencyReasonsSolution"), List(
        LabeledWorkbookElement.group(ElementId("aws-transparency-lrp-box"), key("transparencyLrpTitle"), TermLabel, List(
          ContentDisplay.text(ElementId("aws-transparency-lrp"), key("transparencyLrp")),
          ContentDisplay.text(ElementId("aws-transparency-castle"), key("transparencyCastle")))),
        ContentDisplay.text(ElementId("aws-transparency-reasons"), key("transparencyReasons")),
        ContentDisplay.text(ElementId("aws-transparency-house"), key("transparencyHouse")),
        TextInteraction(ElementId("aws-transparency-house-answer")),
        ContentDisplay.text(ElementId("aws-transparency-car"), key("transparencyCar")),
        TextInteraction(ElementId("aws-transparency-car-answer")))),
      ExerciseContainer.solved(ElementId("aws-transparency-wrong-box"), key("transparencyWrongTitle"), key("solutionTitle"), key("transparencyWrongSolution"), List(
        ContentDisplay.text(ElementId("aws-transparency-problem"), key("transparencyProblem")),
        ContentDisplay.text(ElementId("aws-transparency-wrong"), key("transparencyWrong")),
        ContentDisplay.text(ElementId("aws-transparency-horse"), key("transparencyHorse")),
        TextInteraction(ElementId("aws-transparency-horse-answer")),
        ContentDisplay.text(ElementId("aws-transparency-ship"), key("transparencyShip")),
        TextInteraction(ElementId("aws-transparency-ship-answer")))),
      ExerciseContainer.solved(ElementId("aws-transparency-hans-box"), key("transparencyHansTitle"), key("solutionTitle"), key("transparencyHansSolution"), (ContentDisplay.text(ElementId("aws-transparency-hans"), key("transparencyHans")) :: ContentDisplay.text(ElementId("aws-transparency-hans-image"), key("transparencyHansImage")) ::

          TextInteraction.question(key("transparencyHansA"), ElementId("aws-transparency-hans-a-answer"))
          ++ TextInteraction.question(key("transparencyHansB"), ElementId("aws-transparency-hans-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-transparency-faces-box"), key("transparencyFacesTitle"), key("solutionTitle"), key("transparencyFacesSolution"), (ContentDisplay.text(ElementId("aws-transparency-faces"), key("transparencyFaces")) :: ContentDisplay.text(ElementId("aws-transparency-faces-image"), key("transparencyFacesImage")) ::
        ContentDisplay.text(ElementId("aws-transparency-tricks"), key("transparencyTricks")) :: AnswerTableInteraction.editable(ElementId("aws-transparency-tricks-table"), key("transparencyTricksTitle"), (1 to 4).map(i => key(s"row$i")), List(key("trick")), Some(key("nr"))) ::

          TextInteraction.question(key("transparencyStereotypes"), ElementId("aws-transparency-stereotypes-answer"))
          ++ TextInteraction.question(key("transparencyLabels"), ElementId("aws-transparency-labels-answer")))),
      ExerciseContainer.solved(ElementId("aws-transparency-learning-box"), key("transparencyLearningTitle"), key("solutionTitle"), key("transparencyLearningSolution"), TextInteraction.question(key("transparencyLearning"), ElementId("aws-transparency-learning-answer"))),
      ExerciseContainer.solved(ElementId("aws-transparency-drone-box"), key("transparencyDroneTitle"), key("solutionTitle"), key("transparencyDroneSolution"),
        List(LabeledWorkbookElement.text(ElementId("aws-transparency-scenario-box"), key("transparencyScenarioTitle"), key("transparencyScenario"), StoryLabel)) ++
        TextInteraction.question(key("transparencyDroneA"), ElementId("aws-transparency-drone-a-answer"))
        ++ TextInteraction.question(key("transparencyDroneB"), ElementId("aws-transparency-drone-b-answer"))
        ++ TextInteraction.question(key("transparencyDroneC"), ElementId("aws-transparency-drone-c-answer"))),
      ExerciseContainer.text(ElementId("aws-transparency-end"), SharedHeadings.learned, key("transparencyEnd"))))
  }

  private def neutrality = {
    WorkbookSection.titled(ElementId("aws-neutrality"), key("neutralityTitle"), List(
      ExerciseContainer.solved(ElementId("aws-neutrality-proposal-box"), key("neutralityProposalBoxTitle"), key("solutionTitle"), key("neutralityProposalSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-neutrality-objective-box"), key("neutralityObjective")),
        ContentDisplay.text(ElementId("aws-neutrality-lead"), key("neutralityLead")),
        ContentDisplay.text(ElementId("aws-neutrality-proposal"), key("neutralityProposal")),
        AnswerTableInteraction.editable(ElementId("aws-neutrality-proposal-table"), key("neutralityProposalTitle"), (1 to 5).map(i => key(s"row$i")), List(key("proposal")), Some(key("nr"))))),
      ExerciseContainer(ElementId("aws-neutrality-survey-lead-box"), key("neutralitySurveyLeadTitle"), List(
        ContentDisplay.text(ElementId("aws-neutrality-survey-lead"), key("neutralitySurveyLead")),
        LabeledWorkbookElement.text(ElementId("aws-neutrality-survey-box"), key("neutralitySurveyTitle"), key("neutralitySurvey"), StoryLabel))),
      ExerciseContainer.solved(ElementId("aws-neutrality-troops-box"), key("neutralityTroopsBoxTitle"), key("solutionTitle"), key("neutralityTroopsSolution"), List(
        ContentDisplay.text(ElementId("aws-neutrality-troops"), key("neutralityTroops")),
        AnswerTableInteraction.editable(ElementId("aws-neutrality-troops-table"), key("neutralityTroopsTitle"), (1 to 4).map(i => key(s"row$i")), List(key("observation")), Some(key("nr"))))),
      ExerciseContainer.solved(ElementId("aws-neutrality-contradictions-box"), key("neutralityContradictionsBoxTitle"), key("solutionTitle"), key("neutralityContradictionsSolution"), List(
        LabeledWorkbookElement.text(ElementId("aws-neutrality-book-box"), key("neutralityBookTitle"), key("neutralityBook"), StoryLabel),
        ContentDisplay.text(ElementId("aws-neutrality-core"), key("neutralityCore")),
        AnswerTableInteraction.editable(ElementId("aws-neutrality-core-table"), key("neutralityCoreTitle"), (1 to 3).map(i => key(s"row$i")), List(key("statement")), Some(key("nr"))),
        ContentDisplay.text(ElementId("aws-neutrality-contradictions"), key("neutralityContradictions")),
        AnswerTableInteraction.editable(ElementId("aws-neutrality-contradictions-table"), key("neutralityContradictionsTitle"), (1 to 3).map(i => key(s"row$i")), List(key("survey"), key("book")), Some(key("nr"))),
        ContentDisplay.text(ElementId("aws-neutrality-explain"), key("neutralityExplain")),
        TextInteraction(ElementId("aws-neutrality-explain-answer")))),
      ExerciseContainer.solved(ElementId("aws-neutrality-compare-box"), key("neutralityCompareTitle"), key("solutionTitle"), key("neutralityCompareSolution"), TextInteraction.question(key("neutralityCompare"), ElementId("aws-neutrality-compare-answer"))),
      ExerciseContainer.solved(ElementId("aws-neutrality-position-box"), key("neutralityPositionTitle"), key("solutionTitle"), key("neutralityPositionSolution"), TextInteraction.question(key("neutralityPosition"), ElementId("aws-neutrality-position-answer")))))
  }

  private def situation = {
    WorkbookSection.titled(ElementId("aws-situation"), key("situationTitle"), List(
      ExerciseContainer.text(ElementId("aws-situation-lead"), SharedHeadings.overview, key("situationLead")),
      ExerciseContainer.solved(ElementId("aws-situation-procedure-box"), key("situationProcedureTitle"), key("solutionTitle"), key("situationProcedureSolution"), List(
        LabeledWorkbookElement.group(ElementId("aws-situation-village-box"), key("scenarioTitle"), StoryLabel, List(
          ContentDisplay.text(ElementId("aws-situation-village"), key("situationVillage")),
          ContentDisplay.text(ElementId("aws-situation-interpretation-image"), key("situationInterpretationImage")),
          ContentDisplay.text(ElementId("aws-situation-village-source"), key("situationVillageSource"))))) ++
        TextInteraction.question(key("situationProcedure"), ElementId("aws-situation-procedure-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-saliency-box"), key("situationSaliencyTitle"), key("solutionTitle"), key("situationSaliencySolution"), TextInteraction.question(key("situationSaliency"), ElementId("aws-situation-saliency-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-facts-box"), key("situationFactsTitle"), key("solutionTitle"), key("situationFactsSolution"), List(
        LabeledWorkbookElement.group(ElementId("aws-situation-house-box"), key("scenarioTitle"), StoryLabel, List(
          ContentDisplay.text(ElementId("aws-situation-house"), key("situationHouse")),
          ContentDisplay.text(ElementId("aws-situation-reality-image"), key("situationRealityImage"))))) ++
        TextInteraction.question(key("situationFacts"), ElementId("aws-situation-facts-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-emotions-box"), key("situationEmotionsTitle"), key("solutionTitle"), key("situationEmotionsSolution"), TextInteraction.question(key("situationEmotions"), ElementId("aws-situation-emotions-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-isotropy-problem-box"), key("situationIsotropyProblemTitle"), key("solutionTitle"), key("situationIsotropyProblemSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-situation-isotropy-box"), key("situationIsotropy"))) ++
        TextInteraction.question(key("situationIsotropyProblem"), ElementId("aws-situation-isotropy-problem-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-compare-box"), key("situationCompareTitle"), key("solutionTitle"), key("situationCompareSolution"),
        TextInteraction.question(key("situationCompareA"), ElementId("aws-situation-compare-a-answer"))
        ++ TextInteraction.question(key("situationCompareB"), ElementId("aws-situation-compare-b-answer"))),
      ExerciseContainer.solved(ElementId("aws-situation-improved-box"), key("situationImprovedBoxTitle"), key("solutionTitle"), key("situationImprovedSolution"), List(
        ContentDisplay.text(ElementId("aws-situation-improved"), key("situationImproved")),
        AnswerTableInteraction.editable(ElementId("aws-situation-improved-table"), key("situationImprovedTitle"), (1 to 5).map(i => key(s"row$i")), List(key("proposal")), Some(key("nr")))))))
  }

  private def objectivity = {
    WorkbookSection.titled(ElementId("aws-objectivity"), key("objectivityTitle"), List(
      ExerciseContainer.text(ElementId("aws-objectivity-lead"), SharedHeadings.overview, key("objectivityLead")),
      ExerciseContainer.solved(ElementId("aws-objectivity-hierarchy-box"), key("objectivityHierarchyTitle"), key("solutionTitle"), key("objectivityHierarchySolution"), List(
        ContentDisplay.text(ElementId("aws-objectivity-hierarchy"), key("objectivityHierarchy")),
        LabeledWorkbookElement.term(ElementId("aws-objectivity-duden-box"), key("duden")),
        AssignmentInteraction.scale(ElementId("aws-objectivity-hierarchy-scale"), List(WorkbookContent(key("termRepresentative")), WorkbookContent(key("termEffectiveness")), WorkbookContent(key("termTransparency")), WorkbookContent(key("termNeutrality")), WorkbookContent(key("termSituation"))), List(WorkbookContent(key("mainCriterion")), WorkbookContent(key("partOfEffectiveness")), WorkbookContent(key("partOfNeutrality"))), Some(List(1, 0, 2, 0, 1))),
        ContentDisplay.text(ElementId("aws-objectivity-further"), key("objectivityFurther")),
        TextInteraction(ElementId("aws-objectivity-further-answer")))),
      ExerciseContainer.text(ElementId("aws-objectivity-questions"), key("objectivityQuestionsTitle"), key("objectivityQuestions")),
      ExerciseContainer.solved(ElementId("aws-objectivity-effectiveness-box"), key("objectivityEffectivenessBoxTitle"), key("solutionTitle"), key("objectivityEffectivenessSolution"), List(
        ContentDisplay.text(ElementId("aws-objectivity-effectiveness-a"), key("objectivityEffectivenessA")),
        proContra(ElementId("aws-objectivity-effectiveness-table"), "objectivityEffectiveness", List("awsMoreEffective", "soldiersMoreEffective")),
        ContentDisplay.text(ElementId("aws-objectivity-effectiveness-b"), key("objectivityEffectivenessB")),
        TextInteraction(ElementId("aws-objectivity-effectiveness-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-objectivity-neutrality-box"), key("objectivityNeutralityBoxTitle"), key("solutionTitle"), key("objectivityNeutralitySolution"), List(
        ContentDisplay.text(ElementId("aws-objectivity-neutrality-a"), key("objectivityNeutralityA")),
        proContra(ElementId("aws-objectivity-neutrality-table"), "objectivityNeutrality", List("awsMoreNeutral", "soldiersMoreNeutral")),
        ContentDisplay.text(ElementId("aws-objectivity-neutrality-b"), key("objectivityNeutralityB")),
        TextInteraction(ElementId("aws-objectivity-neutrality-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-objectivity-judgement-box"), key("objectivityJudgementTitle"), key("solutionTitle"), key("objectivityJudgementSolution"), TextInteraction.question(key("objectivityJudgement"), ElementId("aws-objectivity-judgement-answer")))))
  }

  private def responsibility = {
    WorkbookSection.titled(ElementId("aws-responsibility"), key("responsibilityTitle"), List(
      ExerciseContainer.text(ElementId("aws-responsibility-lead"), SharedHeadings.overview, key("responsibilityLead")),
      ExerciseContainer.solved(ElementId("aws-responsibility-argument-box"), key("responsibilityArgumentTitle"), key("solutionTitle"), key("responsibilityArgumentSolution"), List(
        LabeledWorkbookElement.group(ElementId("aws-responsibility-case-box"), key("scenarioTitle"), StoryLabel, List(
          ContentDisplay.text(ElementId("aws-responsibility-case"), key("responsibilityCase")),
          ContentDisplay.text(ElementId("aws-responsibility-case-image"), key("responsibilityCaseImage")),
          ContentDisplay.text(ElementId("aws-responsibility-case-end"), key("responsibilityCaseEnd")))),
        LabeledWorkbookElement.term(ElementId("aws-responsibility-sparrow-box"), key("responsibilitySparrow"))) ++
        TextInteraction.question(key("responsibilityArgument"), ElementId("aws-responsibility-argument-answer"))),
      ExerciseContainer.solved(ElementId("aws-responsibility-developers-task-box"), key("responsibilityDevelopersTaskTitle"), key("solutionTitle"), key("responsibilityDevelopersTaskSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-responsibility-developers-box"), key("responsibilityDevelopers")),
        ContentDisplay.text(ElementId("aws-responsibility-developers-a"), key("premisesA")),
        premises(ElementId("aws-responsibility-developers-table"), "responsibilityDevelopers", "p1a", "p1b", "p1d"),
        ContentDisplay.text(ElementId("aws-responsibility-developers-b"), key("premisesB")),
        TextInteraction(ElementId("aws-responsibility-developers-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-responsibility-operator-task-box"), key("responsibilityOperatorTaskTitle"), key("solutionTitle"), key("responsibilityOperatorTaskSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-responsibility-operator-box"), key("responsibilityOperator")),
        ContentDisplay.text(ElementId("aws-responsibility-operator-a"), key("premisesA")),
        premises(ElementId("aws-responsibility-operator-table"), "responsibilityOperator", "p2a", "p2b", "p2c"),
        ContentDisplay.text(ElementId("aws-responsibility-operator-b"), key("premisesB")),
        TextInteraction(ElementId("aws-responsibility-operator-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-responsibility-aws-task-box"), key("responsibilityAwsTaskTitle"), key("solutionTitle"), key("responsibilityAwsTaskSolution"), List(
        LabeledWorkbookElement.term(ElementId("aws-responsibility-aws-box"), key("responsibilityAws")),
        ContentDisplay.text(ElementId("aws-responsibility-aws-a"), key("premisesA")),
        premises(ElementId("aws-responsibility-aws-table"), "responsibilityAws", "p3a", "p3b", "p3c"),
        ContentDisplay.text(ElementId("aws-responsibility-aws-b"), key("premisesB")),
        TextInteraction(ElementId("aws-responsibility-aws-b-answer")))),
      ExerciseContainer.solved(ElementId("aws-responsibility-judgement-box"), key("responsibilityJudgementTitle"), key("solutionTitle"), key("responsibilityJudgementSolution"), TextInteraction.question(key("responsibilityJudgement"), ElementId("aws-responsibility-judgement-answer")))))
  }

  private def outlook = {
    WorkbookSection.titled(ElementId("aws-outlook"), key("outlookTitle"), List(ExerciseContainer.text(ElementId("aws-outlook-outlook"), key("outlookBoxTitle"), key("outlook"))))
  }
}
