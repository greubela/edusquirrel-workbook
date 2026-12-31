package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German}
import it.evadid.core.datastructures.language.LanguageConfig
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookId}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer.Number
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.neuron.{NeuronExample, NeuronParameters, ThresholdNeuronInteraction}
import it.evadid.workbook.interactions.pixel.{BinaryPixelImage, BinaryPixelInteraction, PixelPosition, PixelPreset,
  PixelThresholdProbe}
import it.evadid.workbook.session.user.{User, UserId}

/** Marcel Schwericke's workbook "Sind autonome Waffensysteme objektiver als menschliche Soldat(inn)en?"
  * (`20260907WorkbookAutonomeWaffensysteme.zip`, learner and teacher edition), word for word in the language map
  * `autonomousWeaponsWorkbook`. Each chapter is a section, each task a box titled with its number as in the original,
  * its parts a) b) … in order; the teacher edition's help cards are hint cards and its solution sketches teacher boxes
  * at the end of their task. The external tools (Teachable Machine, NetVisard, the videos) stay links. The scope of an
  * element ID names the chapter. What differs from the original:
  * [autonomous weapons workbook](docs/lookandfeel/workbooks/autonomous-weapons.md).
  */
case class CreateAutonomousWeaponsWorkbook() extends NativeEditionFactory {

  override protected def group: String = "autonomousWeaponsWorkbook"

  override protected def idPrefix: String = "aws"

  override val workbookId: WorkbookId = WorkbookId("workbookAutonomousWeapons")

  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish), Some(German))

  /** Task `number` of a chapter, named `name`: its parts, then the teacher edition's solution sketch. */
  private def numberedTask(scope: String, name: String, number: Int, elements: WorkbookElement*): WorkbookElement =
    solvedTask(scope, name, s"task$number", elements*)

  /** Parts asked in free text, in order. */
  private def parts(scope: String, keys: String*): List[WorkbookElement] = keys.toList.flatMap(question(scope, _))

  /** A list the original gives numbered answer lines for: `count` rows under the column `column`. */
  private def lines(scope: String, name: String, count: Int, column: String): WorkbookElement =
    table(scope, name, Some("nr"), numbers(count), List(column))

  /** A source passage or scenario of the original whose text has pictures between its parts, under the heading `title`. */
  private def story(scope: String, name: String, title: String, elements: WorkbookElement*): WorkbookElement =
    infoOf(scope, name, title, StoryLabel, elements*)

  /** Strengths and weaknesses of autonomous weapon systems and soldiers: the original's two columns, each row with
    * its signs (`+ | −` or `− | +`). */
  private def proContra(scope: String, name: String, columns: Seq[String]): WorkbookElement =
    table(scope, name, Some("signs"), List("plusMinus1", "plusMinus2", "minusPlus1", "minusPlus2"), columns)

  /** The premises of one of Sparrow's partial arguments, each judged in a row. */
  private def premises(scope: String, name: String, keys: String*): WorkbookElement =
    table(scope, name, Some("premise"), keys, List("assessment"))

  override def createWorkbook: Workbook = workbook(group + "/title", List(intro, data, effectiveness, transparency,
    neutrality, situation, objectivity, responsibility, outlook),
    User("Marcel Schwericke", UserId("author-autonomous-weapons-marcel-schwericke"), ""))

  private def intro = {
    val s = "intro"
    section(s,
      numberedTask(s, "introIronMan", 1, text(s, "introVideos"), term(s, "introAws"), text(s, "introIronMan"),
        answer(s, "introIronMan")),
      numberedTask(s, "introSlaughterbots", 2, question(s, "introSlaughterbots")*),
      numberedTask(s, "introCompare", 3, parts(s, "introCompareA", "introCompareB")*),
      numberedTask(s, "introPosition", 4, text(s, "introQuote"), term(s, "duden"), text(s, "introPosition"),
        answer(s, "introPosition")),
      text(s, "introEnd"))
  }

  private def data = {
    val s = "data"
    section(s,
      box(s, "dataModel", "task1", text(s, "dataModel")),
      numberedTask(s, "dataTrain", 2, (text(s, "dataTrainA") :: text(s, "dataTrainB") :: parts(s, "dataTrainC"))*),
      numberedTask(s, "dataFool", 3, text(s, "dataFoolA"), text(s, "dataFoolB"),
        answer(s, "dataFoolB", hints = List("dataFoolHint1", "dataFoolHint2", "dataFoolHint3")),
        text(s, "dataCriteria"), lines(s, "dataCriteria", 5, "criterion"), text(s, "dataPurpose"),
        answer(s, "dataPurpose")),
      term(s, "dataRepresentative"),
      numberedTask(s, "dataScenarios", 4, (text(s, "dataScenarios") :: parts(s, "dataScenarioA", "dataScenarioB",
        "dataScenarioC"))*),
      term(s, "dataAccuracy"),
      numberedTask(s, "dataOverfitting", 5, (text(s, "dataDiagrams") :: text(s, "dataDiagramsLegend") ::
        parts(s, "dataOverfittingA", "dataOverfittingB", "dataOverfittingC") ++
        List(text(s, "dataOverfittingD"), answer(s, "dataOverfittingD",
          hints = List("dataOverfittingHint1", "dataOverfittingHint2", "dataOverfittingHint3"))) ++
        parts(s, "dataOverfittingE"))*),
      text(s, "dataEnd"))
  }

  private def effectiveness = {
    val s = "effect"
    section(s,
      numberedTask(s, "effectVideo", 1, (text(s, "effectVideo") :: text(s, "effectNetworkImage") :: parts(s, "effectInput",
        "effectOutput", "effectHidden", "effectBias", "effectWeights", "effectActivation"))*),
      solvedTask(s, "effectNeuronTry", "effectNeuronTryTitle", text(s, "effectNeuronTry"), lightNeuron(s),
        text(s, "effectNeuronTryExplain"), answer(s, "effectNeuronTryExplain")),
      numberedTask(s, "effectGreyscale", 2, text(s, "effectGreyscale"), term(s, "effectClassify"), text(s, "effectGreyscaleSteps"),
        text(s, "effectGreyscaleA"), text(s, "effectGreyscaleB"), text(s, "effectGreyscaleC"),
        table(s, "effectStatistics", None, List("trainingStatistics", "testStatistics"), (1 to 5).map(i => s"run$i"))),
      numberedTask(s, "effectNeurons", 3, (text(s, "effectNeurons") :: (parts(s, "effectNeuronsA", "effectNeuronsB") :+
        text(s, "effectNeuronsHint")))*),
      numberedTask(s, "effectError", 4, text(s, "effectError"), textAs(s, "effectErrorImage", "effectNetworkImage"), term(s, "effectLabel"),
        text(s, "effectErrorA"), answer(s, "effectErrorA"), text(s, "effectErrorB"),
        infoOf(s, "mountains", "effectMountainsTitle", TermLabel, text(s, "effectMountains"),
          text(s, "effectMountainsImage"), text(s, "effectMountainsEnd")),
        text(s, "effectErrorC"), answer(s, "effectErrorC", Some(TextCheck(List(Number(BigDecimal("0.8")))))),
        text(s, "effectChanges"), lines(s, "effectChanges", 2, "change"),
        text(s, "effectErrorE"), answer(s, "effectErrorE"),
        term(s, "effectBackpropagation"),
        text(s, "effectSteps"), lines(s, "effectSteps", 5, "step")),
      numberedTask(s, "effectData", 5, text(s, "effectEpochs"), answer(s, "effectEpochs"), text(s, "effectSplit"),
        answer(s, "effectSplit", hints = List("effectSplitHint1", "effectSplitHint2", "effectSplitHint3"))),
      text(s, "effectBack"),
      numberedTask(s, "effectFactors", 6, (text(s, "effectFactors") :: parts(s, "effectFactorsA", "effectFactorsB",
        "effectFactorsC", "effectFactorsD"))*),
      solvedTask(s, "effectFlags", "extraTask", text(s, "effectFlags"), text(s, "effectFlagsA"), text(s, "effectFlagsB"),
        answer(s, "effectFlagsB"), text(s, "effectFlagsCanvas"), flagCanvas(s), answer(s, "effectFlagsCanvas")),
      text(s, "effectEnd"))
  }

  /** Not in the original: a single neuron over the four pixels of a 2×2 image, set by hand before NetVisard trains a
    * whole network on such images; it takes an image with at least three light pixels as light.
    */
  private def lightNeuron(s: String) = ThresholdNeuronInteraction(eid(s, "light-neuron"),
    List("pixelTopLeft", "pixelTopRight", "pixelBottomLeft", "pixelBottomRight").map(id),
    List(
      NeuronExample(id("imageA"), List(1, 1, 1, 1), true),
      NeuronExample(id("imageB"), List(1, 0, 1, 1), true),
      NeuronExample(id("imageC"), List(1, 0, 0, 1), false),
      NeuronExample(id("imageD"), List(0, 1, 0, 0), false),
      NeuronExample(id("imageE"), List(1, 1, 1, 0), true)
    ), NeuronParameters(List(1, 1, 1, 1), 1))

  /** Not in the original: the flags of NetVisard's dataset "Flaggen 6x6" on an ungraded canvas with two fixed
    * detectors, the full left column for vertical and the full top row for horizontal flags, to set against the
    * trained network's robustness to noise.
    */
  private def flagCanvas(s: String) = {
    val vertical = BinaryPixelImage.fromRows(List.fill(6)("110011"))
    val horizontal = BinaryPixelImage.fromRows(List("111111", "111111", "000000", "000000", "111111", "111111"))
    BinaryPixelInteraction(eid(s, "flag-canvas"), id("effectFlagsCanvasTitle"), BinaryPixelImage.blank(6, 6),
      probes = List(
        PixelThresholdProbe(id("probeLeftColumn"), (0 until 6).map(PixelPosition(_, 0)), 6),
        PixelThresholdProbe(id("probeTopRow"), (0 until 6).map(PixelPosition(0, _)), 6)),
      presets = List(PixelPreset(id("flagVertical"), vertical), PixelPreset(id("flagHorizontal"), horizontal)))
  }

  private def transparency = {
    val s = "transparency"
    section(s,
      infoOf(s, "lrp", "transparencyLrpTitle", TermLabel, text(s, "transparencyLrp"), text(s, "transparencyCastle")),
      numberedTask(s, "transparencyReasons", 1, text(s, "transparencyReasons"), text(s, "transparencyHouse"),
        answer(s, "transparencyHouse"), text(s, "transparencyCar"), answer(s, "transparencyCar")),
      text(s, "transparencyProblem"),
      numberedTask(s, "transparencyWrong", 2, text(s, "transparencyWrong"), text(s, "transparencyHorse"),
        answer(s, "transparencyHorse"), text(s, "transparencyShip"), answer(s, "transparencyShip")),
      numberedTask(s, "transparencyHans", 3, (text(s, "transparencyHans") :: text(s, "transparencyHansImage") ::
        parts(s, "transparencyHansA", "transparencyHansB"))*),
      numberedTask(s, "transparencyFaces", 4, (text(s, "transparencyFaces") :: text(s, "transparencyFacesImage") ::
        text(s, "transparencyTricks") :: lines(s, "transparencyTricks", 4, "trick") ::
        parts(s, "transparencyStereotypes", "transparencyLabels"))*),
      numberedTask(s, "transparencyLearning", 5, question(s, "transparencyLearning")*),
      info(s, "scenario", "transparencyScenarioTitle", "transparencyScenario", StoryLabel),
      numberedTask(s, "transparencyDrone", 6, parts(s, "transparencyDroneA", "transparencyDroneB", "transparencyDroneC")*),
      text(s, "transparencyEnd"))
  }

  private def neutrality = {
    val s = "neutrality"
    section(s,
      term(s, "neutralityObjective"),
      text(s, "neutralityLead"),
      numberedTask(s, "neutralityProposal", 1, text(s, "neutralityProposal"), lines(s, "neutralityProposal", 5, "proposal")),
      text(s, "neutralitySurveyLead"),
      info(s, "survey", "neutralitySurveyTitle", "neutralitySurvey", StoryLabel),
      numberedTask(s, "neutralityTroops", 2, text(s, "neutralityTroops"), lines(s, "neutralityTroops", 4, "observation")),
      info(s, "book", "neutralityBookTitle", "neutralityBook", StoryLabel),
      numberedTask(s, "neutralityContradictions", 3, text(s, "neutralityCore"), lines(s, "neutralityCore", 3, "statement"),
        text(s, "neutralityContradictions"),
        table(s, "neutralityContradictions", Some("nr"), numbers(3), List("survey", "book")),
        text(s, "neutralityExplain"), answer(s, "neutralityExplain")),
      numberedTask(s, "neutralityCompare", 4, question(s, "neutralityCompare")*),
      numberedTask(s, "neutralityPosition", 5, question(s, "neutralityPosition")*))
  }

  private def situation = {
    val s = "situation"
    section(s,
      text(s, "situationLead"),
      story(s, "village", "scenarioTitle", text(s, "situationVillage"), text(s, "situationInterpretationImage"),
        text(s, "situationVillageSource")),
      numberedTask(s, "situationProcedure", 1, question(s, "situationProcedure")*),
      numberedTask(s, "situationSaliency", 2, question(s, "situationSaliency")*),
      story(s, "house", "scenarioTitle", text(s, "situationHouse"), text(s, "situationRealityImage")),
      numberedTask(s, "situationFacts", 3, question(s, "situationFacts")*),
      numberedTask(s, "situationEmotions", 4, question(s, "situationEmotions")*),
      term(s, "situationIsotropy"),
      numberedTask(s, "situationIsotropyProblem", 5, question(s, "situationIsotropyProblem")*),
      numberedTask(s, "situationCompare", 6, parts(s, "situationCompareA", "situationCompareB")*),
      numberedTask(s, "situationImproved", 7, text(s, "situationImproved"), lines(s, "situationImproved", 5, "proposal")))
  }

  private def objectivity = {
    val s = "objectivity"
    section(s,
      text(s, "objectivityLead"),
      numberedTask(s, "objectivityHierarchy", 1, text(s, "objectivityHierarchy"), term(s, "duden"),
        scale(s, "objectivityHierarchy", List("termRepresentative", "termEffectiveness", "termTransparency",
          "termNeutrality", "termSituation"), List("mainCriterion", "partOfEffectiveness", "partOfNeutrality"),
          Some(List(1, 0, 2, 0, 1))),
        text(s, "objectivityFurther"), answer(s, "objectivityFurther")),
      text(s, "objectivityQuestions"),
      numberedTask(s, "objectivityEffectiveness", 2, text(s, "objectivityEffectivenessA"),
        proContra(s, "objectivityEffectiveness", List("awsMoreEffective", "soldiersMoreEffective")),
        text(s, "objectivityEffectivenessB"), answer(s, "objectivityEffectivenessB")),
      numberedTask(s, "objectivityNeutrality", 3, text(s, "objectivityNeutralityA"),
        proContra(s, "objectivityNeutrality", List("awsMoreNeutral", "soldiersMoreNeutral")),
        text(s, "objectivityNeutralityB"), answer(s, "objectivityNeutralityB")),
      numberedTask(s, "objectivityJudgement", 4, question(s, "objectivityJudgement")*))
  }

  private def responsibility = {
    val s = "responsibility"
    section(s,
      text(s, "responsibilityLead"),
      story(s, "case", "scenarioTitle", text(s, "responsibilityCase"), text(s, "responsibilityCaseImage"),
        text(s, "responsibilityCaseEnd")),
      term(s, "responsibilitySparrow"),
      numberedTask(s, "responsibilityArgument", 1, question(s, "responsibilityArgument")*),
      term(s, "responsibilityDevelopers"),
      numberedTask(s, "responsibilityDevelopersTask", 2, textAs(s, "developersA", "premisesA"),
        premises(s, "responsibilityDevelopers", "p1a", "p1b", "p1d"), textAs(s, "developersB", "premisesB"),
        answer(s, "responsibilityDevelopersB")),
      term(s, "responsibilityOperator"),
      numberedTask(s, "responsibilityOperatorTask", 3, textAs(s, "operatorA", "premisesA"),
        premises(s, "responsibilityOperator", "p2a", "p2b", "p2c"), textAs(s, "operatorB", "premisesB"),
        answer(s, "responsibilityOperatorB")),
      term(s, "responsibilityAws"),
      numberedTask(s, "responsibilityAwsTask", 4, textAs(s, "awsA", "premisesA"),
        premises(s, "responsibilityAws", "p3a", "p3b", "p3c"), textAs(s, "awsB", "premisesB"), answer(s, "responsibilityAwsB")),
      numberedTask(s, "responsibilityJudgement", 5, question(s, "responsibilityJudgement")*))
  }

  private def outlook = {
    val s = "outlook"
    section(s, text(s, "outlook"))
  }
}
