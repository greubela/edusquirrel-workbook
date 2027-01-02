package it.evadid.workbook.serialization

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.workbook.interactions.ItemFeedback
import it.evadid.workbook.interactions.qr.EncodedQrCodes.encoded
import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.workbook.elements.{ContentView, DrawingSource}

import it.evadid.workbook.interactions.programming.{MaxCommandUsage, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}

import it.evadid.vm.code.defining.BeReference
import it.evadid.workbook.elements.display.ColumnPanel

import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.display.{ContentDisplay, CollapsibleInstructionElement, WorkbookSubmissionElement}
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, NumberInteraction, TextInteraction}
import it.evadid.workbook.elements.display.{MailPreview, MailSortingSolution, SketchDownload}
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem}
import upickle.default.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import WorkbookContentChoiceInteraction.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.grading.GradingImportance.OPTIONAL_TEST
import it.evadid.workbook.interactions.neuron.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, BaseUnit, MeasureUnit, NumberBound, NumberMode, NumberUnit, SiPrefix}
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.interactions.clustering.PointGroupsInteraction
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.workbook.interactions.flowChain.{FlowChainInteraction, FlowChainPart}
import it.evadid.workbook.interactions.pixel.*
import it.evadid.workbook.interactions.sketch.LineSketchInteraction
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingUnitTestGrader, SortingMethod}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.text.*
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.plot.{CoordinatePlotInteraction, PlotAxis}
import it.evadid.workbook.interactions.network.{Activation, NetworkAnswer, NetworkDataset, NetworkTrainerMode, NetworkTrainingInteraction, NeuralNetwork}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.interactions.compression.{CompressionExperimentInteraction, RunLengthText}
import it.evadid.workbook.interactions.blockchain.{TeachingBlock, TeachingChain}
import it.evadid.workbook.elements.structure.ExerciseGroup

object WorkbookElementSamples {

  import it.evadid.workbook.elements.display.LabeledWorkbookElement
  import LabeledWorkbookElement.{WorkbookLabel, HintLabel}
  import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection, ExerciseContainer, ExerciseSelection, LevelVariants, WorkbookLevel}
  import it.evadid.workbook.interactions.slideshow.Slideshow
  import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
  import it.evadid.workbook.interactions.mailbox.*
  import it.evadid.workbook.interactions.qr.*
  import it.evadid.workbook.interactions.qr.QrCode
  import it.evadid.vm.conversion.dependencies.KnownDependencies

  def content(id: String) = LanguageMapContentId(id)

  val lineGraphic = TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0")
  val twoForwards = MaxCommandUsage(occurrencesInCode = Map(BeReference.turtle("forward") -> 2))
  val turtleConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = twoForwards)

  /** One element of every registered element type (some types twice, in variants), as their codecs and renderers are
    * checked against the registry.
    */
  val elements: List[WorkbookElement] = {
    val reorder = ReorderInteraction.codeLines(
      ElementId("reorder-1"), List("move(10)", "turn(90)"), Python, seed = 7,
      hints = List(content("hint/one")), orderConstraints = List(0 -> 1)
    )
    val image = ContentDisplay(ElementId("image"), WorkbookContent(content("image/source")))
    val input = TextInteraction(ElementId("gpt-input"))
    val section = WorkbookSection(ElementId("section"), WorkbookSection.WorkbookSectionMetadata(content("section/title")), List(input))
    val workbook = Workbook(WorkbookId("workbook"), Workbook.WorkbookMetadata(Set.empty, Set.empty, content("workbook/title"), LanguageConfig(List(AppLanguage.English))), List(section))
    val special = " Quotes: \"hello\"; backslash: \\; newline:\nGrüße )({} "
    val inbox = Seq(Mail("mail", "sender@example.test", MailText.Written(special), MailText.Entry(content("mail/subject")), MailText.Written(special), Some(special), "2026-10-08", expectedFolder = Some(MailFolder.ARCHIVE)))
    List(
      CompressionExperimentInteraction(ElementId("compression"), content("compression/title"),
        RunLengthText(special)),
      SqlCommandExercise(ElementId("sql"), SqlDatabaseConfig("school_exercises"), s"SELECT '$special';"),
      CoordinatePlotInteraction(ElementId("plot"), content("plot/title"),
        content("plot/x"), content("plot/y"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10)),
      WorkbookContentChoiceInteraction.of(ElementId("choice"), content("choice/prompt"), Seq(content("choice/a"), content("choice/b")), multiple = true,
        expected = Some(Seq(1)), explanations = Map(0 -> content("choice/why"))),
      ThresholdNeuronInteraction(ElementId("neuron"), List(content("neuron/input")),
        List(NeuronExample(content("neuron/row"), List(1), true)), NeuronParameters(List(1), 1)),
      AnswerTableInteraction(ElementId("table"), content("table/title"), List(content("table/row"), content("table/numberRow")),
        List(content("table/a"), content("table/b")), List(List(
          FixedTableCell(content("table/given")), EditableTableCell(Some(AcceptedAnswer.spellings("table/zero", "table/one")), List(content("table/zero"), content("table/one")))),
          List(FixedTableCell(content("table/given")), EditableTableCell(Some(List(AcceptedAnswer.Number(BigDecimal("2.4"), BigDecimal("0.5"), Some(NumberUnit.Measure(MeasureUnit(Some(SiPrefix.Kilo), BaseUnit.WattHour)))),
            AcceptedAnswer.Spelling("2^1"))))))),
      FlowChainInteraction(ElementId("flow-chain"), List(FlowChainPart.Fixed(WorkbookContent(content("flow/sender"))), FlowChainPart.Gap,
        FlowChainPart.Fixed(WorkbookContent(content("flow/bank"))), FlowChainPart.Gap), List(content("flow/hint"))),
      ImageMarksInteraction(ElementId("image-marks"), content("marks/image"), Some(content("marks/question")),
        List(Bounds.fromPoints(Point(0.1, 0.2), Point(0.3, 0.7)))),
      PointGroupsInteraction(ElementId("point-groups"), List(List(Point(1.5, 2.0), Point(2.0, 2.0)), List(Point(9.0, 7.0)))),
      LineSketchInteraction(ElementId("line-sketch"), 5, 4, Some(List(RGBColor.blue, RGBColor(255, 136, 0, 128))), List(content("sketch/hint"))),
      PixelGuessingInteraction(ElementId("pixel-guessing"), List(PixelPreset(content("pixels/first"), BinaryPixelImage.fromRows(List("10"))),
        PixelPreset(content("pixels/second"), BinaryPixelImage.fromRows(List("11")))), List(1, 0)),
      BinaryPixelInteraction(ElementId("pixels"), content("pixels/title"), BinaryPixelImage.blank(1, 2),
        Some(BinaryPixelImage.fromRows(List("01"))),
        List(PixelThresholdProbe(content("pixels/probe"), List(PixelPosition(0, 1)), 1)),
        List(PixelPreset(content("pixels/preset"), BinaryPixelImage.fromRows(List("10"))))),
      SquareMiddleHashInteraction(ElementId("hash"), content("hash/title"), FindHashPreimage("22"), SquareMiddleHashAnswer("65")),
      Sha256Interaction(ElementId("sha256"), content("hash/sha256"), FindSha256Prefix(2), Sha256Answer("286")),
      EvacuationSimulationInteraction(ElementId("evacuation-simulation")),
      EvacuationConstructFloorInteraction(ElementId("evacuation")),
      EvacuationFlowInteraction(ElementId("evacuation-flow")),
      NetworkTrainingInteraction(ElementId("network"), NetworkDataset.Flags3x3,
        Some(NetworkAnswer(NeuralNetwork.random(Seq(9, 4, 2), Activation.ReLU, seed = 3), 20)), Some(90),
        Seq(NetworkTrainerMode.Weights, NetworkTrainerMode.Test)),
      UnicodeComparisonInteraction(ElementId("unicode"), content("text/unicode"), UnicodeComparisonAnswer("paypal.com", "payраl.com")),
      BlockchainInteraction(ElementId("chain"), content("hash/chain"), TeachingChain(
        List(TeachingBlock("Anna → Lukas: 4 HP")))),
      workbook, section,
      ExerciseContainer(ElementId("container"), content("container/title"), List(input)),
      ExerciseSelection(ElementId("selection"), content("selection/title"), 1, List(
        ExerciseSelection.Choice(MessageText.Entry(content("selection/square")), ProgrammingExercise.recreateTurtleShape(ElementId("selection-square"), ProgrammingState.fromRaw("forward(10)", Python), ShapeTarget.Drawing(lineGraphic))),
        ExerciseSelection.Choice(MessageText.Entry(content("selection/free")), ProgrammingExercise.free(ElementId("selection-free"))))),
      LevelVariants(ElementId("levels"), List(LevelVariants.Variant(WorkbookLevel.Entry, image),
        LevelVariants.Variant(WorkbookLevel.Advanced, ExerciseContainer(ElementId("levels-advanced"), content("container/title"), List(input))))),
      LabeledWorkbookElement(ElementId("labeled"), input, WorkbookLabel(content("label/hint"), HintLabel)),
      ColumnPanel(ElementId("columns"), List(image, input)),
      ExerciseGroup(ElementId("group"), List(image, input)),
      image, Slideshow(ElementId("slideshow"), List(image)),
      ProgrammingExercise.exploreProject(ElementId("turtle-explore"), special),
      ProgrammingExercise.freeDrawing(ElementId("turtle-free")),
      ProgrammingExercise.recreateTurtleShape(ElementId("turtle-shape"), ProgrammingState.fromRaw("forward(10)", Python), ShapeTarget.Drawing(lineGraphic), editorConfig = ProgrammingEditorConfig.embroidery.copy(maxCommandUsage = twoForwards).copy(allowedDependencies = Set(KnownDependencies.turtle).toSeq)),
      ProgrammingExercise.free(ElementId("programming"), editorConfig = ProgrammingEditorConfig.embroidery.copy(allowedDependencies = Set(KnownDependencies.turtle, KnownDependencies.fetchText).toSeq), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert True")))),
      PredictRunInteraction.withTextPrediction(ElementId("predict-run"), ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)),
        ElementId("predict-run-prediction"), Seq(LanguageMapContentId("test/hint"))),
      FindLineProgrammingExercise(ElementId("find-line"),
        ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)), 0, Seq(SnapLanguage, Java, Python)),
      ProgrammingExercise.java(ElementId("java"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None), editorConfig = ProgrammingEditorConfig.java.copy(allowedDependencies = Set(KnownDependencies.fetchText).toSeq)),
      ProgrammingExerciseStage(ElementId("java-stage"), ProgrammingExercise.java(ElementId("staged"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None)), content("exercise/stage"), Seq(ProgrammingUnitTestGrader.SampleTestId), Seq(ProgrammingExerciseStage.Detail(content("exercise/example-title"), content("exercise/example")))),
      ProgrammingExercise.sortList(ElementId("sort"), ProgrammingState.fromRaw("def sortiere(liste: list[int]):\n    pass", Python), "sortiere", Seq(3, 1, 2), Seq(Seq(2, 1), Seq()),
        SortingMethod.BubbleSort, Seq(Python), Seq(ProgramStructureGrader(ProgramStructureRequirement.UsesLoop, "sort-loop", content("test/loop"))),
        Some(content("exercise/sort")), Seq(KnownDependencies.fetchText)),
      MailboxInteraction(ElementId("mailbox"), inbox, special, allowCompose = true, imageDirectory = Some(special)),
      MailPreview(ElementId("mail-preview"), inbox.head, special, imageDirectory = Some(special)),
      MailSortingSolution(ElementId("mail-sorting-solution"), ElementId("mailbox")),
      CreateQrCodeInteraction(ElementId("qr"), QrCodeRequirements(minBytes = 2, maxBytes = Some(200), requiredMask = Some(3)), QrCode.fromText(special).encoded),
      TextInteraction(ElementId("text-1")),
      TextInteraction(ElementId("text-feedback"), llm = Some(TextInteraction.LlmHelp(content("text/task"), Some(content("text/solution")),
        Some(TextInteraction.ContentForLlmInteraction(content("text/hint"), Map.empty)), List(TextInteraction.ContentForLlmInteraction(content("text/criterion"), Map.empty))))),
      LabeledCheckboxInteraction(ElementId("checkbox-1"), content("label/checkbox")),
      NumberInteraction(ElementId("number-1"), NumberMode.Decimal, Some(TextInteraction.TextCheck(List(AcceptedAnswer.Number(4, 1,
        Some(NumberUnit.Custom("Äpfel")), NumberBound.AtLeast)), Some(content("number/explanation")))), Some(content("label/number")), List(content("number/hint"))),
      SketchDownload(ElementId("download-1"), content("label/download"), "sketch", SketchDownload.Source.Reference(special, ElementId("reorder-1"))),
      SketchDownload(ElementId("download-own"), content("label/download"), "own", SketchDownload.Source.OwnProgram(ElementId("java-stage"))),
      ContentDisplay(ElementId("display-1"), WorkbookContent(content("instruction/body"))),
      CollapsibleInstructionElement(ElementId("collapsible-1"), content("hint/title"), content("hint/body"), initiallyCollapsed = false),
      WorkbookSubmissionElement(ElementId("submission-1")),
      reorder,
      ReorderInteraction.texts(ElementId("reorder-map-1"), List(content("line/one"), content("line/two")), 9),
      AssignmentInteraction.matching(ElementId("matching-1"), Some(content("matching/task")), List(content("left/one"), content("left/two")).map(WorkbookContent.IdBasedContent.apply),
        List(content("right/one"), content("right/two"), content("right/three")).map(WorkbookContent.IdBasedContent.apply), Some(List(2, 0))),
      AssignmentInteraction.matching(ElementId("matching-ungraded"), None, List(WorkbookContent(content("left/one"))), List(WorkbookContent(content("right/one"))), None),
      AssignmentInteraction.likert(ElementId("likert-1"), Some(content("survey/intro")), List(content("survey/one"), content("survey/two")),
        List(content("scale/no"), content("scale/neutral"), content("scale/yes"))),
      AssignmentInteraction.sortingImmediateFeedback(ElementId("sorting-1"), List(WorkbookContent(content("field/one"))), List((WorkbookContent.DerivedContent(WorkbookContent(content("item/one")), ContentView.Drawing(DrawingSource.Fixed(lineGraphic))), 0, content("feedback/wrong"))), content("button/open")),
      AssignmentInteraction.sortingWithReason(ElementId("sorting-reason-1"), List(WorkbookContent(content("field/one"))), List((AssignmentItem(WorkbookContent(content("item/one")), ItemFeedback(Some(content("feedback/wrong")), Some(content("explanation/right"))), Some(content("reason/prompt"))), 0)), immediateFeedback = false, openButtonLabel = content("button/open"))
    )
  }
}
