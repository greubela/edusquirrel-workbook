package it.evadid.workbook.content.wip

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.interactions.neuron.*
import it.evadid.workbook.interactions.pixel.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.elements.structure.Workbook

/** Partial adaptation including robustness/generalization and the school-chatbot advisory activity. */
case class CreateImageRecognitionWorkbook() extends WorkbookFactory {
  override val workbookId = WorkbookId("workbookImageRecognition")

  private def id(key: String) = LanguageMapContentId(s"digitalWorkbooks/$key")

  private def reflections(keys: String*) = reflectionPrompts("digitalWorkbooks", "image", keys)

  override def createWorkbook: Workbook = workbook("digitalWorkbooks/workbookTitle", List(
    section(ElementId("image-introduction"), "digitalWorkbooks/introTitle", List(container(ElementId("model-always-right"), "digitalWorkbooks/introTitle", List(
      contentDisplay(ElementId("model-always-right-intro"), "digitalWorkbooks/introText"),
      contentChoice(ElementId("image-prior-opinion"), id("opinionPrompt"), List(id("opinionYes"), id("opinionNo"), id("opinionUnsure"))),
      createTextInput(ElementId("image-opinion-reason"))
    )))),
    section(ElementId("image-threshold-neuron"), "digitalWorkbooks/neuronTitle", List(container(ElementId("threshold-neuron"), "digitalWorkbooks/neuronTitle", List(
      contentDisplay(ElementId("binary-table-task"), "digitalWorkbooks/binaryTableTask"),
      CreateImageRecognitionWorkbook.binaryTable,
      contentDisplay(ElementId("threshold-neuron-task"), "digitalWorkbooks/neuronTask"),
      CreateImageRecognitionWorkbook.poolExercise,
      contentChoice(ElementId("image-threshold-boundary"), id("boundaryPrompt"), List(id("active"), id("inactive")), expected = Some(List(0))),
      contentChoice(ElementId("image-weight-effects"), id("weightPrompt"), List(id("effectWeighted"), id("effectThreshold"), id("effectAlwaysRight")),
        allowMultiple = true, expected = Some(List(0, 1))),
      contentDisplay(ElementId("threshold-neuron-reflection-question"), "digitalWorkbooks/reflection"), createTextInput(ElementId("image-neuron-reflection"))
    )))),
    section(ElementId("image-binary-pixels"), "digitalWorkbooks/pixelChapter", List(container(ElementId("pixels-to-features"), "digitalWorkbooks/pixelChapter", List(
      contentDisplay(ElementId("pixel-recreate-task"), "digitalWorkbooks/pixelRecreateTask"),
      CreateImageRecognitionWorkbook.pixelRecreation,
      contentDisplay(ElementId("pixel-probe-task"), "digitalWorkbooks/pixelProbeTask"),
      CreateImageRecognitionWorkbook.pixelExperiment,
      contentChoice(ElementId("image-pixel-uniqueness"), id("pixelUniqueness"), List(id("opinionYes"), id("opinionNo")), expected = Some(List(1))),
      contentDisplay(ElementId("pixel-reflection-question"), "digitalWorkbooks/pixelReflection"), createTextInput(ElementId("image-pixel-reflection"))
    )))),
    section(ElementId("image-generalization"), "digitalWorkbooks/generalizationTitle", List(container(ElementId("robustness-generalization"), "digitalWorkbooks/generalizationTitle", List(
      contentDisplay(ElementId("pixel-robustness-task"), "digitalWorkbooks/robustnessTask"), CreateImageRecognitionWorkbook.pixelRobustness,
      contentDisplay(ElementId("robustness-observation-task"), "digitalWorkbooks/robustnessObservationTask"), CreateImageRecognitionWorkbook.robustnessObservations
    ) ++ reflections("adversarialReflection", "generalizationReflection", "mnistReflection", "recognitionReassessment", "roadSignReflection")))),
    section(ElementId("image-school-chatbots"), "digitalWorkbooks/schoolChatbotTitle", List(container(ElementId("school-chatbot-advice"), "digitalWorkbooks/schoolChatbotTitle", List(
      contentDisplay(ElementId("school-chatbot-scenario"), "digitalWorkbooks/schoolChatbotScenario"), CreateImageRecognitionWorkbook.chatbotResearch,
      contentDisplay(ElementId("school-chatbot-assessment-task"), "digitalWorkbooks/schoolChatbotAssessmentTask"), CreateImageRecognitionWorkbook.chatbotAssessment
    ) ++ reflections("schoolChatbotJudgment"))))
  ), User("Dominic Schattka", UserId("author-image-recognition-dominic-schattka"), ""))
}

object CreateImageRecognitionWorkbook {
  private def id(key: String) = LanguageMapContentId(s"digitalWorkbooks/$key")

  // Binary encoding of the source's week: Lina available, a friend available,
  // homework finished, sunny/warm. Desired visits: Wednesday and Friday.
  lazy val binaryTable: AnswerTableInteraction = AnswerTableInteraction(ElementId("image-binary-week"), id("binaryTableTitle"),
    poolExercise.inputLabels, poolExercise.examples.map(_.label),
    poolExercise.inputLabels.indices.toList.map(input => poolExercise.examples.zipWithIndex.map { (example, day) =>
      val bit = example.inputs(input).toInt.toString
      // The first column is a worked example; learners complete the remaining days.
      val value = id(if bit == "1" then "one" else "zero")
      if day == 0 then FixedTableCell(value)
      else EditableTableCell.choice(List(id("zero"), id("one")), Some(value))
    }))
  val poolExercise = ThresholdNeuronInteraction(ElementId("image-pool-neuron"),
    List(id("lina"), id("friends"), id("school"), id("weather")),
    List(
      NeuronExample(id("monday"), List(1, 0, 1, 1), false),
      NeuronExample(id("tuesday"), List(0, 1, 0, 0), false),
      NeuronExample(id("wednesday"), List(1, 1, 0, 1), true),
      NeuronExample(id("thursday"), List(0, 1, 1, 0), false),
      NeuronExample(id("friday"), List(1, 1, 1, 1), true)
    ), NeuronParameters(List(1, 1, 1, 1), 4))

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
  val pixelRecreation = BinaryPixelInteraction(ElementId("image-pixel-recreation"), id("pixelRecreateTitle"),
    BinaryPixelImage.blank(5, 3), expected = Some(digitImages(7)))
  val pixelExperiment = BinaryPixelInteraction(ElementId("image-pixel-experiment"), id("pixelExperimentTitle"), digitImages(7),
    probes = List(
      PixelThresholdProbe(id("pixelTopProbe"), (0 until 3).map(c => PixelPosition(0, c)).toList, 3),
      PixelThresholdProbe(id("pixelMiddleProbe"), (0 until 3).map(c => PixelPosition(2, c)).toList, 3)),
    presets = digitImages.zipWithIndex.map((image, digit) => PixelPreset(id(s"pixelDigit$digit"), image)))
  // Part 2 chapter 4: the one-pixel detector recognizes 1 among the ten source templates.
  // Variants are explicitly digital counterfactuals, not transcriptions of every PDF illustration.
  val oneWithoutFeature = digitImages(1).toggle(PixelPosition(1, 1))
  val invertedOne = digitImages(1).copy(pixels = digitImages(1).pixels.map(!_))
  val pixelRobustness = BinaryPixelInteraction(ElementId("image-pixel-robustness"), id("robustnessTitle"), digitImages(1),
    probes = List(PixelThresholdProbe(id("onePixelProbe"), List(PixelPosition(1, 1)), 1)),
    presets = List(PixelPreset(id("originalOne"), digitImages(1)), PixelPreset(id("missingPixelOne"), oneWithoutFeature),
      PixelPreset(id("invertedOne"), invertedOne)) ++ digitImages.zipWithIndex.map((image, digit) => PixelPreset(id(s"pixelDigit$digit"), image)))

  val robustnessObservations = AnswerTableInteraction.editable(ElementId("image-robustness-observations"), "digitalWorkbooks", "robustnessTable",
    List("originalOne", "missingPixelOne", "invertedOne"), List("humanInterpretation", "detectorOutput", "robustnessReason"))
  val chatbotResearch = AnswerTableInteraction.editable(ElementId("image-chatbot-research"), "digitalWorkbooks", "chatbotResearchTitle",
    List("transformerDefinition", "transformerStructure", "transformerInputOutput", "transformerGeneration", "transformerProblems"),
    List("researchFinding", "researchSource"))
  val chatbotAssessment = AnswerTableInteraction.editable(ElementId("image-chatbot-assessment"), "digitalWorkbooks", "chatbotAssessmentTitle",
    List("schoolHomework", "schoolExamPreparation", "schoolLessonPlanning", "schoolAssessment"),
    List("schoolBenefit", "schoolRisk", "schoolCondition"))
}
