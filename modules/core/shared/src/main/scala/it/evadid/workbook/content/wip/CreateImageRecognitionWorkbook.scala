package it.evadid.workbook.content.wip

import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.content.NativeEditionFactory
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{StoryLabel, TermLabel}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.neuron.*
import it.evadid.workbook.interactions.pixel.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.session.user.{User, UserId}

/** Dominic Schattka's workbook "Bilderkennung mit neuronalen Netzen" (`20260925Bilderkennung.zip`), texts in the
  * language map `imageRecognitionWorkbook`. Chapters 1–3 follow the original box by box (scope = the section); chapter
  * 4 and the school-chatbot activity are digital adaptations. Answers that predate the edition keep their IDs
  * (`keptId`). What differs from the original: [image recognition workbook](docs/lookandfeel/workbooks/image-recognition.md).
  */
case class CreateImageRecognitionWorkbook() extends NativeEditionFactory {
  import CreateImageRecognitionWorkbook.*

  override protected def group: String = "imageRecognitionWorkbook"

  override protected def idPrefix: String = "image"

  override val workbookId = WorkbookId("workbookImageRecognition")

  /** A task box: its title `<name>Title` over the task text `name` and its answer elements. */
  private def task(scope: String, name: String, elements: WorkbookElement*): WorkbookElement =
    box(scope, name, s"${name}Title", (text(scope, name) +: elements)*)

  /** A task answered in free text. */
  private def written(scope: String, name: String): WorkbookElement = task(scope, name, answer(scope, name))

  /** A reading box of the original: the text `key` (and the pictures `extra`) under the heading `<key>Title`. */
  private def reading(scope: String, key: String, extra: String*): WorkbookElement =
    infoOf(scope, key, s"${key}Title", StoryLabel, (key +: extra).map(text(scope, _))*)

  /** The prompt `key` followed by its free text answer, which predates the edition and keeps the ID `image-<key>`. */
  private def keptReflection(scope: String, key: String): List[WorkbookElement] =
    List(text(scope, key), createTextInput(keptId(key)))

  override def createWorkbook: Workbook = workbook(group + "/workbookTitle",
    List(introduction, everyday, thresholdNeuron, binaryPixels, generalization, schoolChatbots),
    User("Dominic Schattka", UserId("author-image-recognition-dominic-schattka"), ""))

  private def introduction = {
    val s = "introduction"
    section(s,
      box(s, "modelAlwaysRight", "introTitle", text(s, "introText"),
        contentChoice(keptId("prior-opinion"), id("opinionPrompt"), List(id("opinionYes"), id("opinionNo"), id("opinionUnsure"))),
        createTextInput(keptId("opinion-reason"))),
      reading(s, "carFuture"),
      task(s, "hazards", text(s, "streetImage"), table(s, "hazards", Some("number"), numbers(5), List("hazard", "description"))),
      reading(s, "sensors"),
      task(s, "video", table(s, "video", Some("situation"), List("lidar", "camera"),
        List("movement", "fog", "rain", "sun", "deception"),
        // As reported on the video: LiDAR mastered every situation, the camera car only movement and sun.
        List(List.fill(5)(true), List(true, false, false, true, false)).map(_.map(mastered =>
          EditableTableCell.choice(List(id("mastered"), id("notMastered")), Some(id(if mastered then "mastered" else "notMastered"))))))),
      text(s, "teslaDecision"),
      written(s, "safeFeeling"),
      text(s, "camerasQuestion"))
  }

  private def everyday = {
    val s = "everyday"
    section(s,
      reading(s, "photoStory"),
      task(s, "findCats", text(s, "photoLibrary"), answer(s, "findCats")),
      text(s, "searchApps"),
      task(s, "ownSearch", table(s, "ownSearch", Some("number"), numbers(3), List("searchTerm", "searchWorked"))),
      text(s, "searchQueries"),
      task(s, "searchResults", text(s, "searchFoodImage"), text(s, "searchNatureImage"), text(s, "searchCatImage"),
        text(s, "searchDogImage"),
        table(s, "searchResults", Some("search"), List("searchFood", "searchNature", "searchCat", "searchDog"), List("noticed"))),
      text(s, "searchErrors"),
      written(s, "errorCause"),
      text(s, "learnMore"))
  }

  private def thresholdNeuron = {
    val s = "thresholdNeuron"
    val days = List("monday", "tuesday", "wednesday", "thursday", "friday")
    val letters = List("A", "B", "C", "D", "E", "F").map(l => s"label$l")
    val terms = List("inputLayer", "weights", "outputLayer", "neurons", "thresholds", "hiddenLayer")
    section(s,
      text(s, "computersIntro"),
      task(s, "computerUses", text(s, "computersImage"), answer(s, "computerUses")),
      term(s, "algorithm"),
      reading(s, "poolExample", "poolFlowchart", "poolDoubts"),
      task(s, "poolAlgorithm", text(s, "linaWeek"),
        // By the flowchart: only Friday is sunny, warm, with a friend and without homework.
        table(s, "poolAlgorithm", None, List("pool"), days, List(days.map(day => yesNo(Some(day == "friday")))))),
      text(s, "algorithmLimits"),
      term(s, "neuralNetwork"),
      task(s, "networkTerms", text(s, "networkTermsImage"),
        matching(s, "networkTerms", letters, terms, expected = List(3, 1, 4, 0, 5, 2))),
      text(s, "poolNetwork"),
      box(s, "poolNeuron", "poolNeuronTitle",
        text(s, "binaryTableTask"), binaryTable, text(s, "neuronTask"), poolExercise,
        contentChoice(keptId("threshold-boundary"), id("boundaryPrompt"), List(id("active"), id("inactive")), expected = Some(List(0))),
        contentChoice(keptId("weight-effects"), id("weightPrompt"), List(id("effectWeighted"), id("effectThreshold"),
          id("effectAlwaysRight")), allowMultiple = true, expected = Some(List(0, 1))),
        text(s, "reflection"), createTextInput(keptId("neuron-reflection"))),
      text(s, "networkSummary"))
  }

  private def binaryPixels = {
    val s = "binaryPixels"
    section(s,
      reading(s, "signIntro", "signScene"),
      task(s, "signProblems", text(s, "signPictures"),
        table(s, "signProblems", Some("picture"), List("picture1", "picture2", "picture3"), List("problems"))),
      reading(s, "resolution", "signSharp", "signPixelated", "resolutionCost"),
      box(s, "pixelsToFeatures", "pixelChapter",
        text(s, "pixelRecreateTask"), pixelRecreation, text(s, "pixelNumbering"), text(s, "pixelNumberingImage"),
        text(s, "pixelProbeTask"), text(s, "networkSixSevenImage"), pixelExperiment,
        text(s, "outputGroups"),
        table(s, "outputGroups", Some("digit"), digitKeys, List("outputNeuron"),
          digitImages.map(image => List(EditableTableCell.choice(outputGroups.map(id), Some(id(outputGroup(image))))))),
        contentChoice(keptId("pixel-uniqueness"), id("pixelUniqueness"), List(id("opinionYes"), id("opinionNo")), expected = Some(List(1))),
        text(s, "pixelReflection"), createTextInput(keptId("pixel-reflection"))),
      task(s, "guessingGame", answer(s, "guessingGame")),
      term(s, "featureImportance"),
      task(s, "networkRows",
        table(s, "networkRows", Some("detector"), List("bottomProbe", "leftProbe", "rightProbe"),
          List("detectorPixels", "detectorThreshold", "detectorDigits")),
        text(s, "networkRowsCheck"),
        BinaryPixelInteraction(eid(s, "network-rows-pixels"), id("networkRowsPixelsTitle"), digitImages(8),
          probes = detectors, presets = digitPresets)),
      task(s, "digitNeurons", outputDigits.flatMap(digit => List(text(s, s"digitNeuron$digit"), digitNeuron(s, digit)))*),
      text(s, "networkDone"))
  }

  private def generalization = {
    val s = "generalization"
    section(s, box(s, "robustnessGeneralization", "generalizationTitle",
      (List(text(s, "robustnessTask"), pixelRobustness, text(s, "robustnessObservationTask"), robustnessObservations) ++
        List("adversarialReflection", "generalizationReflection", "mnistReflection", "recognitionReassessment",
          "roadSignReflection").flatMap(keptReflection(s, _)))*))
  }

  private def schoolChatbots = {
    val s = "schoolChatbots"
    section(s, box(s, "schoolChatbotAdvice", "schoolChatbotsTitle",
      (List(text(s, "schoolChatbotScenario"), chatbotResearch, text(s, "schoolChatbotAssessmentTask"), chatbotAssessment) ++
        keptReflection(s, "schoolChatbotJudgment"))*))
  }

  // Binary encoding of the source's week: Lina available, a friend available,
  // homework finished, sunny/warm. Desired visits: Wednesday and Friday.
  private lazy val binaryTable: AnswerTableInteraction = AnswerTableInteraction(keptId("binary-week"), id("binaryTableTitle"),
    poolExercise.inputLabels, poolExercise.examples.map(_.label),
    poolExercise.inputLabels.indices.toList.map(input => poolExercise.examples.zipWithIndex.map { (example, day) =>
      val bit = example.inputs(input).toInt.toString
      // The first column is a worked example; learners complete the remaining days.
      val value = id(if bit == "1" then "one" else "zero")
      if day == 0 then FixedTableCell(value)
      else EditableTableCell.choice(List(id("zero"), id("one")), Some(value))
    }))

  private lazy val poolExercise = ThresholdNeuronInteraction(keptId("pool-neuron"),
    List(id("lina"), id("friends"), id("school"), id("weather")),
    List(
      NeuronExample(id("monday"), List(1, 0, 1, 1), false),
      NeuronExample(id("tuesday"), List(0, 1, 0, 0), false),
      NeuronExample(id("wednesday"), List(1, 1, 0, 1), true),
      NeuronExample(id("thursday"), List(0, 1, 1, 0), false),
      NeuronExample(id("friday"), List(1, 1, 1, 1), true)
    ), NeuronParameters(List(1, 1, 1, 1), 4))

  private def digitKeys: Seq[String] = digitImages.indices.map(digit => s"pixelDigit$digit")

  private def digitPresets: Seq[PixelPreset] =
    digitImages.zip(digitKeys).map((image, key) => PixelPreset(id(key), image))

  private def pixelRecreation = BinaryPixelInteraction(keptId("pixel-recreation"), id("pixelRecreateTitle"),
    BinaryPixelImage.blank(5, 3), expected = Some(digitImages(7)))

  /** The network of part 2 chapter 3, task 2: the top and the middle row. */
  private def pixelExperiment = BinaryPixelInteraction(keptId("pixel-experiment"), id("pixelExperimentTitle"), digitImages(7),
    probes = List(topRow, middleRow), presets = digitPresets)

  /** The four groups of digits the network of the top and the middle row tells apart. */
  private val outputGroups = List("groupTop", "groupMiddle", "groupBoth", "groupNone")

  private def outputGroup(image: BinaryPixelImage): String = (topRow.activates(image), middleRow.activates(image)) match {
    case (true, false) => "groupTop"
    case (false, true) => "groupMiddle"
    case (true, true) => "groupBoth"
    case (false, false) => "groupNone"
  }

  private def probe(key: String, cells: Seq[PixelPosition]) = PixelThresholdProbe(id(key), cells, cells.size)

  private val topRow = probe("pixelTopProbe", (0 until 3).map(PixelPosition(0, _)))
  private val middleRow = probe("pixelMiddleProbe", (0 until 3).map(PixelPosition(2, _)))

  /** The hidden neurons of part 2 chapter 3 after task 5, in the original's order. */
  private val detectors: Seq[PixelThresholdProbe] = List(topRow, probe("leftProbe", (0 until 5).map(PixelPosition(_, 0))),
    middleRow, probe("rightProbe", (0 until 5).map(PixelPosition(_, 2))), probe("bottomProbe", (0 until 3).map(PixelPosition(4, _))))

  /** Task 6: an output neuron over the five detectors that is active for `digit` only. */
  private def digitNeuron(scope: String, digit: Int) = ThresholdNeuronInteraction(eid(scope, s"digit-neuron-$digit"),
    detectors.map(_.label), digitImages.zip(digitKeys).zipWithIndex.map { case ((image, key), d) =>
      NeuronExample(id(key), detectors.map(p => if p.activates(image) then 1.0 else 0.0), d == digit)
    }, NeuronParameters(detectors.map(_ => 1.0), 3))

  // Part 2 chapter 4: the one-pixel detector recognizes 1 among the ten source templates.
  // Variants are explicitly digital counterfactuals, not transcriptions of every PDF illustration.
  private def pixelRobustness = BinaryPixelInteraction(keptId("pixel-robustness"), id("robustnessTitle"), digitImages(1),
    probes = List(PixelThresholdProbe(id("onePixelProbe"), List(PixelPosition(1, 1)), 1)),
    presets = List(PixelPreset(id("originalOne"), digitImages(1)), PixelPreset(id("missingPixelOne"), oneWithoutFeature),
      PixelPreset(id("invertedOne"), invertedOne)) ++ digitPresets)

  private def robustnessObservations = AnswerTableInteraction.editable(keptId("robustness-observations"), group, "robustnessTable",
    List("originalOne", "missingPixelOne", "invertedOne"), List("humanInterpretation", "detectorOutput", "robustnessReason"))
  private def chatbotResearch = AnswerTableInteraction.editable(keptId("chatbot-research"), group, "chatbotResearchTitle",
    List("transformerDefinition", "transformerStructure", "transformerInputOutput", "transformerGeneration", "transformerProblems"),
    List("researchFinding", "researchSource"))
  private def chatbotAssessment = AnswerTableInteraction.editable(keptId("chatbot-assessment"), group, "chatbotAssessmentTitle",
    List("schoolHomework", "schoolExamPreparation", "schoolLessonPlanning", "schoolAssessment"),
    List("schoolBenefit", "schoolRisk", "schoolCondition"))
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
