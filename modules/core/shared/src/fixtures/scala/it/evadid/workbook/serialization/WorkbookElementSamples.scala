package it.evadid.workbook.serialization

import it.evadid.workbook.elements.{ContentView, DrawingSource}

import it.evadid.workbook.interactions.programming.{MaxCommandUsage, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.workbook.elements.display.{ResourceLocation, TwoColumnPanel}

import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.display.{ContentDisplay, CollapsibleInstructionElement, WorkbookSubmissionElement}
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, LabeledNumberInteraction, MessagingInteraction, TextInteraction}
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType
import it.evadid.workbook.interactions.codeTaskToggle.{AdvancedCodeRequirement, CodeTaskToggleInteraction, SketchDownloadInteraction}
import it.evadid.workbook.interactions.gpt.{GptInteractionElement, TextInputWithScaffoldingAndGrading}
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import upickle.default.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import WorkbookContentChoiceInteraction.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.grading.GradingImportance.OPTIONAL_TEST
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.interactions.neuron.*
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.interactions.pixel.*
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingUnitTestGrader, SortingMethod}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleDrawingPolicy
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.text.*
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.core.util.error.SerializedException
import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.plot.{CoordinatePlotInteraction, PlotAxis}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.interactions.compression.{CompressionExperimentInteraction, RunLengthText}
import it.evadid.workbook.interactions.blockchain.{TeachingBlock, TeachingChain}
import it.evadid.workbook.elements.structure.ExerciseGroup

object WorkbookElementSamples {

  import it.evadid.workbook.elements.display.{WorkbookImageElement, LabeledWorkbookElement}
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
  val twoForwards = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 2))
  val turtleConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = twoForwards)

  /** One element of every registered element type (some types twice, in variants), as their codecs and renderers are
    * checked against the registry.
    */
  val elements: List[WorkbookElement] = {
    val reorder = ReorderInteraction.codeLines(
      ElementId("reorder-1"), List("move(10)", "turn(90)"), Python, seed = 7,
      hints = List(content("hint/one")), orderConstraints = List(0 -> 1)
    )
    val image = WorkbookImageElement.LanguageMapBasedWorkbookImageElement(ElementId("image"), content("image/source"),
      ResourceLocation.WorkbookResources, Some(content("image/description")),
      Some(CopyrightInfo.fromAi))
    val input = TextInteraction(ElementId("gpt-input"))
    val section = WorkbookSection(ElementId("section"), WorkbookSection.WorkbookSectionMetadata(content("section/title")), List(input))
    val workbook = Workbook(ElementId("workbook"), Workbook.WorkbookMetadata(Set.empty, Set.empty, content("workbook/title"), LanguageConfig(List(AppLanguage.English))), List(section))
    val special = " Quotes: \"hello\"; backslash: \\; newline:\nGrüße )({} "
    val inbox = Seq(Mail("mail", "sender@example.test", special, special, special, Some(special), "2026-10-08", expectedFolder = Some(MailFolder.ARCHIVE)))
    List(
      CompressionExperimentInteraction(ElementId("compression"), content("compression/title"),
        RunLengthText(special)),
      SqlCommandExercise(ElementId("sql"), SqlDatabaseConfig("school_exercises"), s"SELECT '$special';"),
      CoordinatePlotInteraction(ElementId("plot"), content("plot/title"),
        content("plot/x"), content("plot/y"), PlotAxis(0, 3, 0.5), PlotAxis(0, 30, 10)),
      WorkbookContentChoiceInteraction(ElementId("choice"), ChoiceConfig(content("choice/prompt"), Some(true), FeedbackRunningBehavior.RUN_ALWAYS), Seq("choice/a", "choice/b").map(key => ChoiceOptionWorkbookContent(WorkbookContent(content(key)), None))),
      ThresholdNeuronInteraction(ElementId("neuron"), List(content("neuron/input")),
        List(NeuronExample(content("neuron/row"), List(1), true)), NeuronParameters(List(1), 1)),
      AnswerTableInteraction(ElementId("table"), content("table/title"), List(content("table/row")),
        List(content("table/a"), content("table/b")), List(List(
          FixedTableCell(content("table/given")), EditableTableCell(Some(List("0", "1")), List("0", "1"))))),
      BinaryPixelInteraction(ElementId("pixels"), content("pixels/title"), BinaryPixelImage.blank(1, 2),
        Some(BinaryPixelImage.fromRows(List("01"))),
        List(PixelThresholdProbe(content("pixels/probe"), List(PixelPosition(0, 1)), 1)),
        List(PixelPreset(content("pixels/preset"), BinaryPixelImage.fromRows(List("10"))))),
      SquareMiddleHashInteraction(ElementId("hash"), content("hash/title"), FindHashPreimage("22"), SquareMiddleHashAnswer("65")),
      Sha256Interaction(ElementId("sha256"), content("hash/sha256"), FindSha256Prefix(2), Sha256Answer("286")),
      EvacuationSimulationInteraction(ElementId("evacuation-simulation")),
      EvacuationConstructFloorInteraction(ElementId("evacuation")),
      EvacuationFlowInteraction(ElementId("evacuation-flow")),
      UnicodeComparisonInteraction(ElementId("unicode"), content("text/unicode"), UnicodeComparisonAnswer("paypal.com", "payраl.com")),
      BlockchainInteraction(ElementId("chain"), content("hash/chain"), TeachingChain(
        List(TeachingBlock("Anna → Lukas: 4 HP")))),
      workbook, section,
      ExerciseContainer(ElementId("container"), content("container/title"), List(input)),
      ExerciseSelection(ElementId("selection"), content("selection/title"), 1, List(
        ExerciseSelection.Choice(content("selection/square"), ProgrammingExercise.recreateTurtleShape(ElementId("selection-square"), ProgrammingState.fromRaw("forward(10)", Python), ShapeTarget.Drawing(lineGraphic))),
        ExerciseSelection.Choice(content("selection/free"), ProgrammingExercise.free(ElementId("selection-free"))))),
      LevelVariants(ElementId("levels"), List(LevelVariants.Variant(WorkbookLevel.Entry, image),
        LevelVariants.Variant(WorkbookLevel.Advanced, ExerciseContainer(ElementId("levels-advanced"), content("container/title"), List(input))))),
      LabeledWorkbookElement(ElementId("labeled"), input, WorkbookLabel(content("label/hint"), HintLabel)),
      TwoColumnPanel(ElementId("columns"), image, input),
      ExerciseGroup(ElementId("group"), List(image, input)),
      image, Slideshow(ElementId("slideshow"), List(image)),
      GptInteractionElement(ElementId("gpt"), input, content("exercise/text"), List(content("hint/text")), List(content("criterion/text"))),
      ProgrammingExercise.exploreProject(ElementId("turtle-explore"), special),
      ProgrammingExercise.freeDrawing(ElementId("turtle-free")),
      ProgrammingExercise.recreateTurtleShape(ElementId("turtle-shape"), ProgrammingState.fromRaw("forward(10)", Python), ShapeTarget.Drawing(lineGraphic), editorConfig = ProgrammingEditorConfig.embroidery.copy(maxCommandUsage = twoForwards).copy(allowedDependencies = Set(KnownDependencies.turtle).toSeq)),
      ProgrammingExercise.free(ElementId("programming"), editorConfig = ProgrammingEditorConfig.embroidery.copy(allowedDependencies = Set(KnownDependencies.turtle, KnownDependencies.fetchText).toSeq), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert True")))),
      FindLineProgrammingExercise(ElementId("find-line"),
        ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)), 0, Seq(SnapLanguage, Java, Python)),
      ProgrammingExercise.java(ElementId("java"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None), editorConfig = ProgrammingEditorConfig.java.copy(allowedDependencies = Set(KnownDependencies.fetchText).toSeq)),
      ProgrammingExerciseStage(ElementId("java-stage"), ProgrammingExercise.java(ElementId("staged"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None)), content("exercise/stage"), Seq(ProgrammingUnitTestGrader.SampleTestId)),
      ProgrammingExercise.sortList(ElementId("sort"), ProgrammingState.fromRaw("def sortiere(liste: list[int]):\n    pass", Python), "sortiere", Seq(3, 1, 2), Seq(Seq(2, 1), Seq()),
        SortingMethod.BubbleSort, Seq(Python), Seq(ProgramStructureGrader(ProgramStructureRequirement.UsesLoop, "sort-loop", content("test/loop"))),
        Some(content("exercise/sort")), Seq(KnownDependencies.fetchText)),
      MailboxInteraction(ElementId("mailbox"), inbox, special, allowCompose = true, imageDirectory = Some(special)),
      CreateQrCodeInteraction(ElementId("qr"), QrCodeRequirements(minBytes = 2, maxBytes = Some(200), requiredMask = Some(3)), QrCode.fromText(special)),
      TextInteraction(ElementId("text-1")),
      TextInputWithScaffoldingAndGrading(ElementId("text-feedback"),
        content("text/task"), Some(content("text/solution")), Some(TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(content("text/hint"), Map.empty)), List(TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(content("text/criterion"), Map.empty))),
      MessagingInteraction(ElementId("messaging-1")),
      LabeledCheckboxInteraction(ElementId("checkbox-1"), content("label/checkbox")),
      LabeledNumberInteraction(ElementId("number-1"), content("label/number"), NumberType.FractionLike, "1.5", BigDecimal("0.125")),
      SketchDownloadInteraction(ElementId("download-1"), content("label/download"), special, special, ElementId("reorder-1")),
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
      CodeTaskToggleInteraction(ElementId("toggle-1"), reorder, content("title/editor"), "print('hello')", List(AdvancedCodeRequirement("print", content("hint/print"))), content("success/message")),
      AssignmentInteraction.sortingImmediateFeedback(ElementId("sorting-1"), List(WorkbookContent(content("field/one"))), List((WorkbookContent.DerivedContent(WorkbookContent(content("item/one")), ContentView.Drawing(DrawingSource.Fixed(lineGraphic))), 0, content("feedback/wrong"))), content("button/open")),
      AssignmentInteraction.sortingWithReason(ElementId("sorting-reason-1"), List(WorkbookContent(content("field/one"))), List((WorkbookContent(content("item/one")), 0, content("feedback/wrong"), content("reason/prompt"))), content("button/open"))
    )
  }
}
