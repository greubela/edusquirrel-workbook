package it.evadid.workbook.interactions.programming

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.session.user.UserConfig
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, StateReference}
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.workbook.abstractions.{ExecutionContextInformation, WorkbookElement, WorkbookInteractionElement}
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
  * samples it wrote (`samples`): a history per programming format with Java, Python and Snap answers, each graded,
  * hinted and run, the references it derived for the answers (`answers.json`), and a session file of the Monks workbook,
  * the course it served.
  * Everything but that version's runs and hints is read, programs from their plain text, feedback finds its converted
  * answer, and what is written again is the current format. Its runs and hints are left out like any event
  * of a withdrawn schema.
  */
class GdpDeployedDataSpec extends FunSuite {
  private val programFormats = Seq("ProgrammingExerciseFormat", "ProgrammingExerciseWithLlmScaffoldingAndGrading",
    "TurtleRecreateShapeInteractionFormat")
  private val references = Seq("AnswerTableInteractionFormat", "BinaryPixelInteractionFormat", "BlockchainInteractionFormat",
    "ChoiceInteractionFormat", "CompressionExperimentInteractionFormat", "CoordinatePlotInteractionFormat",
    "LabeledCheckboxInteractionFormat",
    "LikertScaleInteractionFormat", "MatchingInteractionFormat", "ProgrammingExerciseFormat",
    "ProgrammingExerciseWithLlmScaffoldingAndGrading", "QrCodeInteractionFormat", "ReorderCodeInteractionFormat", "ReorderMapIdInteractionFormat",
    "Sha256InteractionFormat", "SlideshowFormat", "SortingReasonInteractionFormat", "SquareMiddleHashInteractionFormat",
    "TextInteractionFormat", "ThresholdNeuronInteractionFormat", "UnicodeComparisonInteractionFormat")
  /** Not among the data kept (persisted-data policy), as the workbook that version served holds neither: tile grids of
    * evacuation floors, which are evacuationGrid scenarios, and mailboxes. */
  private val discarded = Seq("EvacuationConstructFloorInteractionFormat", "EvacuationExperimentFormat", "MailboxFormat")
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

  /** The plant workshop's toggles between ordering and free code are withdrawn: their free code was a
    * fragment of one section, not the shared sketch of the stages; the orderings are their own interactions and stay.
    */
  test("deployed code task toggles are records of a withdrawn format, so that storage leaves them out") {
    intercept[Exception](InteractionHistoryJson.deserialize(GdpDeployedFixtures.read("persisted-histories/CodeTaskToggleInteractionFormat.json")))
  }

  test("deployed evacuation floors are unreadable answers, so that storage leaves them out") {
    discarded.foreach { name =>
      val read = InteractionHistoryJson.deserialize(GdpDeployedFixtures.read(s"persisted-histories/$name.json"))
      assert(read.toTyped.answerEvents.isEmpty && read.unreadableEvents.nonEmpty, name)
    }
  }

  /** The events of a deployed history's JSON but its runs, hints and gradings, which are not read. */
  private def readableEventsOf(json: String): Seq[ujson.Value] = eventsOf(json).filterNot(event => withdrawn(event("$type").str))

  private val withdrawn = Set("AnnotationRequestedEvent", "AnnotationGeneratedEvent", "ScaffoldingStartedEvent", "ScaffoldingCompletedEvent",
    "GradingStartedEvent", "GradingCompletedEvent")

  test("every deployed history is read with all its events but its runs, hints and gradings, and written again in the current format") {
    histories.foreach { (name, json, read) =>
      val history = read.toTyped
      assertEquals(history.size, readableEventsOf(json).size, s"$name lost events")
      assertEquals(read.unreadableEvents.size, eventsOf(json).size - readableEventsOf(json).size, s"$name: only its runs, hints and gradings are left out")
      // Each event also reads alone, as the server reads its rows.
      readableEventsOf(json).foreach(event => assert(history.events.values.contains(
        InteractionFormat.codecsFor(read.format).eventSerializer.deserialize(event.render())), s"$name: ${event.render().take(200)}"))
      val written = InteractionHistoryJson.fromHistory(read.format, history).serialized
      assert(!written.contains("usesDependencies"), s"$name is written in the current format")
      val again = InteractionHistoryJson.deserialize(written)
      assertEquals(again.toTyped.events.values: Set[?], history.events.values: Set[?], name)
      assertEquals(InteractionHistoryJson.fromHistory(again.format, again.toTyped).serialized, written, name)
    }
  }

  test("deployed feedback finds the answer converted from what it refers to") {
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
      }
      // The latest answer's feedback is confirmed with it.
      val feedback = history.events.values.exists(_.isInstanceOf[FeedbackEvent[?]])
      assertEquals(history.latestAnswerEvents.exists(_.isInstanceOf[FeedbackEvent[?]]), feedback, format)
    }
  }

  test("a deployed choice reads as its selected options and keeps the reference its grading used, also once saved again") {
    val format = InteractionFormat.ChoiceInteractionFormat
    val saved = ujson.read(GdpDeployedFixtures.read("samples/SessionData-MonksWorkbook.json"))("knownUsageData").arr.map(_(1))
      .find(_("format").str == format.persistedName).get
    val graded = saved("historyJson")("events")("values").arr.find(_("$type").str == "GradingStartedEvent").get
    val read = InteractionHistoryJson.deserialize(saved.render())
    for (history <- Seq(read, InteractionHistoryJson.deserialize(InteractionHistoryJson.fromHistory(read.format, read.toTyped).serialized))) {
      val answer = history.typedAs(format).get.events.values.collectFirst { case event: AnswerChangedEvent[format.type] => event }.get
      assertEquals(answer.newState.selected, Set(WorkbookContent(LanguageMapContentId("monksworkbook/finalcardorderoption1"))))
      assertEquals(answer.gdpDeployedReference, Some(upickle.default.read[StateReference](graded("state"))))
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
        assert(feedback.forall(history.stateOf(_) == history.stateOf(event)), s"$format ${answer.name} feedback")
      }
    }
    // Answers written by the current version have none.
    val codec = InteractionFormat.codecsFor(InteractionFormat.ProgrammingExerciseFormat).eventSerializer
    val current = AnswerChangedEvent[Program](ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python, turtle), Instant.EPOCH,
      UpdateImportance.MAJOR)
    assertEquals(codec.deserialize(codec.serialize(current)), current)
  }

  // That version saved a slideshow's navigation in its answer, a set of events in the order it kept them; each
  // navigation wrote a new answer. Each reads as the slide it showed, and its feedback, which names it by the key of its
  // JSON as written, still finds it.

  /** A grading of the answer with the key `graded`, as the current version writes it. */
  private def gradingOf[F <: InteractionFormat](format: F, graded: String): ujson.Value = {
    import it.evadid.workbook.abstractions.GraderReference
    import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
    import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
    val record = FeedbackRecord(InteractionFormat.gradingSource(format, GraderReference("sha256:any")), StateReference(graded),
      FeedbackOutcome.Completed(Assessment[InteractionFormat.Grading[F]](Verdict.PartiallyCorrect)), Instant.parse("2026-11-28T12:00:20Z"))
    ujson.read(InteractionFormat.codecsFor(format).eventSerializer.serialize(FeedbackEndedEvent[F](record)))
  }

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
        gradingOf(format, graded)))))
    val read = InteractionHistoryJson.deserialize(history.render()).typedAs(format).orFail
    val shown = read.answerEvents.toSeq.sortBy(_.timestamp).map(_.newState.shownPanel.referencedId)
    assertEquals(shown, Seq("panel-1", "panel-1", "panel-2", "panel-3").map(ElementId(_)))
    val second = read.answerEvents.toSeq.sortBy(_.timestamp).apply(2)
    assertEquals(read.stateOf(read.gradingEvents.head), read.stateOf(second))
    // Written again in the current format, the answers keep the references their feedback uses.
    val again = InteractionHistoryJson.deserialize(InteractionHistoryJson.fromHistory(format, read).serialized).typedAs(format).orFail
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
      val saidThen = answer.fingerprint.dropWhile(_ != ':').drop(1)
      // That version's Python called the turtle without an import.
      val text = if answer.name != "python" then saidThen
      else "import turtle\n" + saidThen.replace(" forward(", " turtle.forward(").replace(" right(", " turtle.right(")
      val dependencies = upickle.default.read[Set[BeDependency]](json("value")("usesDependencies"))
      val state = ProgrammingState.readable(event.newState).asInstanceOf[ProgrammingStateTextBased]
      // A Turtle class saved among the classes is the library.
      if answer.name != "java-library-class" then {
        assertEquals(state, ProgrammingState.fromRaw(text, language, dependencies), answer.name)
        assertEquals(state.moduleTexts, Vector(text), answer.name)
        if answer.name == "python" then assertEquals(ProgrammingStateConverter.unsupported(state), Vector.empty)
      }
    }
    val java = saved("java")._1.newState
    assertEquals(drawing(java).size, 8)
    val library = ProgrammingState.readable(saved("java-library-class")._1.newState).asInstanceOf[ProgrammingStateTextBased]
    assertEquals(library.moduleTexts.head.trim, "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}")
    assert(library.availableDependencies.contains(KnownDependencies.turtle))
    assertEquals(ProgrammingState.readable(saved("java-unfinished")._1.newState).availableDependencies, turtle)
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
    assertEquals(drawing(snap), drawing(ProgrammingState.fromRaw("from turtle import *\n\ndef quadrat(distanz: int):\n    for i in range(4):\n        forward(distanz)\n" +
      "        right(90)\n\nquadrat(50)\n", Python, turtle)))
    val empty = saved("snap-empty")._1.newState
    assertEquals(empty.availableDependencies, turtle)
    assertEquals(drawing(empty), Nil)
  }

  test("deployed user configuration and session files are read") {
    val config = upickle.default.read[UserConfig](GdpDeployedFixtures.read("persisted-records/UserConfig.json"))
    assertEquals(upickle.default.read[UserConfig](upickle.default.write(config)), config)
    // A deployed session holds the deployed definition of its workbook, whose elements that version tagged as
    // `elementType`; it is not read: the session continues in the current definition of its workbook (for Monks the
    // client's GdpDeployedSessionSpec, which also checks its histories' events), and only there.
    val reference = GdpDeployedFixtures.read("persisted-records/SessionData.json")
    intercept[Exception](upickle.default.read[SessionData](reference))
    val current = AllWorkbookInfo(Workbook(WorkbookId("snapshot-workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("snapshot/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq.empty), WorkbookConfig(None), Map.empty)
    assertEquals(GdpDeployedData.session(reference, id => Option.when(id == ElementId("snapshot-workbook"))(current)).map(_.knownUsageData.size), Some(1))
    val monks = GdpDeployedFixtures.read("samples/SessionData-MonksWorkbook.json")
    intercept[Exception](upickle.default.read[SessionData](monks))
    assertEquals(GdpDeployedData.session(monks, _ => None), None)
    assertEquals(GdpDeployedData.session(reference, _ => None), None)
  }
}
