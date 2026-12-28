package it.evadid.workbook.history

import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.UpdateImportance.*
import it.evadid.workbook.sync.remote.RemoteHistoryCache.{CacheState, DestinationKnowledge}
import munit.FunSuite

import java.time.Instant
import java.util.UUID

/** What a history holds of its contents, and how the rules over all answers (cleanup, navigation) read the answers it
  * knows only by their metadata.
  */
class HistoryHoldingSpec extends FunSuite {
  private type F = TextInteractionFormat.type
  private val format: F = TextInteractionFormat
  private val at = Instant.parse("2026-05-04T10:00:00Z")

  private def answer(value: String, second: Int, importance: UpdateImportance = MINOR): AnswerChangedEvent[F] =
    AnswerChangedEvent[F](value, at.plusSeconds(second), importance, EventId(new UUID(1L, s"$value/$second/$importance".hashCode.toLong).toString))

  private def history(events: InteractionEvent[F]*): InteractionHistory[F] = InteractionHistory(format, InteractionEvents(events.toSet))

  private def metadataOf(events: InteractionEvent[F]*): Map[EventId, EventMetadata] = history(events *).metadata

  /** A cache state whose one destination is known to hold `stored`, with `held` held locally. */
  private def state(held: InteractionHistory[F], stored: Seq[InteractionEvent[F]]): CacheState[String, F, String] =
    CacheState[String, F, String](Map("key" -> held), Map.empty,
      Map("store" -> Map("key" -> DestinationKnowledge(metadataOf(stored *), None, None, None, None))))

  private val answers = (1 to 60).map(index => answer(s"v$index", index))

  test("a history holds everything up to its threshold; above it, the first, the last and the unconfirmed answers") {
    val all = history(answers *)
    val known = all.metadata
    assertEquals(HistoryHolding.decide(all, known, Set.empty, inView = true).release, Set.empty[EventId], "in view: below 200")
    val unconfirmed = answers(10).eventId
    val reduced = HistoryHolding.decide(all, known, Set(unconfirmed), inView = false)
    val kept = (answers.take(2) ++ answers.takeRight(20)).map(_.eventId).toSet + unconfirmed
    assertEquals(answers.map(_.eventId).toSet -- reduced.release, kept)
    assertEquals(reduced.load, Set.empty[EventId], "what it wants is held")
    val start = history(answers.last)
    assertEquals(HistoryHolding.decide(start, known, Set.empty, inView = false).load, kept - unconfirmed - answers.last.eventId,
      "a history that holds only its latest answer loads the others it wants")
  }

  test("where the current answer restores an earlier one, the steps before it and the one after it are wanted") {
    val restoration = AnswerRestoredEvent[F]("v30", Some(answers(29).eventId), at.plusSeconds(100), MINOR, EventId(new UUID(2L, 30L).toString))
    val all = history(answers :+ restoration *)
    val held = history(restoration)
    val load = HistoryHolding.decide(held, all.metadata, Set.empty, inView = true).load
    val navigable = (answers.slice(10, 30) :+ answers(30)).map(_.eventId).toSet
    assert(navigable.subsetOf(load), "back and forward find their targets held")
  }

  test("the window around a restoration counts the navigation's steps, not drafts or repeated answers") {
    val mixed = (1 to 40).flatMap(index => Seq(answer(s"t$index", 2 * index, TEMPORARY), answer(s"s$index", 2 * index + 1),
      answer(s"s$index", 2 * index + 1, MAJOR)))
    val steps = mixed.filter(_.updateImportance == MAJOR)
    val restoration = AnswerRestoredEvent[F]("s30", Some(steps(29).eventId), at.plusSeconds(1000), MINOR, EventId(new UUID(3L, 30L).toString))
    val all = history(mixed :+ restoration *)
    val load = HistoryHolding.decide(history(restoration), all.metadata, Set.empty, inView = true).load
    assert((steps.slice(10, 30) :+ steps(30)).map(_.eventId).toSet.subsetOf(load), "the twenty steps up to it and the one after")
  }

  test("a released answer stays known and loadable; the cleanup weighs it among all answers") {
    val first = answer("same", 1)
    val between = answer("other", 2)
    val committed = answer("same", 3, MAJOR)
    val stored = Seq(first, between, committed)
    val released = state(history(stored *), stored).withReleased("key", Set(between.eventId))
    assertEquals(released.histories("key").events.ids, Set(first.eventId, committed.eventId))
    assertEquals(released.metadataHistory("key").keySet, stored.map(_.eventId).toSet)
    val cleaned = released.withHistory("key", released.histories("key"))
    assert(cleaned.histories("key").events.ids(first.eventId), "the answer is no step before the one that commits it")
    assertEquals(cleaned.discarded, Map.empty[String, Set[EventId]])
    val upgraded = state(history(first, committed), Seq(first, committed)).withHistory("key", history(first, committed))
    assertEquals(upgraded.histories("key").events.ids, Set(committed.eventId), "the next answer committing it upgrades it")
  }

  test("a restoration of a released answer waits for its content and is recorded once it is held") {
    val older = answer("older", 1)
    val latest = answer("latest", 2)
    val held = history(latest)
    val known = metadataOf(older, latest)
    val navigation = AnswerNavigation.of(held, known.values, "")
    assertEquals((navigation.steps.map(_.eventId), navigation.steps.map(_.value)), (Vector(older.eventId, latest.eventId), Vector(None, Some("latest"))))
    val (unchanged, pending) = AnswerNavigation.restoring(held, known.values, "", _.back, at.plusSeconds(3))
    assertEquals(unchanged, held, "nothing is recorded before the content is held")
    val waiting = state(held, Seq(older, latest)).withPending("key", pending.get)
    assertEquals(InteractionHistory.latestBy(waiting.metadataHistory("key").values.filter(_.kind == EventKind.Answer))(identity).map(_.eventId),
      pending.map(_.eventId), "the restoration is the current answer by its metadata")
    assertEquals(waiting.histories("key").latestAnswer.map(_.value), Some("latest"), "the shown answer stays")
    val loaded = waiting.withHistory("key", held.addEvent(older))
    assertEquals(loaded.histories("key").latestAnswer.map(_.value), Some("older"))
    assertEquals(loaded.pending, Map.empty[String, AnswerNavigation.PendingRestoration])
  }
}
