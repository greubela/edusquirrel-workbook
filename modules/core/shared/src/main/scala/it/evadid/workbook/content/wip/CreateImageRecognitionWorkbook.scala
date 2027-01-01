package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.neuron.*
import it.evadid.workbook.interactions.pixel.*
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.content.SharedHeadings
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction

/** Dominic Schattka's workbook "Bilderkennung mit neuronalen Netzen" (`20260925Bilderkennung.zip`), texts in the
  * language map `imageRecognitionWorkbook`. Chapters 1–3 follow the original box by box; chapter 4 and the
  * school-chatbot activity are digital adaptations. What differs from the original: [image recognition workbook](docs/lookandfeel/workbooks/image-recognition.md).
  */
case class CreateImageRecognitionWorkbook() extends WorkbookFactory {
  import CreateImageRecognitionWorkbook.*

  private val group = "imageRecognitionWorkbook"

  private val key = LanguageMapContentId.inGroup(group)

  override val workbookId = WorkbookId("workbookImageRecognition")

  override def createWorkbook: Workbook = workbook(key("workbookTitle"),
    List(introduction, everyday, thresholdNeuron, binaryPixels, generalization, schoolChatbots),
    User("Dominic Schattka", UserId("author-image-recognition-dominic-schattka"), ""))

  private def introduction = {
    WorkbookSection.titled(ElementId("image-introduction"), key("introductionTitle"), List(
      ExerciseContainer(ElementId("image-introduction-model-always-right-box"), key("introTitle"), List(
        ContentDisplay.text(ElementId("image-introduction-intro-text"), key("introText")),
        WorkbookContentChoiceInteraction.of(ElementId("image-prior-opinion"), key("opinionPrompt"), List(key("opinionYes"), key("opinionNo"), key("opinionUnsure"))),
        TextInteraction(ElementId("image-opinion-reason")))),
      LabeledWorkbookElement.group(ElementId("image-introduction-car-future-box"), key("carFutureTitle"), StoryLabel, List(ContentDisplay.text(ElementId("image-introduction-car-future"), key("carFuture")))),
      ExerciseContainer(ElementId("image-introduction-hazards-box"), key("hazardsTitle"), List(
        ContentDisplay.text(ElementId("image-introduction-hazards"), key("hazards")),
        ImageMarksInteraction(ElementId("image-introduction-hazards-marks"), key("streetImage"), Some(key("hazardEffect"))))),
      LabeledWorkbookElement.group(ElementId("image-introduction-sensors-box"), key("sensorsTitle"), StoryLabel, List(ContentDisplay.text(ElementId("image-introduction-sensors"), key("sensors")))),
      ExerciseContainer(ElementId("image-introduction-video-box"), key("videoTitle"), List(
        ContentDisplay.text(ElementId("image-introduction-video"), key("video")),
        AnswerTableInteraction(ElementId("image-introduction-video-table"), key("videoTitle"), List(key("lidar"), key("camera")), List(key("movement"), key("fog"), key("rain"), key("sun"), key("deception")),
          // As reported on the video: LiDAR mastered every situation, the camera car only movement and sun.
          List(List.fill(5)(true), List(true, false, false, true, false)).map(_.map(mastered => EditableTableCell.binary(key("mastered"), key("notMastered"), Some(mastered)))),
          Some(key("situation"))))),
      ExerciseContainer(ElementId("image-introduction-safe-feeling-box"), key("safeFeelingTitle"), List(
        ContentDisplay.text(ElementId("image-introduction-tesla-decision"), key("teslaDecision")),
        ContentDisplay.text(ElementId("image-introduction-safe-feeling"), key("safeFeeling")),
        TextInteraction(ElementId("image-introduction-safe-feeling-answer")))),
      ExerciseContainer(ElementId("image-introduction-cameras-question-box"), SharedHeadings.next, List(ContentDisplay.text(ElementId("image-introduction-cameras-question"), key("camerasQuestion"))))))
  }

  private def everyday = {
    WorkbookSection.titled(ElementId("image-everyday"), key("everydayTitle"), List(
      LabeledWorkbookElement.group(ElementId("image-everyday-photo-story-box"), key("photoStoryTitle"), StoryLabel, List(ContentDisplay.text(ElementId("image-everyday-photo-story"), key("photoStory")))),
      ExerciseContainer(ElementId("image-everyday-find-cats-box"), key("findCatsTitle"), List(
        ContentDisplay.text(ElementId("image-everyday-find-cats"), key("findCats")),
        ImageMarksInteraction(ElementId("image-everyday-find-cats-marks"), key("photoLibrary"), areas = catPhotos),
        TextInteraction(ElementId("image-everyday-find-cats-answer")))),
      ExerciseContainer(ElementId("image-everyday-own-search-box"), key("ownSearchTitle"), List(
        ContentDisplay.text(ElementId("image-everyday-search-apps"), key("searchApps")),
        ContentDisplay.text(ElementId("image-everyday-own-search"), key("ownSearch")),
        AnswerTableInteraction.editable(ElementId("image-everyday-own-search-table"), key("ownSearchTitle"), (1 to 3).map(i => key(s"row$i")), List(key("searchTerm"), key("searchWorked")), Some(key("number"))))),
      ExerciseContainer(ElementId("image-everyday-search-results-box"), key("searchResultsTitle"), List(
        ContentDisplay.text(ElementId("image-everyday-search-queries"), key("searchQueries")),
        ContentDisplay.text(ElementId("image-everyday-search-results"), key("searchResults")),
        ContentDisplay.text(ElementId("image-everyday-search-food-image"), key("searchFoodImage")),
        ContentDisplay.text(ElementId("image-everyday-search-nature-image"), key("searchNatureImage")),
        ContentDisplay.text(ElementId("image-everyday-search-cat-image"), key("searchCatImage")),
        ContentDisplay.text(ElementId("image-everyday-search-dog-image"), key("searchDogImage")),
        AnswerTableInteraction.editable(ElementId("image-everyday-search-results-table"), key("searchResultsTitle"), List(key("searchFood"), key("searchNature"), key("searchCat"), key("searchDog")), List(key("noticed")), Some(key("search"))))),
      ExerciseContainer(ElementId("image-everyday-error-cause-box"), key("errorCauseTitle"), List(
        ContentDisplay.text(ElementId("image-everyday-search-errors"), key("searchErrors")),
        ContentDisplay.text(ElementId("image-everyday-error-cause"), key("errorCause")),
        TextInteraction(ElementId("image-everyday-error-cause-answer")))),
      ExerciseContainer(ElementId("image-everyday-learn-more-box"), SharedHeadings.next, List(ContentDisplay.text(ElementId("image-everyday-learn-more"), key("learnMore"))))))
  }

  private def thresholdNeuron = {
    val days = List("monday", "tuesday", "wednesday", "thursday", "friday")
    val letters = List("A", "B", "C", "D", "E", "F").map(l => s"label$l")
    val terms = List("inputLayer", "weights", "outputLayer", "neurons", "thresholds", "hiddenLayer")
    WorkbookSection.titled(ElementId("image-threshold-neuron"), key("thresholdNeuronTitle"), List(
      ExerciseContainer(ElementId("image-threshold-neuron-computers-intro-box"), SharedHeadings.overview, List(ContentDisplay.text(ElementId("image-threshold-neuron-computers-intro"), key("computersIntro")))),
      ExerciseContainer(ElementId("image-threshold-neuron-computer-uses-box"), key("computerUsesTitle"), List(
        ContentDisplay.text(ElementId("image-threshold-neuron-computer-uses"), key("computerUses")),
        ContentDisplay.text(ElementId("image-threshold-neuron-computers-image"), key("computersImage")),
        TextInteraction(ElementId("image-threshold-neuron-computer-uses-answer")))),
      LabeledWorkbookElement.term(ElementId("image-threshold-neuron-algorithm-box"), key("algorithm")),
      LabeledWorkbookElement.group(ElementId("image-threshold-neuron-pool-example-box"), key("poolExampleTitle"), StoryLabel, List(
        ContentDisplay.text(ElementId("image-threshold-neuron-pool-example"), key("poolExample")),
        ContentDisplay.text(ElementId("image-threshold-neuron-pool-flowchart"), key("poolFlowchart")),
        ContentDisplay.text(ElementId("image-threshold-neuron-pool-doubts"), key("poolDoubts")))),
      ExerciseContainer(ElementId("image-threshold-neuron-pool-algorithm-box"), key("poolAlgorithmTitle"), List(
        ContentDisplay.text(ElementId("image-threshold-neuron-pool-algorithm"), key("poolAlgorithm")),
        ContentDisplay.text(ElementId("image-threshold-neuron-lina-week"), key("linaWeek")),
        // By the flowchart: only Friday is sunny, warm, with a friend and without homework.
        AnswerTableInteraction(ElementId("image-threshold-neuron-pool-algorithm-table"), key("poolAlgorithmTitle"), List(key("pool")), days.map(key), List(days.map(day => EditableTableCell.binary(key("yes"), key("no"), Some(day == "friday"))))))),
      ExerciseContainer(ElementId("image-threshold-neuron-algorithm-limits-box"), key("algorithmLimitsTitle"), List(
        ContentDisplay.text(ElementId("image-threshold-neuron-algorithm-limits"), key("algorithmLimits")),
        LabeledWorkbookElement.term(ElementId("image-threshold-neuron-neural-network-box"), key("neuralNetwork")))),
      ExerciseContainer(ElementId("image-threshold-neuron-network-terms-box"), key("networkTermsTitle"), List(
        ContentDisplay.text(ElementId("image-threshold-neuron-network-terms"), key("networkTerms")),
        ContentDisplay.text(ElementId("image-threshold-neuron-network-terms-image"), key("networkTermsImage")),
        AssignmentInteraction.matching(ElementId("image-threshold-neuron-network-terms-matching"), None, letters.map(k => WorkbookContent(key(k))), terms.map(k => WorkbookContent(key(k))), Some(List(3, 1, 4, 0, 5, 2))))),
      ExerciseContainer(ElementId("image-threshold-neuron-pool-neuron-box"), key("poolNeuronTitle"), List(
        ContentDisplay.text(ElementId("image-threshold-neuron-pool-network"), key("poolNetwork")),
        ContentDisplay.text(ElementId("image-threshold-neuron-binary-table-task"), key("binaryTableTask")),
        binaryTable,
        ContentDisplay.text(ElementId("image-threshold-neuron-neuron-task"), key("neuronTask")),
        poolExercise,
        WorkbookContentChoiceInteraction.of(ElementId("image-threshold-boundary"), key("boundaryPrompt"), List(key("active"), key("inactive")), expected = Some(List(0))),
        WorkbookContentChoiceInteraction.of(ElementId("image-weight-effects"), key("weightPrompt"), List(key("effectWeighted"), key("effectThreshold"),
          key("effectAlwaysRight")), multiple = true, expected = Some(List(0, 1))),
        ContentDisplay.text(ElementId("image-threshold-neuron-reflection"), key("reflection")),
        TextInteraction(ElementId("image-neuron-reflection")))),
      ExerciseContainer(ElementId("image-threshold-neuron-network-summary-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("image-threshold-neuron-network-summary"), key("networkSummary"))))))
  }

  private def binaryPixels = {
    WorkbookSection.titled(ElementId("image-binary-pixels"), key("binaryPixelsTitle"), List(
      LabeledWorkbookElement.group(ElementId("image-binary-pixels-sign-intro-box"), key("signIntroTitle"), StoryLabel, List(
        ContentDisplay.text(ElementId("image-binary-pixels-sign-intro"), key("signIntro")),
        ContentDisplay.text(ElementId("image-binary-pixels-sign-scene"), key("signScene")))),
      ExerciseContainer(ElementId("image-binary-pixels-sign-problems-box"), key("signProblemsTitle"), List(
        ContentDisplay.text(ElementId("image-binary-pixels-sign-problems"), key("signProblems")),
        ContentDisplay.text(ElementId("image-binary-pixels-sign-pictures"), key("signPictures")),
        AnswerTableInteraction.editable(ElementId("image-binary-pixels-sign-problems-table"), key("signProblemsTitle"), List(key("picture1"), key("picture2"), key("picture3")), List(key("problems")), Some(key("picture"))))),
      LabeledWorkbookElement.group(ElementId("image-binary-pixels-resolution-box"), key("resolutionTitle"), StoryLabel, List(
        ContentDisplay.text(ElementId("image-binary-pixels-resolution"), key("resolution")),
        ContentDisplay.text(ElementId("image-binary-pixels-sign-sharp"), key("signSharp")),
        ContentDisplay.text(ElementId("image-binary-pixels-sign-pixelated"), key("signPixelated")),
        ContentDisplay.text(ElementId("image-binary-pixels-resolution-cost"), key("resolutionCost")))),
      ExerciseContainer(ElementId("image-binary-pixels-pixels-to-features-box"), key("pixelChapter"), List(
        ContentDisplay.text(ElementId("image-binary-pixels-pixel-recreate-task"), key("pixelRecreateTask")),
        pixelRecreation,
        ContentDisplay.text(ElementId("image-binary-pixels-pixel-numbering"), key("pixelNumbering")),
        ContentDisplay.text(ElementId("image-binary-pixels-pixel-numbering-image"), key("pixelNumberingImage")),
        ContentDisplay.text(ElementId("image-binary-pixels-pixel-probe-task"), key("pixelProbeTask")),
        ContentDisplay.text(ElementId("image-binary-pixels-network-six-seven-image"), key("networkSixSevenImage")),
        pixelExperiment,
        ContentDisplay.text(ElementId("image-binary-pixels-output-groups"), key("outputGroups")),
        AnswerTableInteraction(ElementId("image-binary-pixels-output-groups-table"), key("outputGroupsTitle"), digitKeys.map(key), List(key("outputNeuron")), digitImages.map(image => List(EditableTableCell.choice(outputGroups.map(key), Some(key(outputGroup(image)))))), Some(key("digit"))),
        WorkbookContentChoiceInteraction.of(ElementId("image-pixel-uniqueness"), key("pixelUniqueness"), List(key("opinionYes"), key("opinionNo")), expected = Some(List(1))),
        ContentDisplay.text(ElementId("image-binary-pixels-pixel-reflection"), key("pixelReflection")),
        TextInteraction(ElementId("image-pixel-reflection")))),
      ExerciseContainer(ElementId("image-binary-pixels-guessing-game-box"), key("guessingGameTitle"), List(
        ContentDisplay.text(ElementId("image-binary-pixels-guessing-game"), key("guessingGame")),
        TextInteraction(ElementId("image-binary-pixels-guessing-game-answer")))),
      LabeledWorkbookElement.term(ElementId("image-binary-pixels-feature-importance-box"), key("featureImportance")),
      ExerciseContainer(ElementId("image-binary-pixels-network-rows-box"), key("networkRowsTitle"), List(
        ContentDisplay.text(ElementId("image-binary-pixels-network-rows"), key("networkRows")),
        AnswerTableInteraction.editable(ElementId("image-binary-pixels-network-rows-table"), key("networkRowsTitle"), List(key("bottomProbe"), key("leftProbe"), key("rightProbe")), List(key("detectorPixels"), key("detectorThreshold"), key("detectorDigits")), Some(key("detector"))),
        ContentDisplay.text(ElementId("image-binary-pixels-network-rows-check"), key("networkRowsCheck")),
        BinaryPixelInteraction(ElementId("image-binary-pixels-network-rows-pixels"), key("networkRowsPixelsTitle"), digitImages(8),
          probes = detectors, presets = digitPresets))),
      ExerciseContainer(ElementId("image-binary-pixels-digit-neurons-box"), key("digitNeuronsTitle"), List(
        ContentDisplay.text(ElementId("image-binary-pixels-digit-neurons"), key("digitNeurons"))) ++ outputDigits.flatMap(digit => List(ContentDisplay.text(ElementId(s"image-binary-pixels-digit-neuron$digit"), key(s"digitNeuron$digit")), digitNeuron(digit)))),
      ExerciseContainer(ElementId("image-binary-pixels-network-done-box"), SharedHeadings.learned, List(ContentDisplay.text(ElementId("image-binary-pixels-network-done"), key("networkDone"))))))
  }

  private def generalization = {
    WorkbookSection.titled(ElementId("image-generalization"), key("generalizationTitle"), List(
      ExerciseContainer(ElementId("image-generalization-robustness-generalization-box"), key("generalizationTitle"), (List(ContentDisplay.text(ElementId("image-generalization-robustness-task"), key("robustnessTask")), pixelRobustness, ContentDisplay.text(ElementId("image-generalization-robustness-observation-task"), key("robustnessObservationTask")), robustnessObservations) ++
        List("adversarialReflection", "generalizationReflection", "mnistReflection", "recognitionReassessment",
          "roadSignReflection").flatMap(name => TextInteraction.question(key(name), ElementId(s"image-$name")))))))
  }

  private def schoolChatbots = {
    WorkbookSection.titled(ElementId("image-school-chatbots"), key("schoolChatbotsTitle"), List(
      ExerciseContainer(ElementId("image-school-chatbots-school-chatbot-advice-box"), key("schoolChatbotsTitle"), (List(ContentDisplay.text(ElementId("image-school-chatbots-school-chatbot-scenario"), key("schoolChatbotScenario")), chatbotResearch, ContentDisplay.text(ElementId("image-school-chatbots-school-chatbot-assessment-task"), key("schoolChatbotAssessmentTask")), chatbotAssessment) ++
        TextInteraction.question(key("schoolChatbotJudgment"), ElementId("image-schoolChatbotJudgment"))))))
  }

  // Binary encoding of the source's week: Lina available, a friend available,
  // homework finished, sunny/warm. Desired visits: Wednesday and Friday.
  private lazy val binaryTable: AnswerTableInteraction = AnswerTableInteraction(ElementId("image-binary-week"), key("binaryTableTitle"),
    poolExercise.inputLabels, poolExercise.examples.map(_.label),
    poolExercise.inputLabels.indices.toList.map(input => poolExercise.examples.zipWithIndex.map { (example, day) =>
      val bit = example.inputs(input).toInt.toString
      // The first column is a worked example; learners complete the remaining days.
      val value = if bit == "1" then "one" else "zero"
      if day == 0 then FixedTableCell(key(value))
      else EditableTableCell.choice(List(key("zero"), key("one")), Some(key(value)))
    }))

  private lazy val poolExercise = ThresholdNeuronInteraction(ElementId("image-pool-neuron"),
    List(key("lina"), key("friends"), key("school"), key("weather")),
    List(
      NeuronExample(key("monday"), List(1, 0, 1, 1), false),
      NeuronExample(key("tuesday"), List(0, 1, 0, 0), false),
      NeuronExample(key("wednesday"), List(1, 1, 0, 1), true),
      NeuronExample(key("thursday"), List(0, 1, 1, 0), false),
      NeuronExample(key("friday"), List(1, 1, 1, 1), true)
    ), NeuronParameters(List(1, 1, 1, 1), 4))

  private def digitKeys: Seq[String] = digitImages.indices.map(digit => s"pixelDigit$digit")

  private def digitPresets: Seq[PixelPreset] =
    digitImages.zip(digitKeys).map((image, name) => PixelPreset(key(name), image))

  private def pixelRecreation = BinaryPixelInteraction(ElementId("image-pixel-recreation"), key("pixelRecreateTitle"),
    BinaryPixelImage.blank(5, 3), expected = Some(digitImages(7)))

  /** The network of part 2 chapter 3, task 2: the top and the middle row. */
  private def pixelExperiment = BinaryPixelInteraction(ElementId("image-pixel-experiment"), key("pixelExperimentTitle"), digitImages(7),
    probes = List(topRow, middleRow), presets = digitPresets)

  /** The photos with cats in the photo library, whose grid of five columns fills the picture below its header. */
  private val catPhotos: Seq[Bounds[Double]] = {
    val (firstRowTop, rowHeight, pictureHeight) = (141.0, 138.0, 970.0)
    List((3, 1), (3, 2), (4, 0), (4, 2), (4, 3), (4, 4), (5, 2), (5, 3), (5, 4)).map { (row, column) =>
      def top(row: Int): Double = (firstRowTop + row * rowHeight) / pictureHeight

      Bounds.fromPoints(Point(column / 5.0, top(row)), Point((column + 1) / 5.0, top(row + 1)))
    }
  }

  /** The four groups of digits the network of the top and the middle row tells apart. */
  private val outputGroups = List("groupTop", "groupMiddle", "groupBoth", "groupNone")

  private def outputGroup(image: BinaryPixelImage): String = (topRow.activates(image), middleRow.activates(image)) match {
    case (true, false) => "groupTop"
    case (false, true) => "groupMiddle"
    case (true, true) => "groupBoth"
    case (false, false) => "groupNone"
  }

  private def probe(name: String, cells: Seq[PixelPosition]) = PixelThresholdProbe(key(name), cells, cells.size)

  private val topRow = probe("pixelTopProbe", (0 until 3).map(PixelPosition(0, _)))
  private val middleRow = probe("pixelMiddleProbe", (0 until 3).map(PixelPosition(2, _)))

  /** The hidden neurons of part 2 chapter 3 after task 5, in the original's order. */
  private val detectors: Seq[PixelThresholdProbe] = List(topRow, probe("leftProbe", (0 until 5).map(PixelPosition(_, 0))),
    middleRow, probe("rightProbe", (0 until 5).map(PixelPosition(_, 2))), probe("bottomProbe", (0 until 3).map(PixelPosition(4, _))))

  /** Task 6: an output neuron over the five detectors that is active for `digit` only. */
  private def digitNeuron(digit: Int) = ThresholdNeuronInteraction(ElementId(s"image-binary-pixels-digit-neuron-$digit"),
    detectors.map(_.label), digitImages.zip(digitKeys).zipWithIndex.map { case ((image, name), d) =>
      NeuronExample(key(name), detectors.map(p => if p.activates(image) then 1.0 else 0.0), d == digit)
    }, NeuronParameters(detectors.map(_ => 1.0), 3))

  // Part 2 chapter 4: the one-pixel detector recognizes 1 among the ten source templates.
  // Variants are explicitly digital counterfactuals, not transcriptions of every PDF illustration.
  private def pixelRobustness = BinaryPixelInteraction(ElementId("image-pixel-robustness"), key("robustnessTitle"), digitImages(1),
    probes = List(PixelThresholdProbe(key("onePixelProbe"), List(PixelPosition(1, 1)), 1)),
    presets = List(PixelPreset(key("originalOne"), digitImages(1)), PixelPreset(key("missingPixelOne"), oneWithoutFeature),
      PixelPreset(key("invertedOne"), invertedOne)) ++ digitPresets)

  private def robustnessObservations = AnswerTableInteraction.editable(ElementId("image-robustness-observations"), key("robustnessTable"),
    List("originalOne", "missingPixelOne", "invertedOne").map(key), List("humanInterpretation", "detectorOutput", "robustnessReason").map(key))
  private def chatbotResearch = AnswerTableInteraction.editable(ElementId("image-chatbot-research"), key("chatbotResearchTitle"),
    List("transformerDefinition", "transformerStructure", "transformerInputOutput", "transformerGeneration", "transformerProblems").map(key),
    List("researchFinding", "researchSource").map(key))
  private def chatbotAssessment = AnswerTableInteraction.editable(ElementId("image-chatbot-assessment"), key("chatbotAssessmentTitle"),
    List("schoolHomework", "schoolExamPreparation", "schoolLessonPlanning", "schoolAssessment").map(key),
    List("schoolBenefit", "schoolRisk", "schoolCondition").map(key))
}

object CreateImageRecognitionWorkbook {

  // Transcribed from Workbook_Teil2.pdf, physical page 2 (chapter 3).
  val digitImages: Seq[BinaryPixelImage] = List(
    List("111", "101", "101", "101", "111"),
    List("010", "010", "010", "010", "010"),
    List("111", "001", "111", "100", "111"),
    List("111", "001", "111", "001", "111"),
    List("101", "101", "111", "001", "001"),
    List("111", "100", "111", "001", "111"),
    List("100", "100", "111", "101", "111"),
    List("111", "001", "001", "001", "001"),
    List("111", "101", "111", "101", "111"),
    List("111", "101", "111", "001", "001")
  ).map(BinaryPixelImage.fromRows)

  val oneWithoutFeature: BinaryPixelImage = digitImages(1).toggle(PixelPosition(1, 1))
  val invertedOne: BinaryPixelImage = digitImages(1).copy(pixels = digitImages(1).pixels.map(!_))

  /** The digits of task 6's output neurons; the five detectors tell each of them from the other nine. */
  val outputDigits: Seq[Int] = List(8, 7, 4, 1)
}
