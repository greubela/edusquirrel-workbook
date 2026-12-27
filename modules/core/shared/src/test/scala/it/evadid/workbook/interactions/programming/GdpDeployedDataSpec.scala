package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.session.user.UserConfig
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, StateReference}
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.workbook.abstractions.{ExecutionContextInformation, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{
  AnnotationFormat, AnnotationRecord, AnnotationRequest, AnnotationRun, AnnotationState, AnnotationStatus,
  WorkbookInteractionAnnotator
}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.programming.ProgramTraceAnnotator
import it.evadid.workbook.support.{OfflineController, TestExecutionContext}
import it.evadid.workbook.sync.{UpdateImportance}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.*
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.workbook.serialization.WorkbookElementReference
import java.time.Instant
import scala.concurrent.{ExecutionContext, Promise}

/** Data written by the version deployed for the GdP course ([[GdpDeployedData]]), in `src/test/resources/gdp-deployed`:
  * that version's persisted-history and persisted-record references (`persisted-histories`, `persisted-records`), and
  * samples it wrote (`samples`): a history per programming format with Java, Python, Snap and block answers, each graded,
  * hinted and run, the references it derived for the answers (`answers.json`), and a session file of the Monks workbook,
  * the course it served.
  * Everything but the formats in `discarded` is read, programs from their plain text, feedback finds its converted answer, and
  * what is written again is the current format.
  */
class GdpDeployedDataSpec extends FunSuite {
  private val programFormats = Seq("ProgrammingExerciseFormat", "ProgrammingExerciseWithLlmScaffoldingAndGrading", "SortListExerciseFormat",
    "TurtleRecreateShapeInteractionFormat")
  private val references = Seq("AnswerTableInteractionFormat", "BinaryPixelInteractionFormat", "BlockchainInteractionFormat",
    "ChoiceInteractionFormat", "CodeTaskToggleInteractionFormat", "CompressionExperimentInteractionFormat", "CoordinatePlotInteractionFormat",
    "LabeledCheckboxInteractionFormat",
    "LikertScaleInteractionFormat", "MailboxFormat", "MatchingInteractionFormat", "MessagingInteractionFormat", "ProgrammingExerciseFormat",
    "ProgrammingExerciseWithLlmScaffoldingAndGrading", "QrCodeInteractionFormat", "ReorderMapIdInteractionFormat",
    "Sha256InteractionFormat", "SlideshowFormat", "SortListExerciseFormat", "SortingReasonInteractionFormat", "SquareMiddleHashInteractionFormat",
    "TextInputWithLlmGradingAndScaffoldingFormat", "TextInteractionFormat", "ThresholdNeuronInteractionFormat", "TurtleProjectFormat",
    "TurtleRecreateShapeInteractionFormat", "UnicodeComparisonInteractionFormat")
  /** Evacuation floors are evacuationGrid scenarios now; their deployed tile grids are not among the data kept (persisted-data policy).
    * Code reorder answers saved their line type as `"CODELINES(<language>)"`, which is now an object; they are migrated
    * by hand, not read.
    */
  private val discarded = Seq("EvacuationConstructFloorInteractionFormat", "EvacuationExperimentFormat", "ReorderCodeInteractionFormat")
  /** Each deployed history by name: its JSON and what it reads as, read once for the suite. */
  private lazy val histories: Seq[(String, String, InteractionHistoryJson)] =
    (references.map(name => s"persisted-histories/$name") ++ programFormats.map(name => s"samples/$name")).map { name =>
      val json = GdpDeployedFixtures.read(s"$name.json")
      (name, json, InteractionHistoryJson.deserialize(json))
    }

  /** The samples' answers in the order the deployed version wrote them, with the reference and fingerprint it derived. */
  private case class Answer(name: String, reference: StateReference, fingerprint: String)

  private val answers: Seq[Answer] = ujson.read(GdpDeployedFixtures.read("samples/answers.json")).arr.toSeq.map(entry =>
    Answer(entry("name").str, upickle.default.read[StateReference](entry("reference")), entry("fingerprint").str))
  private val turtle = Set(KnownDependencies.turtle, KnownDependencies.system)

  private def eventsOf(json: String): Seq[ujson.Value] = ujson.read(json)("historyJson")("events")("values").arr.toSeq

  // The programming formats' answers are programming states.
  private type Program = InteractionFormat.ProgrammingExerciseFormat.type

  /** A sample history of `format` and the deployed JSON of each of its answers, by the sample's name; read once. */
  private def sample(format: String): (InteractionHistory[Program], Map[String, (AnswerChangedEvent[Program], ujson.Value)]) = samples(format)

  private lazy val samples = programFormats.map(format => format -> readSample(format)).toMap

  private def readSample(format: String): (InteractionHistory[Program], Map[String, (AnswerChangedEvent[Program], ujson.Value)]) = {
    val (_, json, read) = histories.find(_._1 == s"samples/$format").get
    val history = read.toTyped.asInstanceOf[InteractionHistory[Program]]
    val saved = eventsOf(json).map(event => event("eventId").str -> event).toMap
    history -> answers.zipWithIndex.map { (answer, index) =>
      val id = f"10000000-0000-4000-8000-${100 * (index + 1)}%012d"
      answer.name -> (history.answerEvents.collectFirst { case event: AnswerChangedEvent[Program] if event.eventId.value == id => event }
        .getOrElse(fail(s"$format has no answer ${answer.name}")),
        saved(id)("newState"))
    }.toMap
  }

  test("deployed evacuation floors and code reorder answers are unreadable answers, so that storage leaves them out") {
    discarded.foreach { name =>
      val read = InteractionHistoryJson.deserialize(GdpDeployedFixtures.read(s"persisted-histories/$name.json"))
      assert(read.toTyped.answerEvents.isEmpty && read.unreadableEvents.nonEmpty, name)
    }
  }

  test("every deployed history is read with all its events, and written again in the current format") {
    histories.foreach { (name, json, read) =>
      val history = read.toTyped
      assertEquals(history.size, eventsOf(json).size, s"$name lost events")
      // Each event also reads alone, as the server reads its rows.
      eventsOf(json).foreach(event => assert(history.events.values.contains(
        InteractionFormat.codecsFor(read.format).eventSerializer.deserialize(event.render())), s"$name: ${event.render().take(200)}"))
      val written = InteractionHistoryJson.fromHistory(read.format, history).serialized
      assert(!written.contains("usesDependencies"), s"$name is written in the current format")
      val again = InteractionHistoryJson.deserialize(written)
      assertEquals(again.toTyped.events.values: Set[?], history.events.values: Set[?], name)
      assertEquals(InteractionHistoryJson.fromHistory(again.format, again.toTyped).serialized, written, name)
    }
  }

  test("deployed feedback and runs find the answer converted from what they refer to") {
    histories.foreach { (name, _, read) =>
      val history = read.toTyped
      val answered = history.answerEvents.map(history.stateOf)
      history.events.values.foreach(event => assert(answered(history.stateOf(event)), s"$name: $event refers to no answer"))
    }
    programFormats.foreach { format =>
      val (history, saved) = sample(format)
      saved.foreach { case (name, (event, _)) =>
        val reference = history.stateOf(event)
        assert(history.gradingRecords.contains(reference) == history.gradingEvents.nonEmpty, s"$format $name: grading")
        assert(history.scaffoldingRecords.contains(reference) == history.scaffoldingEvents.nonEmpty, s"$format $name: hint")
        history.annotationForState(AnnotationFormat.PyodideTraceFormat, event.newState) match {
          case Some(AnnotationState.Generated(status, trace, _)) =>
            // That version did not record the main method; its run started at the program's start.
            assertEquals(trace.main, ProgramAnalysis.startMain(event.newState), s"$format $name: main")
            // A block program's tree converts to Java as well.
            assertEquals(trace.main.isDefined, name.startsWith("java") || name.startsWith("blocks"),
              s"$format $name: a Java program has a main method")
            assert(trace.log.entries.nonEmpty, s"$format $name: run log")
            assert(status == AnnotationStatus.Completed || status.isInstanceOf[AnnotationStatus.Failed], status.toString)
          case other => fail(s"$format $name: run $other")
        }
      }
      // The latest answer's feedback is confirmed with it.
      assert(history.latestAnswerEvents.exists(_.isInstanceOf[FeedbackEvent[?]]), format)
    }
  }

  test("a deployed answer keeps the reference the deployed version derived for it") {
    programFormats.foreach { format =>
      val (history, saved) = sample(format)
      answers.foreach { answer =>
        val (event, json) = saved(answer.name)
        assertEquals(GdpDeployedProgram.fingerprint(json), Some(answer.fingerprint), s"${answer.name} fingerprint")
        // The answer is held unconverted, under the reference that version derived ([[PseudoProgrammingState.hash]]).
        assertEquals(InteractionFormat.referenceOf(InteractionFormat.ProgrammingExerciseFormat, event.newState), answer.reference,
          s"$format ${answer.name}")
        assertEquals(event.gdpDeployedReference, None, s"$format ${answer.name}")
        val feedback = history.events.values.collect { case feedback: FeedbackEvent[Program] if feedback.state == answer.reference => feedback }
        assert(feedback.nonEmpty && feedback.forall(history.stateOf(_) == history.stateOf(event)), s"$format ${answer.name} feedback")
      }
    }
    // Answers written by the current version have none.
    val codec = InteractionFormat.codecsFor(InteractionFormat.ProgrammingExerciseFormat).eventSerializer
    val current = AnswerChangedEvent[Program](ProgrammingState.fromRaw("forward(1)", Python, turtle), Instant.EPOCH,
      UpdateImportance.MAJOR)
    assertEquals(codec.deserialize(codec.serialize(current)), current)
  }

  test("a deployed run of a program with a main method answers a plain Run and a Run of that main without running again") {
    val (history, saved) = sample("ProgrammingExerciseFormat")
    val java = saved("java")._1.newState
    val main = ProgramAnalysis.startMain(java).getOrElse(fail("the deployed Java answer has a main method"))
    val runs = State(0)
    val annotator = new WorkbookInteractionAnnotator[ProgrammingState, ProgramRunRecord] {
      val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = AnnotationFormat.PyodideTraceFormat

      def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
          partial: ProgramRunRecord => Unit): AnnotationRun[ProgramRunRecord] = {
        runs.update(_ + 1)
        AnnotationRun(Promise[ProgramRunRecord]().future, () => ())
      }
    }
    val interaction: WorkbookInteractionElement[Program] = new WorkbookInteractionElement[Program] {
      override val elementId = ElementId("program")
      override val defaultValue = java
      override lazy val childrenOfThisElement = List.empty[WorkbookElement]
      override val associatedFactory = TextInteraction.factory
      override val annotationElements = List(annotator)
    }
    val controller = OfflineController.of(TestExecutionContext(), interaction)
    controller.updateHistory(interaction)(_ => history)
    controller.setStateFromUserInteraction(interaction, java, UpdateImportance.MAJOR, _root_.java.time.Instant.now())
    val feedback = controller.feedback(interaction)

    given ExecutionContext = ExecutionContext.global

    feedback.getOrCalculateAnnotation(AnnotationFormat.PyodideTraceFormat).zip(
      feedback.getOrCalculateAnnotation(AnnotationFormat.PyodideTraceFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main)))))).map { (plain, chosen) =>
      assertEquals(runs.now(), 0, "the deployed run is reused")
      assertEquals(plain.value.main, Some(main))
      assert(plain.value.log.entries.nonEmpty, "the deployed run's log")
      assertEquals(chosen, plain)
    }
  }

  test("a deployed completed run supersedes a stopped run of the main it started at, not one of another main") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    val (history, saved) = sample("ProgrammingExerciseFormat")
    val event = saved("java")._1
    assertEquals(history.completedAnnotation(AnnotationFormat.PyodideTraceFormat, event.newState).map(_.status), Some(AnnotationStatus.Completed))
    val time = history.events.values.map(_.timestamp).max.plusSeconds(1)

    def stopped(main: Option[StructurePath]) = AnnotationRecord(history.stateOf(event), AnnotationFormat.PyodideTraceFormat,
      AnnotationStatus.Stopped, ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.Startup(main))), time)

    // That version did not record the main method; its run started at the program's start.
    val started = stopped(ProgramAnalysis.startMain(event.newState))
    val other = stopped(Some(StructurePath(Vector(StructureDefinition(StructureType.Class, "Other"),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))))
    val records = history.addAnnotation(started).addAnnotation(other).cleanedHistory().annotationEvents.collect {
      case generated: AnnotationGeneratedEvent[Program] => generated.record
    }
    assert(!records.contains(started) && records.contains(other), "the deployed main's stop goes, another main's stays")
  }

  // That version saved a slideshow's navigation in its answer, a set of events in the order it kept them; each
  // navigation wrote a new answer. Each reads as the slide it showed, and its feedback, which names it by the key of its
  // JSON as written, still finds it.
  test("deployed slideshow answers read as the slide they showed, and their feedback finds them") {
    import it.evadid.workbook.interactions.slideshow.SlideshowState
    val format = InteractionFormat.SlideshowFormat
    val panels = (1 to 3).map(index => s"ElementRef(ExerciseGroup/panel-$index)")

    def event(from: Int, to: Int, second: Int) =
      ujson.Obj("oldPanel" -> panels(from), "newPanel" -> panels(to), "proceededAt" -> s"2026-11-28T12:00:0${second}.000000000Z")

    // Written in the order that version kept them: not in time order.
    val written = Seq(ujson.Arr(), ujson.Arr(event(0, 0, 1)), ujson.Arr(event(0, 1, 2), event(0, 0, 1)), ujson.Arr(event(1, 2, 3), event(0, 0, 1), event(0, 1, 2)))
      .map(events => ujson.Obj("allPanels" -> ujson.Arr.from(panels.map(ujson.Str(_))), "events" -> events))
    val keys = written.map(ContentIdentity.key)
    val graded = keys(2)
    val history = ujson.Obj("format" -> format.persistedName, "historyJson" -> ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr.from(
      written.zipWithIndex.map((answer, index) => ujson.Obj("$type" -> "AnswerChangedEvent", "newState" -> answer,
        "timestamp" -> s"2026-11-28T12:00:1${index}.000000000Z", "updateImportance" -> (if index == 0 then "DEFAULT" else "MAJOR"),
        "eventId" -> s"00000000-0000-4000-8000-00000000000$index")) :+
        ujson.Obj("$type" -> "GradingCompletedEvent", "record" -> ujson.Obj("grader" -> "GraderReference(sha256:any)",
          "state" -> s"StateReference($graded)", "gradingStatus" -> "PartiallyCorrect", "feedbackInformation" -> ujson.Null,
          "additionalData" -> ujson.Null, "gradingTime" -> "2026-11-28T12:00:20.000000000Z"), "eventId" -> "00000000-0000-4000-8000-000000000009")))))
    val read = InteractionHistoryJson.deserialize(history.render()).typedAs(format)
    val shown = read.answerEvents.toSeq.sortBy(_.timestamp).map(_.newState.shownPanel.referencedId)
    assertEquals(shown, Seq("panel-1", "panel-1", "panel-2", "panel-3").map(ElementId(_)))
    val second = read.answerEvents.toSeq.sortBy(_.timestamp).apply(2)
    assertEquals(read.stateOf(read.gradingEvents.head), read.stateOf(second))
    // Written again in the current format, the answers keep the references their feedback uses.
    val again = InteractionHistoryJson.deserialize(InteractionHistoryJson.fromHistory(format, read).serialized).typedAs(format)
    assertEquals(again, read)
    assert(again.answerEvents.forall(_.newState.isInstanceOf[SlideshowState]))
  }

  // The source text is kept; the current construction from it decides the structure (owners, main method). Libraries
  // current programs no longer have (`IeeeDivide`, which `java-unfinished` names) are left out.
  test("deployed Java and Python answers keep their program text, read again with their libraries") {
    val (_, saved) = sample("TurtleRecreateShapeInteractionFormat")
    answers.filter(answer => answer.fingerprint.startsWith("java:") || answer.fingerprint.startsWith("python:")).foreach { answer =>
      val (event, json) = saved(answer.name)
      val language = if answer.fingerprint.startsWith("java:") then Java else Python
      val text = answer.fingerprint.dropWhile(_ != ':').drop(1)
      val dependencies = upickle.default.read[Set[BeDependency]](ujson.Arr.from(json("value")("usesDependencies").arr.filterNot(_.str == "IeeeDivide")))
      val state = ProgrammingState.readable(event.newState).asInstanceOf[ProgrammingStateTextBased]
      assertEquals(state, ProgrammingState.fromRaw(text, language, dependencies), answer.name)
      // A Turtle class saved among the classes is the library.
      if answer.name != "java-library-class" then assertEquals(state.moduleTexts, Vector(text), answer.name)
    }
    val java = saved("java")._1.newState
    assertEquals(drawing(java).size, 8)
    val library = ProgrammingState.readable(saved("java-library-class")._1.newState).asInstanceOf[ProgrammingStateTextBased]
    assertEquals(library.moduleTexts.head.trim, "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}")
    assert(library.availableDependencies.contains(KnownDependencies.turtle))
    assertEquals(ProgrammingState.readable(saved("java-unfinished")._1.newState).availableDependencies, turtle + KnownDependencies.squareRoot)
  }

  test("deployed Snap answers keep their project, and their type headers become their meta information") {
    val (_, saved) = sample("TurtleRecreateShapeInteractionFormat")
    val snap = ProgrammingState.readable(saved("snap")._1.newState).asInstanceOf[ProgrammingStateSnapStructured]

    def name(text: String) = BeEntityName.fromCodeString(text)

    assertEquals(snap.metaInformation, SnapStateMetaInformation(turtle,
      Map("laenge" -> VariableConfig(name("laenge"), BeDataType.Numeric, VariablePosition.Program),
        "zaehler" -> VariableConfig(name("zaehler"), BeDataType.Numeric, VariablePosition.Program),
        "faktor" -> VariableConfig(name("faktor"), BeDataType.Numeric, VariablePosition.Program),
        "fertig" -> VariableConfig(name("fertig"), BeDataType.Boolean, VariablePosition.Program)),
      Map("quadrat" -> FunctionConfig(Map("distanz" -> BeDataType.Int), None))))
    assert(!snap.projectXml.contains("<variables>laenge") && !snap.projectXml.contains("<header>def "), "the deployed headers are replaced")
    assertEquals(snap, ProgrammingStateSnapStructured.fromRaw(snap.projectXml, turtle), "its project XML is its text")

    // Apart from the type headers, the project is the deployed one.
    def withoutHeaders(xml: String) = xml.replaceAll("(?s)<headers>.*?</headers>|<headers/>|<header>.*?</header>|<header/>", "")

    Seq("snap", "snap-empty").foreach(name => assertEquals(withoutHeaders(ProgrammingState.readable(saved(name)._1.newState).asInstanceOf[ProgrammingStateSnapStructured].projectXml),
      withoutHeaders(answers.find(_.name == name).get.fingerprint.stripPrefix("snap:")), name))
    assertEquals(drawing(snap), drawing(ProgrammingState.fromRaw("def quadrat(distanz: int):\n    for i in range(4):\n        forward(distanz)\n" +
      "        right(90)\n\nquadrat(50)\n", Python, turtle)))
    val empty = saved("snap-empty")._1.newState
    assertEquals(empty.availableDependencies, turtle)
    assertEquals(drawing(empty), Nil)
  }

  test("deployed block programs convert to Java, keeping their libraries and what they draw") {
    val (_, saved) = sample("TurtleRecreateShapeInteractionFormat")
    val blocks = ProgrammingState.readable(saved("blocks")._1.newState)
    assertEquals((blocks.associatedLanguage, blocks.availableDependencies), (Java, turtle))
    assertEquals(drawing(blocks), drawing(ProgrammingState.fromRaw("def stufe(hoehe: int):\n    forward(hoehe)\n    right(90)\n    forward(20)\n" +
      "    left(90)\n\nanzahl = 3\nfor i in range(anzahl):\n    stufe(30)\nprint(\"fertig\")\n", Python, turtle)))
    assertEquals(drawing(saved("blocks-class")._1.newState), drawing(saved("java")._1.newState))
  }

  test("deployed user configuration and session files are read") {
    val config = upickle.default.read[UserConfig](GdpDeployedFixtures.read("persisted-records/UserConfig.json"))
    assertEquals(upickle.default.read[UserConfig](upickle.default.write(config)), config)
    // A deployed session holds the deployed definition of its workbook, whose elements that version tagged as
    // `elementType`; it is not read: the session continues in the current definition of its workbook (for Monks the
    // client's GdpDeployedSessionSpec, which also checks its histories' events), and only there.
    val reference = GdpDeployedFixtures.read("persisted-records/SessionData.json")
    intercept[Exception](upickle.default.read[SessionData](reference))
    val current = AllWorkbookInfo(Workbook(ElementId("snapshot-workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("snapshot/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq.empty), WorkbookConfig(None), Map.empty)
    assertEquals(GdpDeployedData.session(reference, id => Option.when(id == ElementId("snapshot-workbook"))(current)).map(_.knownUsageData.size), Some(1))
    val monks = GdpDeployedFixtures.read("samples/SessionData-MonksWorkbook.json")
    intercept[Exception](upickle.default.read[SessionData](monks))
    assertEquals(GdpDeployedData.session(monks, _ => None), None)
    assertEquals(GdpDeployedData.session(reference, _ => None), None)
  }

  // That version wrote a message's author as its JSON text inside a string; its references hold no messages.
  test("deployed chats and LLM feedback transcripts keep their authors, written again as objects") {
    import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
    import it.evadid.workbook.interactions.basic.MessagingInteraction.MessengerModelScaffolding
    val messages = ujson.Arr(ujson.Obj("text" -> "Hint",
      "author" -> """{"name":"AI Agent","personId":"turtle-stitch-helper","role":"AGENT","abbreviation":"AI"}""",
      "timestamp" -> "2026-11-28T12:00:00.123456793Z"))
    val transcript = MessengerModel(List(Message("Hint", MessengerModel.pAgent, Instant.parse("2026-11-28T12:00:00.123456793Z"))))

    def deployed(format: String)(edit: ujson.Value => Unit): String = {
      val json = ujson.read(GdpDeployedFixtures.read(s"persisted-histories/$format.json"))
      json("historyJson")("events")("values").arr.foreach(edit)
      json.render()
    }

    def writtenAgain(json: String): String = {
      val read = InteractionHistoryJson.deserialize(json)
      val written = InteractionHistoryJson.fromHistory(read.format, read.toTyped).serialized
      assert(!written.contains("\\\"personId\\\""), s"${read.format.persistedName}: an author is an object")
      assertEquals(InteractionHistoryJson.deserialize(written).toTyped.events.values: Set[?], read.toTyped.events.values: Set[?])
      written
    }

    val text = deployed("TextInputWithLlmGradingAndScaffoldingFormat")(_.obj.get("record").foreach(record =>
      Seq("additionalData", "additionalInformation").filter(record.obj.contains).foreach(key => record(key) = ujson.Obj("messages" -> messages))))
    val feedback = InteractionHistoryJson.deserialize(writtenAgain(text)).typedAs(InteractionFormat.TextInputWithLlmGradingAndScaffoldingFormat)
    assertEquals(feedback.gradingRecords.values.flatMap(_.values).map(_.additionalData).toList, List(Some(transcript)))
    assertEquals(feedback.scaffoldingRecords.values.map(_.additionalInformation).toList, List(Some(transcript)))

    val chat = deployed("MessagingInteractionFormat")(_.obj.get("newState").foreach(state => state("messengerModel")("messages") = messages))
    val answer = InteractionHistoryJson.deserialize(chat).typedAs(InteractionFormat.MessagingInteractionFormat).answerEvents
      .collectFirst { case event: AnswerChangedEvent[InteractionFormat.MessagingInteractionFormat.type] => event }.get
    assertEquals(answer.newState, MessengerModelScaffolding(transcript))
    // Feedback names it by the key of its JSON as that version wrote it.
    assertEquals(answer.gdpDeployedReference, Some(StateReference(ContentIdentity.key(eventsOf(chat).head("newState")))))
    writtenAgain(chat)
  }
}
