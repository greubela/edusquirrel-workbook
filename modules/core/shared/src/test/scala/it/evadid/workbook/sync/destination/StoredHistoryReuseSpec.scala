package it.evadid.workbook.sync.destination

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.support.GatedHistoryStore
import it.evadid.workbook.sync.{SyncContext, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite
import upickle.default.writeJs

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** A long saved history costs once, when its record is read: the stores and reads of later changes neither decode,
  * convert, fingerprint nor encode its events again, and the record is written in the current format from the first
  * store on.
  */
class StoredHistoryReuseSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private type Program = InteractionFormat.ProgrammingExerciseFormat.type
  private val format: Program = InteractionFormat.ProgrammingExerciseFormat
  private val context = UsageContext("program", "reuse", "user")
  private val key = context.toSyncContext("program")
  private val start = Instant.parse("2026-01-01T08:00:00Z")
  private val answers = 12

  private def text(variant: Int): String =
    s"public class Main {\n    public static void main(String[] args) {\n        Turtle.forward($variant);\n    }\n}\n"
  private def at(index: Int): Instant = start.plusSeconds(index * 60L)
  private def id(index: Int, kind: Int): EventId = EventId(f"30000000-0000-4000-8000-${index * 10 + kind}%012d")
  private def requested(reference: StateReference, index: Int): ujson.Value =
    ujson.Obj("$type" -> "AnnotationRequestedEvent", "state" -> writeJs(reference),
      "timestamp" -> DefaultSerializer.instantText(at(index).plusSeconds(1)), "format" -> "ProgramTrace", "eventId" -> id(index, 2).value)
  private def record(events: Seq[ujson.Value]): String =
    ujson.Obj("format" -> format.name, "historyJson" -> ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr.from(events)))).render()

  /** Answers in the current format, each requested to run. */
  private def current: String = record((1 to answers).flatMap { index =>
    val state = ProgrammingState.fromRaw(text(index), Java, Set(KnownDependencies.turtle))
    Seq(ujson.read(InteractionFormat.codecsFor(format).eventSerializer.serialize(
      AnswerChangedEvent[Program](state, at(index), UpdateImportance.MAJOR, id(index, 1)))), requested(InteractionFormat.referenceOf(format, state), index))
  })

  /** Answers as the version deployed for the GdP course wrote them, each requested to run. */
  private def deployed: String = record((1 to answers).flatMap { index =>
    val name = ujson.Obj("$type" -> "BeEntityNamePartsBased", "languageMapWithPartsString" -> ujson.Arr(ujson.Arr("AllLanguages", "Main")))
    val answer = ujson.Obj("$type" -> "JavaStructured", "value" -> ujson.Obj("$type" -> "ProgrammingStateJavaStructured",
      "definedClasses" -> ujson.Arr(ujson.Arr(name, text(index))), "usesDependencies" -> ujson.Arr("Turtle")))
    Seq(ujson.Obj("$type" -> "AnswerChangedEvent", "newState" -> answer, "timestamp" -> DefaultSerializer.instantText(at(index)),
        "updateImportance" -> "MAJOR", "eventId" -> id(index, 1).value),
      requested(StateReference(ContentIdentity.key(ujson.Str(s"java:${text(index)}"))), index))
  })

  /** A change, as a destination receives it. */
  private def change(index: Int): InteractionHistoryJson = InteractionHistoryJson.fromHistory(format, InteractionHistory.empty(format)
    .addEvent(AnswerChangedEvent[Program](ProgrammingState.fromRaw(text(1000 + index), Java, Set(KnownDependencies.turtle)), at(1000 + index),
      UpdateImportance.MAJOR)))

  private def eventJson(record: InteractionHistoryJson): Map[String, ujson.Value] =
    record.historyJson("events")("values").arr.iterator.map(event => event("eventId").str -> event).toMap

  /** Reads `saved`, stores two changes, reading the record after each. */
  private def changed(saved: String): Future[Unit] = {
    val store = new GatedHistoryStore(context)
    store.values.set(Map(SyncContext.serializer.serialize(key) -> saved))
    val handler = store.forHistory()
    def read(): Future[InteractionHistoryJson] = handler.readHistoryInformation(
      it.evadid.core.datastructures.storage.remote.HistoryRequest(Seq(it.evadid.core.datastructures.storage.remote.HistoryQuery.AllKnown(Set(key))), Map.empty),
      it.evadid.workbook.sync.EventSyncStrategy.SYNC_EVERYTHING).map(_.full(key))
    for {
      loaded <- read()
      _ <- handler.storeHistory(key, change(1))
      first <- read()
      _ <- handler.storeHistory(key, change(2))
      second <- read()
    } yield {
      val old = loaded.typedAs(format).answerEvents
      assertEquals((old.size, second.typedAs(format).answerEvents.size), (answers, answers + 2))
      Seq(first, second).foreach(after => assert(old.forall(event => after.typedAs(format).answerEvents.exists(_ eq event)),
        "the events stored before are not decoded (or converted) again"))
      val written = eventJson(first)
      assert(old.forall(event => eventJson(second)(event.eventId.value) eq written(event.eventId.value)), "nor encoded again")
      assert(!store.values.now().values.exists(_.contains("usesDependencies")), "the record is in the current format")
      assertEquals(second.serialized, upickle.default.write(second), "the reused texts write the envelope")
      assertEquals(store.values.now()(SyncContext.serializer.serialize(key)),
        upickle.default.write(InteractionHistoryJson.fromHistory(format, second.typedAs(format))), "the stored record is its history")
      assert(old.forall(event => InteractionFormat.referenceOf(format, event.newState) eq InteractionFormat.referenceOf(format, event.newState)),
        "an answer is fingerprinted once")
    }
  }

  test("a saved record is read once: changes neither decode, fingerprint nor encode its events again") {
    changed(current)
  }

  test("a record the deployed version wrote is converted once and written in the current format from the first store on") {
    changed(deployed)
  }

  // Deployed answers are read unconverted (pseudo states); their conversion is one cached pipeline result.
  test("a deployed answer is converted once, however often its records are read") {
    val saved = deployed
    val first = InteractionHistoryJson.deserialize(saved).typedAs(format).answerEvents.map(event => event.eventId -> event.newState).toMap
    val again = InteractionHistoryJson.deserialize(saved).typedAs(format).answerEvents
    assertEquals(again.size, answers)
    def converted(state: ProgrammingState) = state match {
      case pseudo: it.evadid.workbook.interactions.programming.state.PseudoProgrammingState => pseudo.converted
      case other => fail(s"a deployed answer is held unconverted, read $other")
    }
    assert(again.forall(event => first(event.eventId) == event.newState && (converted(first(event.eventId)) eq converted(event.newState))))
  }
}
