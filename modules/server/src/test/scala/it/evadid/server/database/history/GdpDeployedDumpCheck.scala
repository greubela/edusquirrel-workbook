package it.evadid.server.database.history

import it.evadid.core.datastructures.language.AppLanguage.German
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.core.datastructures.user.UserConfig
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.commandTypes.SQLCommands.{BulkStoreToDbRequest, DbFetchResponse, FetchEventsFromDbRequest, StoreToDbRequest}
import it.evadid.server.account.AccountRows
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, UpdateImportance}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite
import upickle.default.*

import java.io.{BufferedReader, StringReader}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant
import scala.concurrent.duration.Duration
import scala.util.{Failure, Success, Try, Using}

/** Reads a dump of the database the version deployed for the GdP course wrote (branch `DEPLOYED_FOR_GDP_DO_NOT_CHANGE`;
  * see `docs/state-and-serialization.md`) as the current server and client read it: every event row as
  * [[RelationalHistoryStorage]] reads it, each context's history as the server returns it and the client decodes it,
  * every blob history likewise, the users' configurations and login codes, the submitted sessions, and the commands
  * the audit logs recorded (histories clients sent from their local storage). It checks that no row fails, that no event
  * of a history is discarded, and that each interaction's last answer is read: a program with its text, other answers
  * as their current state; and it counts what is lost (feedback that finds no answer, runs without their main method,
  * programs whose libraries are unknown, fields the current codecs drop).
  *
  * Run it with the dump's path: `GDP_DUMP=/path/to/dump.sql sbt "server/testOnly *GdpDeployedDumpCheck"`; without
  * `GDP_DUMP` it is skipped. Beside the dump (or in `GDP_OUT`) it writes `dump-check.md`, counts only, and two files
  * that hold the students' data and so must stay beside the dump, outside version control: `dump-check-details.log`
  * (each failing row's ID and error) and `fetched.jsonl`, the histories as the server returns them and the submitted
  * sessions, which the client's `GdpDeployedWorkbookCheck` reads with the current workbook definitions.
  */
class GdpDeployedDumpCheck extends FunSuite {
  override val munitTimeout: Duration = Duration(6, "h")

  test("a HeidiSQL dump's rows are read with MySQL's string escapes") {
    val dump = "-- Dumping data for table db.t: ~2 rows (approximately)\r\n" +
      "REPLACE INTO `t` (`id`, `text`, `json`, `none`) VALUES\r\n" +
      "\t(1, 'it\\'s a \\\\ and ''quote''', '{\\\"a\\\": \\\"b\\\\nc\\\"}', NULL),\r\n" +
      "\t(2, '\\r\\n\\t\\0\\Z', '', 3.5);\r\n" +
      "/*!40103 SET TIME_ZONE=IFNULL(@OLD_TIME_ZONE, 'system') */;\r\n"
    val rows = MysqlDump.rows(BufferedReader(StringReader(dump))).toVector
    assertEquals(rows.map(_.table), Vector("t", "t"))
    assertEquals(rows.head.columns, Vector("id", "text", "json", "none"))
    assertEquals(rows.head.values, Vector(Some("1"), Some("it's a \\ and 'quote'"), Some("{\"a\": \"b\\nc\"}"), None))
    assertEquals(ujson.read(rows.head.text("json"))("a").str, "b\nc")
    assertEquals(rows(1).values, Vector(Some("2"), Some("\r\n\t\u0000\u001a"), Some(""), Some("3.5")))
  }

  test("every row of the deployed database's dump is read, and each interaction's last answer with it") {
    val dump = sys.env.get("GDP_DUMP").filter(_.nonEmpty).map(Path.of(_))
    assume(dump.nonEmpty, "GDP_DUMP names no dump of the deployed database")
    val out = sys.env.get("GDP_OUT").filter(_.nonEmpty).map(Path.of(_)).getOrElse(dump.get.toAbsolutePath.getParent)
    val result = Using.resource(Files.newBufferedWriter(out.resolve("fetched.jsonl"), StandardCharsets.UTF_8)) { fetched =>
      GdpDeployedDump.check(dump.get, line => fetched.write(line + "\n"))
    }
    Files.writeString(out.resolve("dump-check.md"), result.tally.report)
    Files.writeString(out.resolve("dump-check-details.log"), result.details.mkString("\n"))
    println(result.tally.report)
    val failures = result.tally.counts.collect { case (key, count) if GdpDeployedDump.isFailure(key) => s"${key.mkString(" / ")}: $count" }
    assert(failures.isEmpty, failures.toSeq.sorted.mkString("\n"))
  }
}

/** The check [[GdpDeployedDumpCheck]] runs. */
private object GdpDeployedDump {
  /** Counts by key; a key starts with its section ([[Tally.sections]]). */
  final case class Tally(counts: Map[Vector[String], Long] = Map.empty) {
    def +(key: String*): Tally = add(key.toVector, 1)
    def add(key: Vector[String], count: Long): Tally = if count == 0 then this else copy(counts.updated(key, counts.getOrElse(key, 0L) + count))
    def ++(other: Tally): Tally = other.counts.foldLeft(this)((tally, entry) => tally.add(entry._1, entry._2))

    private def total(selected: Vector[String] => Boolean): Long = counts.collect { case (key, count) if selected(key) => count }.sum

    /** Per layout: interactions, events read and discarded, and last answers read. */
    def summary: Vector[String] = Vector("", "## Summary", "", s"- Failures (rows or histories not read): ${total(isFailure)}") ++
      counts.keySet.collect { case key if key.head == "interactions" => key(1) }.toVector.sorted.map { layout =>
        def of(section: String, outcome: String => Boolean) = total(key => key.head == section && key(1) == layout && outcome(key.last))
        val users = of("interactions", _ == "(users)")
        s"- $layout: ${of("interactions", _ != "(users)")} interactions${if users > 0 then s" of $users users" else ""}; " +
          s"events read ${of("events", _ == "read")}, discarded ${of("events", _.startsWith("discarded"))}; " +
          s"last answers read ${of("latest", _.startsWith("read"))} (${of("latest", _.startsWith("read ("))} of them only DEFAULT answers), " +
          s"not read ${of("latest", _.startsWith("not"))}, no answer stored ${of("latest", _ == "no answer stored")}; " +
          s"program texts changed ${of("program", _.startsWith("differs"))}"
      }

    def report: String = {
      val lines = summary ++ Tally.sections.flatMap { (section, title, columns) =>
        val rows = counts.toVector.filter(_._1.head == section).sortBy(_._1.mkString("\u0000"))
        if rows.isEmpty then Vector.empty
        else Vector("", s"## $title", "", (columns :+ "count").mkString("| ", " | ", " |"), Vector.fill(columns.size + 1)("---").mkString("|", "|", "|")) ++
          rows.map((key, count) => (key.tail.padTo(columns.size, "") :+ count.toString).mkString("| ", " | ", " |"))
      }
      ("# Deployed GdP dump: as the current version reads it" +: lines).mkString("\n") + "\n"
    }
  }
  object Tally {
    val sections: Vector[(String, String, Vector[String])] = Vector(
      ("rows", "Rows per table", Vector("table")),
      ("failure", "Failures (rows or histories that are not read)", Vector("table / layout", "format", "category")),
      ("interactions", "Interactions per format", Vector("layout", "format")),
      ("events", "Events", Vector("layout", "format", "outcome")),
      ("latest", "Last answer of each interaction", Vector("layout", "format", "outcome")),
      ("program", "Program answers: text as read now", Vector("layout", "format", "which", "kind", "outcome")),
      ("answer", "Other answers: JSON written now against the deployed JSON", Vector("layout", "format", "outcome")),
      ("event-json", "Events: JSON written now against the deployed JSON (answers' states excluded)", Vector("layout", "format", "event", "outcome")),
      ("feedback", "Feedback: finds its answer", Vector("layout", "format", "event", "outcome")),
      ("runs", "Runs (ProgramTrace annotations) of their answer", Vector("layout", "format", "language", "outcome")),
      ("hints", "Hints (completed scaffolding) of their answer", Vector("layout", "format", "outcome")),
      ("gradings", "Gradings (completed) of their answer", Vector("layout", "format", "outcome")),
      ("dependencies", "Program answers: conversion and libraries", Vector("layout", "format", "which", "language", "outcome")),
      ("layouts", "Relational and blob histories of one interaction", Vector("outcome")),
      ("records", "Users, login codes and sessions", Vector("table", "outcome")),
      ("audit", "Audit logs (written, never read back; sync requests hold what clients stored locally)", Vector("table", "command", "format", "outcome")))
  }

  /** The keys that fail the check: unread rows, discarded events, unread last answers and programs whose text changed. */
  def isFailure(key: Vector[String]): Boolean = key.head == "failure" ||
    key.head == "events" && key.last.startsWith("discarded") ||
    key.head == "latest" && key.last.startsWith("not") ||
    key.head == "program" && key.last.startsWith("differs") ||
    key.head == "records" && key.last.startsWith("not") ||
    key.head == "audit" && key.last.startsWith("not")

  final case class Result(tally: Tally, details: Vector[String])

  private final case class Context(id: String, sync: SyncContext, format: String)
  private final case class EventRow(table: String, id: String, eventId: String, timestampNano: String, json: String, annotationFormat: Option[String])
  /** The single pass's state: rows of the relational layout wait for their context, the rest is checked as it is read. */
  private final case class Pass(tally: Tally = Tally(), details: Vector[String] = Vector.empty, contexts: Vector[Context] = Vector.empty,
      events: Map[String, Vector[EventRow]] = Map.empty, latest: Map[(String, SyncContext), Set[String]] = Map.empty) {
    def ++(checked: Checked): Pass = copy(tally = tally ++ checked.tally, details = details ++ checked.details,
      latest = checked.latest.fold(latest)(latest.updated(_, _)))
  }
  /** What checking one record found: counts, failing rows' details and, of a history, its last answers' event IDs. */
  private final case class Checked(tally: Tally, details: Vector[String] = Vector.empty, latest: Option[((String, SyncContext), Set[String])] = None) {
    def ++(other: Checked): Checked = Checked(tally ++ other.tally, details ++ other.details, other.latest.orElse(latest))
  }

  private val eventTables = Set("answer_event", "grading_event", "scaffolding_event", "annotation_event")

  def check(dump: Path, fetched: String => Unit): Result = {
    val pass = MysqlDump.foldRows(dump, Pass()) { (pass, row) =>
      val counted = pass.copy(tally = pass.tally + ("rows", row.table))
      row.table match {
        case table if eventTables(table) =>
          val event = EventRow(table, row.text("id"), row.text("event_id"), row.text("timestamp_nano"), row.text("serialized_data"),
            if table == "annotation_event" then row("annotation_format") else None)
          val sync = row.text("sync_id")
          counted.copy(events = counted.events.updated(sync, counted.events.getOrElse(sync, Vector.empty) :+ event))
        case "sync_context_id" =>
          counted.copy(contexts = counted.contexts :+ Context(row.text("id"),
            SyncContext(row.text("program_id"), row.text("scenario_id"), row.text("user_id"), row.text("variable_id")), row.text("format")))
        case "blob_history" => counted ++ blob(row, fetched)
        case "user" => counted ++ user(row)
        case "loginTokens" => counted ++ loginToken(row)
        case "submissionLog" => counted ++ submission(row, fetched)
        case "syncedLog" | "commandLog" | "feedbackLlmLog" => counted ++ audit(row)
        case other => counted.copy(tally = counted.tally + ("records", other, "not checked: unknown table"))
      }
    }
    val relationalChecked = pass.contexts.foldLeft(pass)((done, context) => done ++ relational(context, pass.events.getOrElse(context.id, Vector.empty), fetched))
    val orphans = pass.events.keySet -- pass.contexts.map(_.id).toSet
    val withOrphans = relationalChecked.copy(tally = orphans.foldLeft(relationalChecked.tally)((tally, sync) =>
      tally.add(Vector("failure", "event rows", "-", "no sync_context_id row"), pass.events(sync).size)))
    // Each context is stored in both layouts where clients synchronized to both.
    val layouts = withOrphans.latest.groupBy(_._1._2).values.foldLeft(withOrphans.tally) { (tally, byLayout) =>
      tally + ("layouts", if byLayout.size < 2 then s"only in ${byLayout.head._1._1}" else if byLayout.values.toSet.size == 1 then "same last answer" else "different last answers")
    }
    val users = withOrphans.latest.keySet.groupBy(_._1).foldLeft(layouts)((tally, byLayout) =>
      tally.add(Vector("interactions", byLayout._1, "(users)"), byLayout._2.map(_._2.userId).size))
    Result(users, withOrphans.details)
  }

  // HISTORIES

  /** A relational context's rows read as [[RelationalHistoryStorage]] reads them, its history returned as the server
    * returns it and decoded as the client decodes it.
    */
  private def relational(context: Context, rows: Vector[EventRow], fetched: String => Unit): Checked = Try(InteractionFormat.fromName(context.format)) match {
    case Failure(error) => Checked(Tally() + ("failure", "sync_context_id", context.format, category(error)),
      Vector(s"sync_context_id ${context.id}: ${reason(error)}"))
    case Success(format) => relationalOf[format.type](format, context, rows, fetched)
  }

  private def relationalOf[F <: InteractionFormat](format: F, context: Context, rows: Vector[EventRow], fetched: String => Unit): Checked = {
    val read = rows.map(row => row -> Try(RelationalHistoryStorage.storedEvent(format, row.table, row.eventId, row.timestampNano, row.json,
      row.annotationFormat.getOrElse(throw IllegalArgumentException("annotation_format is NULL")))))
    val rowFailures = read.collect { case (row, Failure(error)) =>
      Checked(Tally() + ("failure", row.table, format.name, category(error)), Vector(s"${row.table} row ${row.id} (${format.name}): ${reason(error)}"))
    }.foldLeft(Checked(Tally()))(_ ++ _)
    val events = read.collect { case (_, Success(event)) => event }
    val returned = Try(InteractionHistoryJson.fromHistory(format, InteractionHistory(format, InteractionEvents(events.toSet))))
    rowFailures ++ served("relational", context.sync, format, returned, rows.map(row => ujson.read(row.json)), fetched)
  }

  /** A blob row returned as [[BlobHistoryStorage]] returns it and decoded as the client decodes it. */
  private def blob(row: MysqlDump.Row, fetched: String => Unit): Checked = {
    val sync = SyncContext(row.text("program_id"), row.text("scenario_id"), row.text("user_id"), row.text("variable_id"))
    val json = row.text("history_json")
    Try(InteractionFormat.fromName(row.text("format"))) match {
      case Failure(error) => Checked(Tally() + ("failure", "blob_history", row.text("format"), category(error)),
        Vector(s"blob_history row ${row.text("id")}: ${reason(error)}"))
      case Success(format) =>
        val deployed = Try(ujson.read(json)("events")("values").arr.toVector).getOrElse(Vector.empty)
        served("blob", sync, format, Try(InteractionHistoryJson(format, json)), deployed, fetched)
    }
  }

  /** A stored history `stored` of `sync`, served as `fetch-events-from-db-request` serves it (the client's full read:
    * everything, without bounds), sent and decoded by the client, then inspected against the `deployed` events' JSON.
    */
  private def served(layout: String, sync: SyncContext, format: InteractionFormat, stored: Try[InteractionHistoryJson],
      deployed: Vector[ujson.Value], fetched: String => Unit): Checked = {
    val response = stored.flatMap(history => Try(DbFetchResponse(InteractionHistoryJson.readable(Seq(sync -> history))(identity,
      EventSyncStrategy.SYNC_EVERYTHING, Instant.MIN, Instant.MAX, (_, error) => throw DiscardedHistory(error)))))
    val counted = Checked(Tally() + ("interactions", layout, format.name))
    response match {
      case Failure(DiscardedHistory(error)) => counted ++ Checked(Tally() + ("failure", layout, format.name, s"history discarded by the server: ${category(error)}"),
        Vector(s"$layout history of ${sync.keyForSerialisation} (${format.name}) discarded: ${reason(error)}"))
      case Failure(error) => counted ++ Checked(Tally() + ("failure", layout, format.name, category(error)),
        Vector(s"$layout history of ${sync.keyForSerialisation} (${format.name}): ${reason(error)}"))
      case Success(response) =>
        val sent = write(response)
        fetched(ujson.write(ujson.Obj("layout" -> layout, "response" -> ujson.read(sent))))
        Try(read[DbFetchResponse](sent).fetchedElements(sync).toTyped) match {
          case Failure(error) => counted ++ Checked(Tally() + ("failure", layout, format.name, s"client: ${category(error)}"),
            Vector(s"$layout history of ${sync.keyForSerialisation} (${format.name}) at the client: ${reason(error)}"))
          case Success(history) =>
            val (inspected, latest) = inspect(layout, history.format, history, deployed)
            counted ++ inspected.copy(latest = Some((layout, sync) -> latest))
        }
    }
  }

  /** The server's report of a history it leaves out of its response. */
  private final case class DiscardedHistory(error: Throwable) extends RuntimeException(error)

  /** The decoded `history` against the `deployed` JSON of its events, and the event IDs of the deployed last answers. */
  private def inspect[F <: InteractionFormat](layout: String, format: F, history: InteractionHistory[F],
      deployed: Vector[ujson.Value]): (Checked, Set[String]) = {
    val name = format.name
    val byId = deployed.flatMap(json => Try(json("eventId").str -> json).toOption).toMap
    val read = history.events.ids.map(_.value)
    val events = Tally().add(Vector("events", layout, name, "read"), read.size)
      .add(Vector("events", layout, name, "discarded (stored, not read)"), (byId.keySet -- read).size)
      .add(Vector("events", layout, name, "read twice or not stored"), (read -- byId.keySet).size)
    val codecs = InteractionFormat.codecsFor(format)
    // Answers: the client's current answer is the latest one its cleanup keeps.
    val deployedAnswers = deployed.filter(json => Try(json("$type").str).toOption.contains("AnswerChangedEvent"))
    val deployedLatest = lastAnswers(deployedAnswers)
    val shown = history.cleanedHistory()
    val shownLatest = InteractionEvents.latestTies(shown.answerEvents)
    val onlyDefault = deployedAnswers.forall(_("updateImportance").str == UpdateImportance.DEFAULT.toString)
    val latestOutcome =
      if deployedAnswers.isEmpty then "no answer stored"
      else if shownLatest.exists(event => deployedLatest(event.eventId.value)) then
        if onlyDefault then "read (only DEFAULT answers stored)" else "read"
      else if shownLatest.isEmpty then "not read: no answer"
      else "not read: another answer is the latest"
    val latest = Tally() + ("latest", layout, name, latestOutcome)
    val answers = history.answerEvents.toVector.map { event =>
      val which = if deployedLatest(event.eventId.value) then "last answer" else "earlier answer"
      val json = byId.get(event.eventId.value).map(_("newState"))
      (event.newState: Any, json) match {
        case (state: ProgrammingState, Some(saved)) =>
          val (kind, outcome) = programText(saved, state)
          val (language, converted) = conversion(state)
          Tally() + ("program", layout, name, which, kind, outcome) + ("dependencies", layout, name, which, language, converted)
        case (_, Some(saved)) => Tally() + ("answer", layout, name, jsonOutcome(saved, ujson.read(codecs.stateSerializer.serialize(event.newState))))
        case _ => Tally()
      }
    }.foldLeft(Tally())(_ ++ _)
    val envelopes = history.events.values.toVector.flatMap { event =>
      byId.get(event.eventId.value).map { saved =>
        val written = ujson.read(codecs.eventSerializer.serialize(event))
        Tally() + ("event-json", layout, name, saved.obj.get("$type").fold("?")(_.str),
          jsonOutcome(withoutAnswer(saved), withoutAnswer(written)))
      }
    }.foldLeft(Tally())(_ ++ _)
    Checked(events ++ latest ++ answers ++ envelopes ++ feedback(layout, history)) -> deployedLatest
  }

  /** The event IDs of the last answers among `answers` (JSON) as a client keeps them: the latest answers, ignoring
    * DEFAULT ones while others exist.
    */
  private def lastAnswers(answers: Vector[ujson.Value]): Set[String] = {
    val chosen = answers.filter(_("updateImportance").str != UpdateImportance.DEFAULT.toString) match {
      case Vector() => answers
      case others => others
    }
    val times = chosen.map(json => json("eventId").str -> Instant.parse(json("timestamp").str))
    times.map(_._2).maxOption.fold(Set.empty[String])(latest => times.collect { case (id, time) if time == latest => id }.toSet)
  }

  /** Feedback against its answer: whether it finds it, and what runs, hints and gradings show with it. */
  private def feedback[F <: InteractionFormat](layout: String, history: InteractionHistory[F]): Tally = {
    val name = history.format.name
    val answers = history.answerEvents.toVector.map(event => history.stateOf(event) -> event).toMap
    history.events.values.toVector.collect { case event: FeedbackEvent[F] => event }.map { event =>
      val answer = answers.get(history.stateOf(event))
      val found = Tally() + ("feedback", layout, name, event.getClass.getSimpleName.stripSuffix("$"),
        if answer.nonEmpty then "finds its answer" else "finds no answer")
      (event, answer) match {
        case (generated: AnnotationGeneratedEvent[F], Some(answer)) => found ++ (generated.record.value match {
          case trace: ProgramTrace =>
            val state = answer.newState.asInstanceOf[ProgrammingState]
            val language = state.associatedLanguage.toString
            Try(GdpDeployedData.annotation(generated.record, state).value.asInstanceOf[ProgramTrace].main) match {
              case Success(Some(_)) => Tally() + ("runs", layout, name, language, if trace.main.isEmpty then "deployed run: its main resolved" else "current run with its main")
              case Success(None) =>
                val mains = Try(it.evadid.vm.analysis.ProgramAnalysis.mainsOf(state).size).getOrElse(-1)
                Tally() + ("runs", layout, name, language, if mains == 0 then "program without main methods: runs from its start"
                  else if mains < 0 then "no resolvable main: the program does not read" else "no resolvable main")
              case Failure(error) => Tally() + ("runs", layout, name, language, s"fails: ${category(error)}")
            }
          case _ => Tally() + ("runs", layout, name, "-", "other annotation")
        })
        case (completed: ScaffoldingCompletedEvent[F], Some(answer)) =>
          found + ("hints", layout, name, Try(history.completedScaffolding(answer.newState)) match {
            case Success(Some(_)) => "shown with its answer"
            case Success(None) => "not shown"
            case Failure(error) => s"fails: ${category(error)}"
          })
        case (completed: GradingCompletedEvent[F], Some(answer)) =>
          found + ("gradings", layout, name, if Try(history.gradingRecords(history.stateOf(answer))(completed.grader)).isSuccess
            then "recorded for its answer (shown by a grader of the same reference)" else "not recorded for its answer")
        case (_: ScaffoldingCompletedEvent[F], None) => found + ("hints", layout, name, "finds no answer")
        case (_: GradingCompletedEvent[F], None) => found + ("gradings", layout, name, "finds no answer")
        case (_: AnnotationGeneratedEvent[F], None) => found + ("runs", layout, name, "-", "finds no answer")
        case _ => found
      }
    }.foldLeft(Tally())(_ ++ _)
  }

  // PROGRAMS

  private def withoutHeaders(xml: String) = xml.replaceAll("(?s)<headers>.*?</headers>|<headers/>|<header>.*?</header>|<header/>", "")
  private def withoutPass(text: String) = text.linesIterator.filterNot(_.trim == "pass").map(_.stripTrailing).mkString("\n").trim

  /** The kind of the deployed program `saved` and how the text of its answer `state` compares to the deployed text. */
  private def programText(saved: ujson.Value, state: ProgrammingState): (String, String) = GdpDeployedData.fingerprint(saved) match {
    case None => (state.associatedLanguage.toString, "written in the current schema")
    case Some(fingerprint) =>
      val kind = fingerprint.takeWhile(_ != ':')
      val text = fingerprint.drop(kind.length + 1)
      val deployedLibraries = Try(read[Set[BeDependency]](saved("value")("usesDependencies"))).getOrElse(Set.empty)
      kind -> ((kind, state) match {
        case ("java" | "python", program: ProgrammingStateInternalRepresentation) =>
          if program.text == text then "verbatim"
          else if program.text == text.trim then "verbatim but for blank space around it"
          else if text.trim.isEmpty && program.text == ProgrammingStateInternalRepresentation.emptyProgramText(program.associatedLanguage)
          then "blank: the empty program"
          else if kind == "python" && withoutPass(program.text) == withoutPass(text) then "verbatim but for pass in empty bodies"
          else if kind == "java" && (program.availableDependencies -- deployedLibraries).nonEmpty &&
            program.text.linesIterator.filter(_.trim.nonEmpty).toSeq.forall(text.linesIterator.toSet)
          then "verbatim but for a library's class, now its library"
          else "differs"
        case ("snap", project: ProgrammingStateSnapScalaModel) =>
          if withoutHeaders(project.projectXml) == withoutHeaders(text) then "verbatim but for its type headers" else "differs"
        case ("expression", blocks: ProgrammingStateBeExpression) =>
          val deployedTree = saved("value")("expression")
          jsonOutcome(deployedTree, writeJs(blocks.expression)) match {
            case "identical" => "tree verbatim"
            case outcome if !outcome.contains("dropped") && !outcome.contains("changed") => s"tree verbatim, $outcome"
            case outcome => s"differs: $outcome"
          }
        case _ => s"differs: read as ${state.getClass.getSimpleName}"
      })
  }

  /** The language of `state` and whether it converts to the shared tree, with its unknown dependencies. */
  private def conversion(state: ProgrammingState): (String, String) = state.associatedLanguage.toString ->
    (Try(state.toBeExpression) match {
      case Success(expression) => expression.unknownDependency.fold("converts")(_ => "converts, calls unknown dependencies")
      case Failure(error) => s"does not convert: ${category(error)}"
    })

  // JSON

  private def withoutAnswer(json: ujson.Value): ujson.Value = json match {
    case ujson.Obj(fields) => ujson.Obj.from(fields.filterNot((key, _) => key == "newState" || key == "gdpDeployedReference"))
    case other => other
  }

  /** How `current` differs from `deployed` in structure: by member names and JSON types, never by values. */
  private def jsonOutcome(deployed: ujson.Value, current: ujson.Value): String =
    if ContentIdentity.key(deployed) == ContentIdentity.key(current) then "identical"
    else differences(deployed, current, "").distinct.sorted.take(6) match {
      case Vector() => "identical but for number notation"
      case found => found.mkString("; ")
    }

  private def kindOf(json: ujson.Value): String = json match {
    case _: ujson.Obj => "object"
    case _: ujson.Arr => "array"
    case _: ujson.Str => "string"
    case _: ujson.Num => "number"
    case _: ujson.Bool => "boolean"
    case _ => "null"
  }

  // Member names that are a format's schema; other names (map keys) are shown as `*`.
  private def member(key: String) = if key.matches("[$a-zA-Z][a-zA-Z0-9]{0,40}") && !key.matches(".*[0-9].*") then key else "*"

  private def differences(deployed: ujson.Value, current: ujson.Value, path: String): Vector[String] = (deployed, current) match {
    case (a: ujson.Obj, b: ujson.Obj) => (a.value.keySet ++ b.value.keySet).toVector.flatMap { key =>
      val at = s"$path.${member(key)}"
      (a.value.get(key), b.value.get(key)) match {
        case (Some(x), Some(y)) => differences(x, y, at)
        case (Some(ujson.Null), None) => Vector(s"null member omitted $at")
        case (Some(_), None) => Vector(s"dropped $at")
        case (None, Some(added)) if isEmpty(added) => Vector(s"added empty $at")
        case (None, Some(_)) => Vector(s"added $at")
        case (None, None) => Vector.empty
      }
    }
    case (a: ujson.Arr, b: ujson.Arr) =>
      val pairwise = a.value.zip(b.value).toVector.flatMap((x, y) => differences(x, y, s"$path[]"))
      if a.value.size != b.value.size then Vector(s"changed length $path[]")
      else if pairwise.isEmpty then Vector.empty
      else if a.value.map(ContentIdentity.key).sorted == b.value.map(ContentIdentity.key).sorted then Vector(s"reordered $path[]")
      else pairwise
    case (a: ujson.Num, b: ujson.Num) if a.value == b.value => Vector.empty
    case (a, b) if a == b => Vector.empty
    case (a, b) if kindOf(a) == kindOf(b) => Vector(s"changed value $path")
    case (a, b) => Vector(s"changed $path ${kindOf(a)} to ${kindOf(b)}")
  }

  private def isEmpty(json: ujson.Value): Boolean = json match {
    case ujson.Null => true
    case ujson.Arr(values) => values.isEmpty
    case ujson.Obj(values) => values.isEmpty
    case _ => false
  }

  // RECORDS

  /** A user row as [[AccountRows]] reads it: settings it cannot read fall back to the defaults. */
  private def user(row: MysqlDump.Row): Checked = Try(read[UserConfig](row.text("config"))) match {
    case Success(config) => Checked(config.syncDestinations.foldLeft(Tally() + ("records", "user", "configuration read")) { (tally, destination) =>
      val written = writeJs(destination.syncDestination)
      tally + ("records", "user", s"synchronizes to ${written("$type").str}${written.obj.get("format").fold("")(format => s" ${ujson.write(format)}")}" +
        s" (${ujson.write(writeJs(destination.syncStrategy))})")
    })
    case Failure(error) => Checked(Tally() + ("records", "user", s"not read, defaults instead: ${category(error)}"),
      Vector(s"user config: ${reason(error)}"))
  }

  /** A login code as [[AccountRows]] reads it: one it cannot read is replaced when the user asks for a new one. */
  private def loginToken(row: MysqlDump.Row): Checked = Try(AccountRows.parseDatabaseTimestamp(row.text("tokenExpires"))) match {
    case Success(_) => Checked(Tally() + ("records", "loginTokens", "read"))
    case Failure(error) => Checked(Tally() + ("records", "loginTokens", s"discarded (a new code is mailed on request): ${category(error)}"))
  }

  /** A submitted session as a session file is read; one the deployed version wrote continues in its workbook's current
    * definition, which only the client has: here a stand-in without exercises, the client's check uses the real one.
    */
  private def submission(row: MysqlDump.Row, fetched: String => Unit): Checked = {
    val json = row.text("sessionDataSerialized")
    def standIn(id: String) = AllWorkbookInfo(Workbook(id, Workbook.WorkbookMetadata(Set.empty, Set.empty,
      LanguageMapContentId("gdpDeployedDumpCheck", "standIn"), LanguageConfig(Seq(German))), Nil), WorkbookConfig(None), Map.empty)
    Try(read[SessionData](json)).map("current" -> _).orElse(Try(GdpDeployedData.session(json, id => Some(standIn(id))).map("deployed" -> _).get)) match {
      case Failure(error) => Checked(Tally() + ("records", "submissionLog", s"not read: ${category(error)}"), Vector(s"submissionLog row ${row.text("id")}: ${reason(error)}"))
      case Success((schema, session)) =>
        fetched(ujson.write(ujson.Obj("layout" -> "session", "session" -> json)))
        val saved = Try(ujson.read(json)("knownUsageData").arr.toVector.map(entry => read[SyncContext](entry(0)) -> entry(1)("historyJson")("events")("values").arr.toVector).toMap)
          .getOrElse(Map.empty)
        session.knownUsageData.foldLeft(Checked(Tally() + ("records", "submissionLog", s"session read ($schema schema)"))) { case (done, (sync, history)) =>
          done ++ (Try(history.toTyped) match {
            case Success(typed) => Checked(Tally() + ("interactions", "session", typed.format.name)) ++
              inspect("session", typed.format, typed, saved.getOrElse(sync, Vector.empty))._1
            case Failure(error) => Checked(Tally() + ("failure", "session", history.format.name, category(error)))
          })
        }
    }
  }

  /** An audit row: its command, and the histories of synchronization requests decoded as the server decodes them. */
  private def audit(row: MysqlDump.Row): Checked = {
    val table = row.table
    Try(ExecutionCommand.fromJson(row.text("payload"))) match {
      case Failure(error) => Checked(Tally() + ("audit", table, "-", "-", s"not read: ${category(error)}"))
      case Success(command) =>
        def histories(read: => Seq[InteractionHistoryJson]): Tally = Try(read) match {
          case Failure(error) => Tally() + ("audit", table, command.name, "-", s"not read: ${category(error)}")
          case Success(sent) => sent.map { history =>
            val stored = Try(history.historyJson("events")("values").arr.size).getOrElse(-1)
            Try(history.toTyped) match {
              case Success(typed) if typed.size == stored => Tally() + ("audit", table, command.name, history.format.name, "history read")
              case Success(_) => Tally() + ("audit", table, command.name, history.format.name, "not read: events discarded")
              case Failure(error) => Tally() + ("audit", table, command.name, history.format.name, s"not read: ${category(error)}")
            }
          }.foldLeft(Tally())(_ ++ _)
        }
        Checked(command.name match {
          case "sync-histories-to-db-request" => histories(read[BulkStoreToDbRequest](command.json).histories)
          case "sync-to-db-request" => histories(Seq(read[StoreToDbRequest](command.json).history))
          case "fetch-events-from-db-request" => Try(read[FetchEventsFromDbRequest](command.json)).fold(
            error => Tally() + ("audit", table, command.name, "-", s"not read: ${category(error)}"),
            _ => Tally() + ("audit", table, command.name, "-", "request read"))
          case other => Tally() + ("audit", table, other, "-", "command read")
        })
    }
  }

  // ERRORS

  /** The innermost cause of `error`, by class and message without quoted text or numbers. */
  private def category(error: Throwable): String = {
    val causes = Iterator.iterate(Option(error))(_.flatMap(cause => Option(cause.getCause).filterNot(_ eq cause) match {
      case None => cause match {
        case serialized: it.evadid.distribution.command.SerializedException => serialized.cause.filterNot(_ eq cause)
        case _ => None
      }
      case found => found
    })).takeWhile(_.nonEmpty).flatten.take(20).toVector
    val root = causes.last
    val message = Option(root.getMessage).getOrElse("").linesIterator.nextOption().getOrElse("")
      .replaceAll("'[^']*'", "'…'").replaceAll("\"[^\"]*\"", "\"…\"").replaceAll("[0-9]+", "N").take(140)
    s"${root.getClass.getSimpleName}: $message"
  }

  private def reason(error: Throwable): String = it.evadid.core.util.io.ParsingContext.reason(error)
}
