package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.storage.remote.RemoteHistoryCache.{CacheState, RemoteHistoryValue}
import it.evadid.distribution.commandTypes.SQLCommands.DbFetchResponse
import it.evadid.homepage.workbook.content.test.CreateTestWorkbook
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{GradingCompletedEvent, InteractionEvents}
import it.evadid.workbook.interactions.programming.state.GdpDeployedData
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData}
import it.evadid.workbook.sync.{FormattedSyncDestination, SyncContext, UpdateImportance}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite
import upickle.default.*

import scala.scalajs.js
import scala.util.{Failure, Success, Try}

/** The client's half of the check of the deployed GdP database (the server's `GdpDeployedDumpCheck`, whose
  * `fetched.jsonl` it reads from `GDP_FETCHED`; skipped without it): each history as the server returned it, and each
  * submitted session, restored into the current definition of its workbook as the client restores it. It checks that
  * every history has its exercise, in its format, that the exercise accepts its answers (one it rejects would be
  * discarded), and that the restored exercise shows the last answer; and it counts the gradings the current graders
  * show. Beside `fetched.jsonl` it writes `workbook-check.md`, counts only.
  */
class GdpDeployedWorkbookCheck extends FunSuite {
  private val fetched = js.Dynamic.global.process.env.GDP_FETCHED.asInstanceOf[js.UndefOr[String]].toOption.filter(_.nonEmpty)

  /** Counts by key, a key's head naming its table in the report. */
  private final case class Tally(counts: Map[Vector[String], Int] = Map.empty) {
    def +(key: String*): Tally = copy(counts.updated(key.toVector, counts.getOrElse(key.toVector, 0) + 1))
    def ++(other: Tally): Tally = other.counts.foldLeft(this)((tally, entry) =>
      Tally(tally.counts.updated(entry._1, tally.counts.getOrElse(entry._1, 0) + entry._2)))
    def report: String = counts.toVector.groupBy(_._1.head).toVector.sortBy(_._1).flatMap { (section, rows) =>
      Vector("", s"## $section", "", "| key | count |", "|---|---|") ++
        rows.sortBy(_._1.mkString("\u0000")).map((key, count) => s"| ${key.tail.mkString(" / ")} | $count |")
    }.mkString("# Deployed GdP histories restored into the current workbooks\n", "\n", "\n")
  }

  private lazy val workbooks: Map[String, AllWorkbookInfo] =
    (DigitalWorkbookCatalog.entries.flatMap(_.native).map(native => () => native.factory(null)) :+ (() => CreateTestWorkbook(null)))
      .flatMap(factory => Try(factory()).flatMap(created => Try(created.workbookId -> created.createEverything)).toOption).toMap

  test("every deployed history continues in the current definition of its workbook with its last answer") {
    assume(fetched.nonEmpty, "GDP_FETCHED names no histories GdpDeployedDumpCheck wrote")
    val fs = js.Dynamic.global.require("fs")
    val lines = fs.readFileSync(fetched.get, "utf8").asInstanceOf[String].linesIterator.filter(_.nonEmpty).toVector
    val tally = lines.map { line =>
      val json = ujson.read(line)
      json("layout").str match {
        case "session" => session(json("session").str)
        case layout => read[DbFetchResponse](json("response")).fetchedElements.foldLeft(Tally()) { case (done, (sync, history)) =>
          done ++ restored(layout, sync, history)
        }
      }
    }.foldLeft(Tally())(_ ++ _)
    val path = js.Dynamic.global.require("path")
    fs.writeFileSync(path.join(path.dirname(fetched.get), "workbook-check.md"), tally.report)
    println(tally.report)
    val failures = tally.counts.collect {
      case (key, count) if Set("histories", "sessions")(key.head) && (key.last.startsWith("not ") || key.last.startsWith("discarded")) =>
        s"${key.mkString(" / ")}: $count"
    }
    assert(failures.isEmpty, failures.toSeq.sorted.mkString("\n"))
  }

  /** A submitted session file, continued as the client continues one: the deployed version's in its workbook's
    * current definition.
    */
  private def session(json: String): Tally =
    Try(read[SessionData](json)).map("current" -> _).orElse(Try(GdpDeployedData.session(json, workbooks.get).map("deployed" -> _).get)) match {
      case Failure(_) => Tally() + ("sessions", "not read")
      case Success((schema, session)) => session.knownUsageData.foldLeft(Tally() + ("sessions", s"read ($schema schema), " +
        (if workbooks.contains(session.workbookInfo.loadedWorkbook.workbookId) then "its workbook has a current definition"
        else "its workbook has no current definition"))) { case (done, (sync, history)) => done ++ restored("session", sync, history) }
    }

  /** `received` restored as the client restores a stored history into its exercise. */
  private def restored(layout: String, sync: SyncContext, received: InteractionHistoryJson): Tally =
    workbooks.get(sync.scenarioId).map(_.loadedWorkbook.allContainedInteractionsById.values.find(_.keyForSerialization == sync.keyForSerialisation)) match {
      case None => Tally() + ("histories", layout, received.format.name, "not restored: no current workbook")
      case Some(None) => Tally() + ("histories", layout, received.format.name, "not restored: no current exercise")
      case Some(Some(interaction)) => restoredInto(layout, sync, interaction, received)
    }

  private def restoredInto[F <: InteractionFormat](layout: String, sync: SyncContext, interaction: WorkbookInteractionElement[F],
      received: InteractionHistoryJson): Tally = {
    val name = received.format.name
    Try(received.typedAs(interaction.interactionFormat)) match {
      case Failure(_) => Tally() + ("histories", layout, name, s"not restored: the exercise is now ${interaction.interactionFormat.name}")
      case Success(history) =>
        // The client's history of the exercise before restoring: its default answer.
        val entry = InteractionEntry(interaction, sync, CacheState(Map(sync -> InteractionEntry.defaultHistory(interaction)),
          Map.empty[FormattedSyncDestination[F], Map[SyncContext, RemoteHistoryValue]]))
        entry.withHistory(_.mergeWith(history)) match {
          case Failure(_) => Tally() + ("histories", layout, name, "discarded: the exercise rejects an answer")
          case Success(restored) =>
            val stored = InteractionEvents.latestTies(history.cleanedHistory().answerEvents)
            val shown = restored.currentState
            val onlyDefault = history.answerEvents.forall(_.updateImportance == UpdateImportance.DEFAULT)
            val outcome =
              if stored.exists(event => event.newState == shown.value && event.timestamp == shown.timestamp) then "restored, last answer shown"
              else if history.answerEvents.isEmpty then "restored, no answer stored: default shown"
              else if onlyDefault then "restored, only DEFAULT answers stored: the current default shown"
              else "not shown: another answer is current"
            Tally() + ("histories", layout, name, outcome) ++ gradings(layout, interaction, history)
        }
    }
  }

  /** The deployed gradings against the exercise's current graders, which show those of their own reference. */
  private def gradings[F <: InteractionFormat](layout: String, interaction: WorkbookInteractionElement[F], history: InteractionHistory[F]): Tally = {
    val name = history.format.name
    val graders = interaction.gradingElements.map(_.reference).toSet
    val completed = history.gradingEvents.toVector.collect { case event: GradingCompletedEvent[F] => event }
    val events = completed.foldLeft(Tally()) { (tally, event) =>
      tally + ("gradings", layout, name, if graders(event.grader) then "shown: a current grader has its reference" else "not matching a current grader (re-run)")
    }
    val latest = history.cleanedHistory().latestAnswer.filter(_.updateImportance != UpdateImportance.DEFAULT).map(_.value)
    latest.fold(events) { answer =>
      val recorded = history.gradingRecords.getOrElse(history.referenceOf(answer), Map.empty)
      val shown = history.completedGradings(interaction.gradingElements, answer)
      events + ("last answers", layout, name,
        if recorded.isEmpty then "not graded" else if shown.nonEmpty then "graded, grading shown" else "graded, grading not shown (re-run)")
    }
  }
}
