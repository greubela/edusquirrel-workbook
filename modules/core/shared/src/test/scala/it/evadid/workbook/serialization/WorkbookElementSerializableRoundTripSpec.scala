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
import it.evadid.workbook.interactions.matching.{LikertScaleInteraction, MatchingInteraction}
import it.evadid.workbook.interactions.sorting.sortingExercise.{SortingInteraction, SortingItem}
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.{SortingReasonInteraction, SortingReasonItem}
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
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingUnitTestGrader, SortListExercise, SortingMethod}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleDrawingPolicy
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.text.*
import it.evadid.workbook.interactions.sql.{SqlCommandExercise, SqlDatabaseConfig}
import it.evadid.core.util.error.SerializedException
import munit.FunSuite
import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.plot.{CoordinatePlotInteraction, PlotAxis}
import it.evadid.workbook.interactions.evacuation.{EvacuationConstructFloorInteraction, EvacuationFlowInteraction, EvacuationSimulationInteraction}
import it.evadid.workbook.interactions.compression.{CompressionExperimentInteraction, RunLengthText}
import it.evadid.workbook.interactions.blockchain.{TeachingBlock, TeachingChain}
import it.evadid.workbook.elements.structure.ExerciseGroup

class WorkbookElementSerializableRoundTripSpec extends FunSuite {
  private def shapeGrader(exercise: ProgrammingExercise): RecreateShapeGrader =
    exercise.gradingElements.collectFirst {
      case grader: RecreateShapeGrader => grader
    }.get

  import it.evadid.workbook.elements.display.{WorkbookImageElement, LabeledWorkbookElement}
  import LabeledWorkbookElement.{WorkbookLabel, HintLabel}
  import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection, ExerciseContainer, ExerciseSelection}
  import it.evadid.workbook.interactions.slideshow.Slideshow
  import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
  import it.evadid.workbook.interactions.mailbox.*
  import it.evadid.workbook.interactions.qr.*
  import it.evadid.workbook.interactions.qr.QrCode
  import it.evadid.vm.conversion.dependencies.KnownDependencies

  private def content(id: String) = LanguageMapContentId(id)

  private val lineGraphic = TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0")
  private val twoForwards = MaxCommandUsage(occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 2))
  private val turtleConfig = ProgrammingEditorConfig.beginnerTurtle.copy(maxCommandUsage = twoForwards)

  private val elements: List[WorkbookElement] = {
    val reorder = ReorderInteraction.ReorderCodeInteraction(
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
        ExerciseSelection.Choice(content("selection/square"), ProgrammingExercise.recreateTurtleShape(ElementId("selection-square"), ProgrammingState.fromRaw("forward(10)", Python), lineGraphic)),
        ExerciseSelection.Choice(content("selection/free"), ProgrammingExercise.free(ElementId("selection-free"))))),
      LabeledWorkbookElement(ElementId("labeled"), input, WorkbookLabel(content("label/hint"), HintLabel)),
      TwoColumnPanel(ElementId("columns"), image, input),
      ExerciseGroup(ElementId("group"), List(image, input)),
      image, Slideshow(ElementId("slideshow"), List(image)),
      GptInteractionElement(ElementId("gpt"), input, content("exercise/text"), List(content("hint/text")), List(content("criterion/text"))),
      ProgrammingExercise.exploreProject(ElementId("turtle-explore"), special),
      TurtleStitchRecreateShapeInteractionLegacy(ElementId("turtle-legacy")),
      ProgrammingExercise.recreateTurtleShape(ElementId("turtle-shape"), ProgrammingState.fromRaw("forward(10)", Python), lineGraphic, editorConfig = ProgrammingEditorConfig.embroidery.copy(maxCommandUsage = twoForwards).copy(allowedDependencies = Set(KnownDependencies.turtle).toSeq)),
      ProgrammingExercise.free(ElementId("programming"), editorConfig = ProgrammingEditorConfig.embroidery.copy(allowedDependencies = Set(KnownDependencies.turtle, KnownDependencies.fetchText).toSeq), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert True")))),
      FindLineProgrammingExercise(ElementId("find-line"),
        ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)), 0, Seq(SnapLanguage, Java, Python)),
      ProgrammingExercise.java(ElementId("java"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None), editorConfig = ProgrammingEditorConfig.java.copy(allowedDependencies = Set(KnownDependencies.fetchText).toSeq)),
      ProgrammingExerciseStage(ElementId("java-stage"), ProgrammingExercise.java(ElementId("staged"), graders = ProgrammingGraders(List(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert False")), None)), content("exercise/stage"), Seq(ProgrammingUnitTestGrader.SampleTestId)),
      SortListExercise(ElementId("sort"), ProgrammingState.fromRaw("def sortiere(liste: list[int]):\n    pass", Python), "sortiere", Seq(3, 1, 2), Seq(Seq(2, 1), Seq()),
        SortingMethod.BubbleSort, Seq(Python), Seq(ProgramStructureGrader(ProgramStructureRequirement.UsesLoop, "sort-loop", content("test/loop"))),
        Some(content("exercise/sort")), Set(KnownDependencies.fetchText)),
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
      ReorderInteraction.ReorderMapIdInteraction(ElementId("reorder-map-1"), List(content("line/one"), content("line/two")), 9),
      MatchingInteraction(ElementId("matching-1"), Some(content("matching/task")), List(content("left/one"), content("left/two")).map(WorkbookContent.IdBasedContent.apply),
        List(content("right/one"), content("right/two"), content("right/three")).map(WorkbookContent.IdBasedContent.apply), Some(List(2, 0))),
      MatchingInteraction(ElementId("matching-ungraded"), None, List(WorkbookContent(content("left/one"))), List(WorkbookContent(content("right/one"))), None),
      LikertScaleInteraction(ElementId("likert-1"), Some(content("survey/intro")), List(content("survey/one"), content("survey/two")),
        List(content("scale/no"), content("scale/neutral"), content("scale/yes"))),
      CodeTaskToggleInteraction(ElementId("toggle-1"), reorder, content("title/editor"), "print('hello')", List(AdvancedCodeRequirement("print", content("hint/print"))), content("success/message")),
      SortingInteraction(ElementId("sorting-1"), List(WorkbookContent(content("field/one"))), List(SortingItem(WorkbookContent.DerivedContent(WorkbookContent(content("item/one")), ContentView.Drawing(DrawingSource.Fixed(lineGraphic))), 0, content("feedback/wrong"))), content("button/open")),
      SortingReasonInteraction(ElementId("sorting-reason-1"), List(WorkbookContent(content("field/one"))), List(SortingReasonItem(WorkbookContent(content("item/one")), 0, content("feedback/wrong"), content("reason/prompt"))), content("button/open"))
    )
  }

  elements.foreach { element =>
    for ((format, encode, decode) <- List(
      ("JSON", (e: WorkbookElement) => WorkbookElementFactory.serializerRefBasedJson.serialize(e), (s: String) => read[WorkbookElementSerializable](s)),
      ("constructor", (e: WorkbookElement) => e.toStringConstructorLike, WorkbookElementSerializable.fromStringConstructorLike)
    )) {
      test(s"${element.getClass.getSimpleName} round-trips through $format") {
        // The single-element text formats embed the elements a workbook references.
        val original = element.associatedFactory.toSelfContainedElementUnsafe(element)
        val restored = decode(encode(element))
        assertEquals(restored.elementId, element.elementId)
        assertEquals(restored.allConstructorFields, original.allConstructorFields)
        assert(!original.allConstructorFields.contains("elementId"), "the ID is not repeated among the fields")
        val references = element match {
          case gpt: GptInteractionElement => List(gpt.underlyingTextInteraction)
          case _ => Nil
        }
        val dependencies = (element.allChildrenFullSubtree ++ references).map(_.toSerialized)
        val roundTripped = WorkbookElementFactory.parseAll(restored +: dependencies).head
        assertEquals(roundTripped, element)
      }
    }
  }

  private def assertStateRoundTrip[F <: InteractionFormat](element: WorkbookInteractionElement[F]): Unit = {
    val serializer = InteractionFormat.codecsFor(element.interactionFormat).stateSerializer
    assertEquals(serializer.deserialize(serializer.serialize(element.defaultValue)), element.defaultValue)
  }

  elements.collect { case element: WorkbookInteractionElement[? <: InteractionFormat] => element }.foreach { element =>
    test(s"${element.getClass.getSimpleName} interaction state round-trips") {
      assertStateRoundTrip(element)
    }
  }

  test("old number elements without diff retain the default step") {
    val element = LabeledNumberInteraction(ElementId("number"), content("number/label"), NumberType.IntegerLike)
    val serialized = element.toSerialized
    assertEquals(WorkbookElementFactory.parse(serialized.copy(allConstructorFields = serialized.allConstructorFields - "diff")), element)
  }

  test("turtle definitions default to stroke grading without changing their saved source") {
    val source = ProgrammingState.fromRaw(" \r\nforward(10)\n\t ", Python)
    val original = ProgrammingExercise.recreateTurtleShape(ElementId("turtle-default-policy"), source, lineGraphic, editorConfig = turtleConfig)
    val serialized = original.toSerialized
    val legacy = serialized.copy(allConstructorFields = serialized.allConstructorFields - "comparisonPolicy")
    assert(!legacy.allConstructorFields.contains("comparisonPolicy"))
    val restored = WorkbookElementFactory.parse(legacy).asInstanceOf[ProgrammingExercise]
    assertEquals(shapeGrader(restored).comparisonPolicy, TurtleDrawingPolicy.Strokes)
    assertEquals(restored.elementId, original.elementId)
    assertEquals(restored.initProgram, original.initProgram)
    assertEquals(shapeGrader(restored).desiredResult, shapeGrader(original).desiredResult)
    assertEquals(restored.editorConfig.maxCommandUsage, original.editorConfig.maxCommandUsage)
    assertEquals(restored.interactionFormat.stateSerializer.serialize(source), original.interactionFormat.stateSerializer.serialize(source))
  }

  test("turtle comparison policies are saved by their persisted names") {
    assertEquals(TurtleDrawingPolicy.values.toList.map(write(_)), List("\"Segments\"", "\"Strokes\"", "\"Coverage\""))
    TurtleDrawingPolicy.values.foreach(policy => assertEquals(read[TurtleDrawingPolicy](write(policy)), policy))
  }

  test("turtle comparison policies roundtrip through both definition formats without rewriting drafts") {
    val sources: List[ProgrammingState] = List(
      ProgrammingState.fromRaw(" \r\ndef draw(\n\t ", Python),
      ProgrammingState.fromRaw(" \r\npublic class Drawing {\n  static void draw(\t ", Java),
      ProgrammingState.fromRaw("<project name=\"Grüße\">\r\n  <notes> \\ </notes>\n</project>\t ", SnapLanguage))
    for {
      policy <- TurtleDrawingPolicy.values
      source <- sources
    } do {
      val original = ProgrammingExercise.recreateTurtleShape(ElementId(s"turtle-policy-$policy"), source, lineGraphic, comparisonPolicy = policy, editorConfig = turtleConfig)
      val explicit = original.toSerialized
      val restoredDefinitions = List(
        WorkbookElementFactory.parse(explicit),
        WorkbookElementFactory.serializerRefBasedJson.deserialize(WorkbookElementFactory.serializerRefBasedJson.serialize(original)),
        WorkbookElementFactory.serializerConstructorLike.deserialize(original.toStringConstructorLike))
      restoredDefinitions.foreach { element =>
        val restored = element.asInstanceOf[ProgrammingExercise]
        assertEquals(restored, original)
        assertEquals(restored.elementId, original.elementId)
        assertEquals(shapeGrader(restored).comparisonPolicy, policy)
        assertEquals(restored.initProgram, original.initProgram)
        assertEquals(restored.defaultValue, source.updateDependencies(_ ++ original.defaultValue.availableDependencies), "the draft gains only the dependencies")
        val saved = original.interactionFormat.stateSerializer.serialize(source)
        assertEquals(restored.interactionFormat.stateSerializer.serialize(source), saved)
        assertEquals(restored.interactionFormat.stateSerializer.deserialize(saved), source)
        assertEquals(InteractionFormat.referenceOf(restored.interactionFormat, restored.interactionFormat.stateSerializer.deserialize(saved)),
          InteractionFormat.referenceOf(original.interactionFormat, source))
      }
    }
  }

  test("turtle tasks preserve optional programming unit tests in both definition formats") {
    val source = ProgrammingState.fromRaw(
      """public class Drawing {
        |    static void linie(double length) { Turtle.forward(length); }
        |    public static void main(String[] args) { linie(10); }
        |}""".stripMargin, Java)
    val stock = ProgrammingExercise.recreateTurtleShape(ElementId("turtle-suite"), source, lineGraphic)
    val grader = ProgrammingUnitTestGrader("draw-line", """assert run_function("linie", [10])["commands"] == [["forward", 10]]""",
      importance = OPTIONAL_TEST, publicDescription = Some(content("turtle/draw-line")),
      publishProgramObservation = true, publishInvocationArguments = true, publishCommandComparison = true,
      sharedProgram = true)
    val withSuite = stock.copy(graders = stock.graders.copy(availableGraders = stock.graders.availableGraders :+ grader))

    assert(!stock.toSerialized.allConstructorFields.contains("testSuite"))
    assertEquals(withSuite.graders.availableGraders, stock.graders.availableGraders :+ grader)
    List(stock, withSuite).foreach { exercise =>
      val json = WorkbookElementFactory.serializerRefBasedJson
      val restored = List(
        json.deserialize(json.serialize(exercise)),
        WorkbookElementFactory.serializerConstructorLike.deserialize(exercise.toStringConstructorLike))
      restored.foreach { definition =>
        val turtle = definition.asInstanceOf[ProgrammingExercise]
        assertEquals(turtle, exercise)
        assertEquals(turtle.gradingElements, exercise.gradingElements)
      }
    }
  }

  test("invalid turtle definition comparison policies do not fall back to stroke grading") {
    val original = ProgrammingExercise.recreateTurtleShape(ElementId("turtle-invalid-policy"), ProgrammingState.fromRaw("forward(10)", Python), lineGraphic)
    List[ujson.Value](ujson.Str("Other"), ujson.Null, ujson.Num(1), ujson.Bool(true), ujson.Obj()).foreach { policy =>
      val group = upickle.default.writeJs(original.graders)
      val checks = group("availableGraders").arr.toVector
      val invalidShape = ujson.Obj.from(checks.head.obj.toMap.updated("comparisonPolicy", policy))
      val fields = ujson.Obj.from(group.obj.toMap.updated("availableGraders", ujson.Arr.from(invalidShape +: checks.tail)))
      val invalid = original.toSerialized.withMapAdded(Map("graders" -> fields))
      val error = intercept[SerializedException](WorkbookElementFactory.parse(invalid))
      assert(error.msg.contains("turtle-invalid-policy"))
      assert(error.msg.contains("graders"))
      assert(error.msg.contains("because:"))
      assert(error.cause.nonEmpty)
    }
  }

  test("old image elements without description or copyright retain absent metadata") {
    val image = WorkbookImageElement(ElementId("old-image"), content("image/source"), ResourceLocation.WorkbookResources)
    val serialized = image.toSerialized
    assertEquals(WorkbookElementFactory.parse(serialized.copy(allConstructorFields = serialized.allConstructorFields -- List("description", "copyright"))), image)
  }

  test("constructor format preserves element ids without unquoting or trimming") {
    for (id <- List("", " id ", "\"quoted\"", "line\nwith\ttabs", "Grüße )({} \\")) {
      val element = TextInteraction(ElementId(id))
      assertEquals(WorkbookElementFactory.serializerConstructorLike.deserialize(element.toStringConstructorLike), element)
      assertEquals(WorkbookElementFactory.serializerRefBasedJson.deserialize(WorkbookElementFactory.serializerRefBasedJson.serialize(element)), element)
    }
  }

  test("every registered type has its own factory and a round-trip fixture") {
    // A factory registered under two names would lose one of them here.
    assertEquals(elements.map(WorkbookElementFactory.persistedTypeOf).toSet, WorkbookElementFactory.registeredElementTypes)
    assert(elements.forall(element => element.toSerialized.elementType == WorkbookElementFactory.persistedTypeOf(element)))
  }

  test("parsing fails when references form a cycle") {
    val cyclicElements = List("first", "second").map { id =>
      WorkbookElementSerializable(ElementId(id), "CodeTaskToggleInteraction", Map())
        .withElementAddedAs("reorder", it.evadid.workbook.serialization.WorkbookElementReference(ElementId(if (id == "first") "second" else "first"), Some("ReorderCodeInteraction")))
    }

    val error = intercept[SerializedException](WorkbookElementFactory.parseAll(cyclicElements))
    assert(error.getMessage.contains("cyclic dependency"))
  }
}
