package it.evadid.homepage.control.change

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.sync.remote.HistoryQuery

import it.evadid.core.datastructures.language.LanguageSelection

import it.evadid.core.datastructures.language.LanguageConfig


import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.core.datastructures.language.{LanguageMapContentId, AppLanguage}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig, UserCredentials, UserTokenInfo}
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.sync.SQLCommands.*
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.ExecutionClientResponseTimestamps
import it.evadid.homepage.control.model.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.syncDestination.InMemoryHistoryDatabase
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat.BlobFormat
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId}
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import upickle.default.*
import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}
import org.scalajs.dom
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import scala.util.{Success, Try}

/** Page transitions with the real interaction control, shared buffers and HTTP adapter together. */
class HomepageStateSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val at = LocalDateTime.of(2026, 1, 1, 12, 0).toInstant(ZoneOffset.UTC)
  private val global = js.Dynamic.global.globalThis

  private def signed(user: AllUserInfo, value: String): SignedToken =
    SignedToken(UserTokenInfo(user.user, at, at.plus(Duration.ofDays(2 * 366))), value)

  /** Backend synchronization requires a signed-in account. */
  private def signedIn(user: AllUserInfo): AllUserInfo =
    user.copy(credentials = user.credentials.copy(signedBackendToken = Some(signed(user, s"${user.user.id}-token"))))

  /** Freeze both destination responses at a known point; no sleeps or scheduler assumptions. */
  private class ResponseGate {
    private val count = Var(0)
    private val reached = Promise[Unit]()
    private val released = Promise[Unit]()

    def arrived: Future[Unit] = reached.future

    def hold(): Future[Unit] = {
      count.update(_ + 1)
      if count.now() == 2 then reached.trySuccess(())
      released.future
    }

    def release(): Unit = {
      released.trySuccess(());
      ()
    }
  }

  private class Fixture {
    val requests = Var(Vector.empty[ExecutionCommand])
    val failBlobReads = Var(false)
    val failStores = Var(false)
    val afterStore = Var[() => Unit](() => ())
    val beforeResponse = Var[ExecutionCommand => Future[Unit]](_ => Future.unit)
    val authorization = Var(Vector.empty[(ExecutionCommand, String)])
    val elements = Seq(TextInteraction(ElementId("first")), TextInteraction(ElementId("second")))
    val user = signedIn(AllUserInfo.createNewUser("Student", "fixture@example.invalid", UserConfig(Seq(
      SyncInformation(defaultDatabase),
      SyncInformation(defaultBlobDatabase)), true)))
    val section = WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("fixture/section")), elements)
    val workbook = Workbook(WorkbookId("workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("fixture/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val info = FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python),
      Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)), Some(user),
      AllDisplayInfo(false, None), LanguageMapStorage.empty))
    val database = InMemoryHistoryDatabase()

    private def history(text: String, index: Int) = InteractionHistoryJson.fromHistory(TextInteractionFormat,
      InteractionHistory.empty(TextInteractionFormat).addEvent(
        AnswerChangedEvent[TextInteractionFormat.type](text, at.plusSeconds(index), UpdateImportance.MAJOR)))

    Seq(defaultDatabase.format, defaultBlobDatabase.format).foreach { format =>
      elements.zipWithIndex.foreach { (element, index) =>
        val key = info.homepageInfoNow().toContext.toSyncContext(element.keyForSerialization)
        database.rows.update(_ + ((format -> key) -> history(s"saved-$index", index)))
      }
    }

    def seed(context: UsageContext, text: String, timestamp: Instant): Unit = {
      val value = InteractionHistoryJson.fromHistory(TextInteractionFormat,
        InteractionHistory.empty(TextInteractionFormat).addEvent(
          AnswerChangedEvent[TextInteractionFormat.type](text, timestamp, UpdateImportance.MAJOR)))
      Seq(defaultDatabase.format, defaultBlobDatabase.format).foreach { format =>
        elements.foreach { element =>
          val key = context.toSyncContext(element.keyForSerialization)
          database.rows.update(_ + ((format -> key) -> value))
        }
      }
    }

    def anotherWorkbook(id: WorkbookId): (AllWorkbookInfo, Seq[TextInteraction]) = {
      // Deliberately reuse interaction IDs so the test must isolate the whole usage context.
      val interactions = Seq(TextInteraction(ElementId("first")), TextInteraction(ElementId("second")))
      val otherSection = section.copy(sectionContent = interactions)
      val other = workbook.copy(elementId = id, sections = Seq(otherSection))
      AllWorkbookInfo(other, WorkbookConfig(Some(otherSection)), Map.empty) -> interactions
    }

    private def response(command: ExecutionCommand): ExecutionClientResponse = {
      requests.update(_ :+ command)
      val now = Instant.now()
      val times = ExecutionClientResponseTimestamps(now, now, now)
      command.name match {
        case name if name == fetchHistoryInformationCommand.name =>
          val request = read[FetchHistoryInformationRequest](command.json)
          if failBlobReads.now() && request.databaseFormat == BlobFormat then
            ExecutionClientResponse.forError(times, SerializedException("blob destination offline"), command)
          else ExecutionClientResponse.forValue(times, database.fetch(request), command)
        case name if name == bulkStoreToDbCommand.name =>
          val request = read[BulkStoreToDbRequest](command.json)
          if failStores.now() then
            return ExecutionClientResponse.forError(times, SerializedException("retired write failed"), command)
          val stored = database.store(request.databaseFormat, request.entries.map(entry => entry.syncContext -> entry.history))
          afterStore.now()()
          ExecutionClientResponse.forValue(times, stored, command)
        case other => throw IllegalArgumentException(s"Unexpected request: $other")
      }
    }

    /** The decoded store and read requests recorded so far. */
    def storeRequests: Vector[BulkStoreToDbRequest] = requests.now().filter(_.name == bulkStoreToDbCommand.name)
      .map(command => read[BulkStoreToDbRequest](command.json))

    def fetchRequests: Vector[FetchHistoryInformationRequest] = requests.now().filter(_.name == fetchHistoryInformationCommand.name)
      .map(command => read[FetchHistoryInformationRequest](command.json))

    def withHttp[A](run: => Future[A]): Future[A] = {
      val oldFetch = global.selectDynamic("fetch")
      val oldCompression = global.selectDynamic("CompressionStream")
      val fetch: js.Function2[String, js.Dynamic, js.Promise[js.Dynamic]] = (_, init) => {
        val command = read[ExecutionCommand](init.body.asInstanceOf[String])
        authorization.update(_ :+ (command -> init.headers.selectDynamic("Authorization").asInstanceOf[String]))
        val text = write(response(command))
        beforeResponse.now()(command).map { _ =>
          val body: js.Function0[js.Promise[String]] = () => js.Promise.resolve(text)
          js.Dynamic.literal(status = 200, statusText = "OK", ok = true, text = body)
        }.toJSPromise
      }
      global.updateDynamic("CompressionStream")(js.undefined)
      global.updateDynamic("fetch")(fetch)
      Try(run).fold(Future.failed, identity).andThen { case _ =>
        global.updateDynamic("fetch")(oldFetch)
        global.updateDynamic("CompressionStream")(oldCompression)
      }
    }
  }

  /** Restored histories schedule their own stores after the current task; this lets them run and flushes them,
    * so later request windows hold only the requests a test causes.
    */
  private def settled(fixture: Fixture): Future[Unit] = {
    val due = Promise[Unit]()
    js.timers.setTimeout(0)(due.success(()))
    due.future.flatMap(_ => fixture.info.interactions.sync.storeAll(true))
  }

  /** Whether a read lists every stored event (start-up, full comparison) or only those stored since its cursor (poll). */
  private def lists(request: FetchHistoryInformationRequest): Boolean = request.request.queries.forall(_.isInstanceOf[HistoryQuery.AllKnown[?]])

  /** Whether a read asks only for the latest answers (start-up, before the listing). */
  private def readsLatest(request: FetchHistoryInformationRequest): Boolean = request.request.queries.forall(_.isInstanceOf[HistoryQuery.Latest[?]])

  private def polls(request: FetchHistoryInformationRequest): Boolean = request.request.queries.forall(_.isInstanceOf[HistoryQuery.StoredSince[?]])

  private def usages(request: FetchHistoryInformationRequest): Set[UsageContext] = request.request.keys.map(_.toUsageContext)

  /** Writes are confirmed only by reading them back: the periodic synchronization's next read. */
  private def synchronizedAndRead(fixture: Fixture): Future[Unit] =
    fixture.info.interactions.sync.ensureSynced().flatMap(_ => fixture.info.interactions.sync.fetchAll(true))

  test("one phase batches all interaction keys, and subsequent polls use inclusive incremental windows") {
    val fixture = new Fixture
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        val (latest, listings) = fixture.fetchRequests.partition(readsLatest)
        assertEquals(latest.size, 2, "the latest answers first, one request per destination")
        assertEquals(listings.size, 2)
        assert((latest ++ listings).forall(_.request.keys.size == 2))
        assert(listings.forall(lists))
        assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("saved-0", "saved-1"))
        fixture.requests.set(Vector.empty)
        fixture.info.interactions.sync.ensureSynced()
      }.flatMap { _ =>
        val reads = fixture.fetchRequests
        assertEquals(reads.size, 2)
        assert(reads.forall(polls))
        fixture.requests.set(Vector.empty)
        fixture.elements.zipWithIndex.foreach((element, index) => fixture.info.interactions.setStateFromUserInteraction(element, s"edited-$index", UpdateImportance.MAJOR))
        fixture.info.interactions.sync.storeAll(true)
      }.map { _ =>
        val writes = fixture.storeRequests
        assertEquals(writes.size, 2)
        assert(writes.forall(_.histories.size == 2))
      }
    }
  }

  test("an unavailable read destination does not block writes to a healthy destination") {
    val fixture = new Fixture
    fixture.failBlobReads.set(true)
    fixture.info.interactions.setStateFromUserInteraction(fixture.elements.head, "offline edit", UpdateImportance.MAJOR)
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().failed.map { _ =>
        val writes = fixture.storeRequests
        assert(writes.exists(request => request.databaseFormat == defaultDatabase.format &&
          request.histories.exists(_.typedAs(TextInteractionFormat).orFail.answerEvents.exists(_.newState == "offline edit"))))
        assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("offline edit", "saved-1"))
      }
    }
  }

  test("reopening a reused workbook for another user clears its answers and feedback ownership") {
    val fixture = new Fixture
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap(_ => settled(fixture)).flatMap { _ =>
        val previousFeedback = fixture.elements.map(fixture.info.interactions.feedback(_))
        val workbook = fixture.info.homepageInfoNow().workbookInfo
        fixture.info.state.switchWorkbook(None)
        val other = signedIn(AllUserInfo.createNewUser("Other student", "other@example.invalid", fixture.user.config))
        fixture.info.state.switchUser(Some(other))
        fixture.info.state.switchWorkbook(workbook)
        assert(fixture.elements.map(fixture.info.interactions.feedback(_)).zip(previousFeedback).forall((next, previous) => !(next eq previous)),
          "the previous user's feedback belongs to its own session")
        assertEquals(fixture.info.interactions.info.usageContext.userId, other.user.id)
        assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("", ""))
        fixture.requests.set(Vector.empty)
        fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "other's answer", UpdateImportance.MAJOR))
        fixture.info.interactions.sync.storeAll(true).map { _ =>
          val writes = fixture.storeRequests
          assert(writes.nonEmpty)
          assert(writes.flatMap(_.syncContexts).forall(_.userId == other.user.id))
          assert(writes.flatMap(_.histories).forall(_.typedAs(TextInteractionFormat).orFail.answerEvents.forall(_.newState == "other's answer")))
        }
      }
    }
  }

  test("resetting all answers records each default as a new answer, keeps the histories and deletes nothing") {
    val fixture = new Fixture
    fixture.withHttp {
      fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "an answer", UpdateImportance.MAJOR))
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        val before = fixture.elements.map(fixture.info.interactions.currentHistory(_).answerEvents.size)
        fixture.info.interactions.resetAllToDefaults()
        assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), fixture.elements.map(_.defaultValue))
        assertEquals(fixture.elements.map(fixture.info.interactions.currentHistory(_).answerEvents.size), before.map(_ + 1))
        // The defaults are scheduled like other answers; send them now, so no store outlives the test.
        fixture.info.interactions.sync.sendPending()
        fixture.info.interactions.sync.ensureSynced().map { _ =>
          assert(fixture.storeRequests.nonEmpty, "the defaults are stored like any answer")
          assertEquals(fixture.requests.now().count(_.name == deleteHistoryEventsCommand.name), 0, "nothing is deleted")
        }
      }
    }
  }

  test("leaving a workbook flushes its queued writes instead of abandoning the old handlers") {
    val fixture = new Fixture
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        fixture.requests.set(Vector.empty)
        val remaining = Var(2)
        val finished = Promise[Unit]()
        fixture.afterStore.set(() => {
          remaining.update(_ - 1)
          if remaining.now() == 0 then finished.trySuccess(())
        })
        fixture.elements.foreach(element => fixture.info.interactions.setStateFromUserInteraction(element, "last edit before navigation", UpdateImportance.MAJOR))
        assert(!finished.isCompleted)
        fixture.info.state.switchWorkbook(None)
        finished.future.map { _ =>
          val writes = fixture.storeRequests
          assertEquals(writes.size, 2)
          assert(writes.forall(_.histories.size == 2))
        }
      }
    }
  }

  /** Each event as a closing page fires it: `visibilitychange` at the document, bubbling to the window, then `pagehide`. */
  for (target, kind) <- List((() => dom.document, "visibilitychange"), (() => dom.window, "pagehide")) do
    test(s"$kind sends edits at once whose stores are only scheduled and buffered") {
      val fixture = new Fixture
      fixture.withHttp {
        fixture.info.interactions.sync.ensureSynced().flatMap(_ => settled(fixture)).flatMap { _ =>
          val written = Promise[Unit]()
          fixture.afterStore.set(() => written.trySuccess(()))
          fixture.elements.foreach(element => fixture.info.interactions.setStateFromUserInteraction(element, s"typed before $kind", UpdateImportance.MAJOR))
          // The buffered destinations would hold these writes for 30 seconds.
          target().dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.Event)(kind,
            js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
          written.future.map { _ =>
            val writes = fixture.storeRequests
            assert(writes.exists(_.histories.exists(_.typedAs(TextInteractionFormat).orFail.answerEvents.exists(_.newState == s"typed before $kind"))))
          }
        }
      }
    }

  test("at the databases a temporary answer stays unsynced until an explicit sync commits, writes and reads it") {
    val fixture = new Fixture
    val owner = new ManualOwner
    val databasesOnly = fixture.user.config.copy(syncDestinations = Seq(
      SyncInformation(defaultDatabase), SyncInformation(defaultBlobDatabase)))
    fixture.info.state.switchUser(Some(fixture.user.copy(config = databasesOnly)))

    def written(answer: String) = fixture.storeRequests.flatMap(_.histories)
      .exists(_.typedAs(TextInteractionFormat).orFail.answerEvents.exists(_.newState == answer))

    fixture.withHttp {
      synchronizedAndRead(fixture).flatMap(_ => settled(fixture)).flatMap { _ =>
        val summary = fixture.info.reporters.reportersFor(fixture.elements.head).sync.report.observe(using owner)
        fixture.info.interactions.setStateFromUserInteraction(fixture.elements.head, "half-typed", UpdateImportance.TEMPORARY)
        settled(fixture).flatMap(_ => fixture.info.interactions.sync.fetchAll(true)).flatMap { _ =>
          assert(!written("half-typed"), "a temporary answer is not sent to the databases")
          assertEquals(summary.now().confirmed, 0, "the latest answer is not synchronized")
          fixture.info.interactions.commitCurrentState(fixture.elements.head)
          fixture.info.interactions.sync.synchronize(fixture.elements.head)
        }.map { _ =>
          assert(written("half-typed"))
          assertEquals(fixture.info.interactions.currentHistory(fixture.elements.head).latestAnswer.map(_.updateImportance), Some(UpdateImportance.MAJOR))
          assertEquals(summary.now().confirmed, 2)
        }
      }.andThen { case _ => owner.killSubscriptions() }
    }
  }

  test("an edit inside an Airstream transaction stores its new history at both destinations") {
    val fixture = new Fixture
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap(_ => settled(fixture)).flatMap { _ =>
        val owner = new ManualOwner
        val editing = Var(0)
        val finished = Promise[Unit]()
        editing.signal.changes.foreach { _ =>
          fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "transaction edit", UpdateImportance.MAJOR))
          fixture.info.interactions.sync.storeAll(true).onComplete(finished.tryComplete)
        }(using owner)
        fixture.requests.set(Vector.empty)
        editing.set(1)
        finished.future.map { _ =>
          val writes = fixture.storeRequests
          assertEquals(writes.size, 2)
          assert(writes.forall(_.histories.forall(_.typedAs(TextInteractionFormat).orFail.answerEvents.exists(_.newState == "transaction edit"))))
        }.andThen { case _ => owner.killSubscriptions() }
      }
    }
  }

  /** Event ids each destination format received for each interaction key, from the recorded store commands. */
  private def sentEventIds(fixture: Fixture): Map[(DatabaseHistoryFormat, String), Set[EventId]] =
    fixture.storeRequests
      .flatMap(request => request.syncContexts.zip(request.histories).map((key, history) =>
        (request.databaseFormat, key.keyForSerialisation) -> history.typedAs(TextInteractionFormat).orFail.events.values.map(_.eventId)))
      .groupMapReduce(_._1)(_._2)(_ ++ _)

  /** Event ids each destination format holds for each interaction key. */
  private def heldEventIds(fixture: Fixture): Map[(DatabaseHistoryFormat, String), Set[EventId]] =
    fixture.database.rows.now().map { case ((format, key), history) =>
      (format, key.keyForSerialisation) -> history.typedAs(TextInteractionFormat).orFail.events.values.map(_.eventId)
    }

  /** Every event of every local history, as each destination's strategy selects it, was either sent to that
    * destination in some store command or already held there (it was fetched from it) before the commands.
    */
  private def assertEveryLocalEventSent(fixture: Fixture, heldBefore: Map[(DatabaseHistoryFormat, String), Set[EventId]]): Unit = {
    val sent = sentEventIds(fixture)
    for
      information <- fixture.user.config.syncDestinations
      element <- fixture.elements
    do {
      val format = information.syncDestination.asInstanceOf[SyncDestinationBasedOnHistoryDatabase].format
      val key = element.keyForSerialization
      val local = fixture.info.interactions.currentHistory(element).cleanWithStrategy(information.strategy).events.values
      val known = sent.getOrElse(format -> key, Set.empty) ++ heldBefore.getOrElse(format -> key, Set.empty)
      val missing = local.filterNot(event => known.contains(event.eventId))
      assertEquals(missing.map(event => (event.eventId, event.updateImportance)), Set.empty, s"$format $key")
    }
  }

  test("every event of every local history reaches at least one store command of each destination") {
    val fixture = new Fixture
    fixture.withHttp {
      val heldBefore = heldEventIds(fixture)
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        val context = fixture.info.workbookContextInformation
        for
          (element, index) <- fixture.elements.zipWithIndex
          (value, importance) <- List("draft" -> UpdateImportance.MINOR, "typing" -> UpdateImportance.TEMPORARY,
            "submitted" -> UpdateImportance.MAJOR, "revised" -> UpdateImportance.MINOR)
        do fixture.info.interactions.setStateFromUserInteraction(element, s"$value-$index", importance)
        fixture.info.interactions.sync.storeAll(true)
      }.map { _ =>
        assertEveryLocalEventSent(fixture, heldBefore)
        assert(fixture.elements.forall(fixture.info.interactions.currentHistory(_).answerEvents.exists(_.newState.startsWith("revised"))))
      }
    }
  }

  test("an edit made while a store is in flight is sent by a later store command") {
    val fixture = new Fixture
    val gate = Promise[Unit]()
    fixture.withHttp {
      val heldBefore = heldEventIds(fixture)
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        val context = fixture.info.workbookContextInformation
        fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "before", UpdateImportance.MAJOR))
        fixture.beforeResponse.set(command => if command.name == bulkStoreToDbCommand.name then gate.future else Future.unit)
        val first = fixture.info.interactions.sync.storeAll(true)
        fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "during", UpdateImportance.MAJOR))
        gate.success(())
        first.flatMap { _ =>
          fixture.beforeResponse.set(_ => Future.unit)
          fixture.info.interactions.sync.storeAll(true)
        }
      }.map(_ => assertEveryLocalEventSent(fixture, heldBefore))
    }
  }

  test("answers restored from a session file are sent to every destination") {
    val fixture = new Fixture
    fixture.withHttp {
      val heldBefore = heldEventIds(fixture)
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        // The same workbook in the session's own page (without destinations), answered there.
        val (studied, answered) = fixture.anotherWorkbook(fixture.workbook.workbookId)
        val sessionPage = FullInfo(fixture.info.homepageInfoNow().copy(workbookInfo = Some(studied),
          userInfo = Some(fixture.user.copy(config = fixture.user.config.copy(syncDestinations = Nil)))))
        answered.zipWithIndex.foreach((interaction, index) => sessionPage.interactions.setStateFromUserInteraction(interaction, s"from the session $index", UpdateImportance.MAJOR))
        val session = sessionPage.homepageInfoNow().toSessionData(sessionPage.interactions.info).get
        val sessionEvents = answered.map(sessionPage.interactions.currentHistory(_).events.values.map(_.eventId)).reduce(_ ++ _)
        sessionPage.release()
        fixture.info.userSessionControl.continueWithSession(session).flatMap(_ => fixture.info.interactions.sync.storeAll(true)).map { _ =>
          assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("from the session 0", "from the session 1"))
          assertEveryLocalEventSent(fixture, heldBefore)
          val sent = sentEventIds(fixture)
          List(defaultDatabase.format, defaultBlobDatabase.format).foreach { format =>
            val received = fixture.elements.flatMap(element => sent.getOrElse(format -> element.keyForSerialization, Set.empty)).toSet
            assert(sessionEvents.subsetOf(received), s"$format received the session's answers")
          }
        }
      }
    }
  }

  test("a replacement binding syncs before the old read completes, retaining each user's credentials") {
    val fixture = new Fixture
    val oldToken = signed(fixture.user, "old-session")
    fixture.info.state.switchUser(Some(fixture.user.copy(credentials = UserCredentials(signedBackendToken = Some(oldToken)))))
    val oldRead = Promise[Unit]()
    val release = Promise[Unit]()
    fixture.beforeResponse.set(command => {
      if command.name == fetchHistoryInformationCommand.name && usages(read[FetchHistoryInformationRequest](command.json)).exists(_.userId == fixture.user.user.id) then {
        oldRead.trySuccess(())
        release.future
      } else Future.unit
    })
    fixture.withHttp {
      fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "old user's answer", UpdateImportance.MAJOR))
      val departing = fixture.info.interactions.sync.ensureSynced().transform(result => Success(result))
      oldRead.future.flatMap { _ =>
        val other = AllUserInfo.createNewUser("Next user", "replacement@example.invalid", fixture.user.config)
        val newToken = signed(other, "new-session")
        fixture.info.userSessionControl.changeUser(Some(other.copy(credentials = UserCredentials(signedBackendToken = Some(newToken))))).flatMap { _ =>
          fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "new user's answer", UpdateImportance.MAJOR))
          fixture.info.interactions.sync.ensureSynced()
        }.flatMap { _ =>
          assert(departing.value.forall(_.get.isFailure))
          assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("new user's answer", "new user's answer"))
          val replacementHistory = fixture.elements.map(fixture.info.interactions.currentHistory(_))
          release.success(())
          departing.map { _ =>
            assertEquals(fixture.elements.map(fixture.info.interactions.currentHistory(_)), replacementHistory)
            assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq("new user's answer", "new user's answer"))
            val writes = fixture.authorization.now().collect { case (command, token) if command.name == bulkStoreToDbCommand.name =>
              read[BulkStoreToDbRequest](command.json) -> token
            }
            val oldWrites = writes.filter(_._1.syncContexts.forall(_.userId == fixture.user.user.id))
            val newWrites = writes.filter(_._1.syncContexts.forall(_.userId == other.user.id))
            assert(oldWrites.nonEmpty && newWrites.nonEmpty)
            assert(oldWrites.forall(_._2 == oldToken.toJson))
            assert(newWrites.forall(_._2 == newToken.toJson))
            assert(oldWrites.flatMap(_._1.histories).forall(_.typedAs(TextInteractionFormat).orFail.answerEvents.forall(_.newState != "new user's answer")))
          }
        }
      }.andThen { case _ => release.trySuccess(()) }
    }
  }

  test("workbook switching isolates colliding interaction IDs and ignores a detached read") {
    val fixture = new Fixture
    val gate = new ResponseGate
    val original = fixture.info.homepageInfoNow().toContext
    fixture.seed(original, "late original workbook", Instant.now().plus(Duration.ofDays(1)))
    fixture.beforeResponse.set(command =>
      if command.name == fetchHistoryInformationCommand.name && usages(read[FetchHistoryInformationRequest](command.json)).contains(original) then gate.hold()
      else Future.unit)
    fixture.withHttp {
      val detached = fixture.info.interactions.sync.fetchAll(true).transform(result => Success(result))
      gate.arrived.flatMap { _ =>
        val (other, interactions) = fixture.anotherWorkbook(WorkbookId("other-workbook"))
        assertEquals(interactions.map(_.elementId), fixture.elements.map(_.elementId))
        val context = original.copy(scenarioId = Some(other.loadedWorkbook.workbookId))
        fixture.seed(context, "current workbook", Instant.now().plus(Duration.ofDays(2)))
        fixture.info.state.switchWorkbook(Some(other))
        // An older edit in the new workbook: it must be written there, while the newer saved answer stays current.
        fixture.info.interactions.setStateFromUserInteraction(interactions.head, "older edit", UpdateImportance.MAJOR,
          Instant.now())
        fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
          val current = interactions.map(fixture.info.interactions.currentHistory(_))
          assertEquals(interactions.map(fixture.info.interactions.currentValue(_)), Seq.fill(2)("current workbook"))
          gate.release()
          detached.map { _ =>
            assert(fixture.elements.forall(!fixture.info.interactions.info.contains(_)), "the closed workbook's answers are not on the page")
            assertEquals(interactions.map(fixture.info.interactions.currentHistory(_)), current)
            // Only this fixture's user: a previous test's late writes of its own users may still arrive.
            val writes = fixture.storeRequests.flatMap(_.entries).map(entry => entry.syncContext -> entry.history)
              .filter(_._1.toUsageContext.userId == original.userId)
            assert(writes.exists(_._1.toUsageContext == context))
            // The detached binding may finish its own pending stores, but never with the detached read's answers.
            assert(writes.forall((key, history) => key.toUsageContext == context ||
              key.toUsageContext == original && !history.typedAs(TextInteractionFormat).orFail.answerEvents.exists(_.newState == "late original workbook")))
          }
        }
      }.andThen { case _ => gate.release() }
    }
  }

  Seq(false, true).foreach { retiredReadFails =>
    test(s"A to B to A isolates the first binding when its response fails=$retiredReadFails") {
      val fixture = new Fixture
      val gate = new ResponseGate
      fixture.failBlobReads.set(retiredReadFails)
      val holding = Var(true)
      val context = fixture.info.homepageInfoNow().toContext
      fixture.seed(context, "first binding only", Instant.now().plus(Duration.ofDays(1)))
      fixture.beforeResponse.set(command =>
        if holding.now() && command.name == fetchHistoryInformationCommand.name then gate.hold() else Future.unit)
      fixture.withHttp {
        val firstRead = fixture.info.interactions.sync.fetchAll(true).transform(result => Success(result))
        gate.arrived.flatMap { _ =>
          holding.set(false)
          fixture.failBlobReads.set(false)
          val original = fixture.info.homepageInfoNow().workbookInfo
          val (other, _) = fixture.anotherWorkbook(WorkbookId("intermediate-workbook"))
          fixture.info.state.switchWorkbook(Some(other))
          // Another client has reset/replaced the remote history while the first response is in flight.
          fixture.seed(context, "replacement binding only", Instant.now().plus(Duration.ofDays(2)))
          fixture.info.state.switchWorkbook(original)
          fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
            val current = fixture.elements.map(fixture.info.interactions.currentHistory(_))
            assert(current.forall(_.answerEvents.forall(_.newState != "first binding only")))
            gate.release()
            firstRead.map { outcome =>
              if retiredReadFails then assert(outcome.isFailure)
              assertEquals(fixture.elements.map(fixture.info.interactions.currentHistory(_)), current)
            }
          }
        }.andThen { case _ => gate.release() }
      }
    }
  }

  Seq(false, true).foreach { retiredFails =>
    test(s"same-user credential replacement isolates write confirmations when the retired write fails=$retiredFails") {
      val fixture = new Fixture
      val oldGate = new ResponseGate
      val newGate = new ResponseGate
      val oldToken = signed(fixture.user, "old-credentials")
      val newToken = signed(fixture.user, "new-credentials")
      val oldDatabase = DatabaseConfigWithCredentials("mysql", "localhost", "3306", "old_database", "test", "old-password")
      val newDatabase = oldDatabase.copy(database = "new_database", password = "new-password")
      fixture.info.state.switchUser(Some(fixture.user.copy(credentials =
        UserCredentials(signedBackendToken = Some(oldToken), databaseConfig = Some(oldDatabase)))))
      val owner = new ManualOwner
      fixture.withHttp {
        fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
          fixture.authorization.set(Vector.empty)
          fixture.beforeResponse.set(command =>
            if command.name == bulkStoreToDbCommand.name then {
              val request = read[BulkStoreToDbRequest](command.json)
              if request.databaseConfig == oldDatabase then oldGate.hold() else newGate.hold()
            } else Future.unit)
          fixture.failStores.set(retiredFails)
          fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "retiring edit", UpdateImportance.MAJOR))
          val retired = fixture.info.interactions.sync.storeAll(true).transform(result => Success(result))
          oldGate.arrived.flatMap { _ =>
            fixture.failStores.set(false)
            fixture.info.state.switchUser(Some(fixture.user.copy(credentials =
              UserCredentials(signedBackendToken = Some(newToken), databaseConfig = Some(newDatabase)))))
            // A successful retired acknowledgement carries the exact same latest event:
            // it must not confirm that event in the replacement database.
            val replacementAnswer = if retiredFails then "replacement edit" else "retiring edit"
            fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, replacementAnswer, UpdateImportance.MAJOR))
            val report = fixture.info.interactions.reportSignal(fixture.elements.head).observe(using owner)
            val sharedReporter = fixture.info.reporters.reportersFor(fixture.elements.head).sync
            val summary = sharedReporter.report.observe(using owner)
            val replacement = fixture.info.interactions.sync.storeAll(true)
            newGate.arrived.flatMap { _ =>
              assert(!replacement.isCompleted)
              assertEquals(report.now().destinationsWithSufficientWrites.size, 0)
              assertEquals(summary.now().confirmed, 0)
              oldGate.release()
              retired.flatMap { result =>
                if retiredFails then assert(result.isFailure)
                assert(!replacement.isCompleted)
                assertEquals(report.now().destinationsWithSufficientWrites.size, 0)
                assertEquals(summary.now().confirmed, 0)
                newGate.release()
                replacement.flatMap { _ =>
                  assertEquals(report.now().destinationsWithSufficientWrites.size, 2, "the replacement's own acknowledgments confirm")
                  fixture.info.interactions.sync.fetchAll(true)
                }.map { _ =>
                  assertEquals(report.now().destinationsWithSufficientWrites.size, 2)
                  assertEquals(summary.now().confirmed, 2)
                  assertEquals(fixture.elements.map(fixture.info.interactions.currentValue(_)), Seq.fill(2)(replacementAnswer))
                  val writes = fixture.authorization.now().collect { case (command, token) if command.name == bulkStoreToDbCommand.name =>
                    read[BulkStoreToDbRequest](command.json) -> token
                  }
                  assert(writes.filter(_._1.databaseConfig == oldDatabase).forall(_._2 == oldToken.toJson))
                  assert(writes.filter(_._1.databaseConfig == newDatabase).forall(_._2 == newToken.toJson))
                  if !retiredFails then {
                    def latest(database: DatabaseConfigWithCredentials) = writes.filter(_._1.databaseConfig == database)
                      .flatMap(_._1.histories).flatMap(_.typedAs(TextInteractionFormat).orFail.latestAnswerEvents).toSet

                    assertEquals(latest(oldDatabase), latest(newDatabase))
                  }
                }
              }
            }
          }
        }.andThen { case _ => oldGate.release(); newGate.release(); owner.killSubscriptions() }
      }
    }
  }

  test("a user and a workbook switch made in one Airstream transaction bind the answers of the final page") {
    val fixture = new Fixture
    val (other, interactions) = fixture.anotherWorkbook(WorkbookId("transaction-workbook"))
    val next = signedIn(AllUserInfo.createNewUser("Next user", "transaction@example.invalid", fixture.user.config))
    val trigger = Var(0)
    val owner = new ManualOwner
    trigger.signal.changes.foreach { _ =>
      fixture.info.state.switchUser(Some(next))
      fixture.info.state.switchWorkbook(Some(other))
    }(using owner)
    fixture.withHttp {
      trigger.set(1)
      val answers = fixture.info.interactions.info
      assertEquals(answers.usageContext, fixture.info.homepageInfoNow().toContext)
      assertEquals((answers.usageContext.userId, answers.usageContext.scenarioId), (next.user.id, Some(other.loadedWorkbook.workbookId)))
      assert(interactions.forall(answers.contains) && fixture.elements.forall(!answers.contains(_)))
      fixture.info.interactions.sync.ensureSynced().map { _ =>
        assert(fixture.fetchRequests.forall(usages(_).forall(_.userId == next.user.id)) || fixture.fetchRequests.isEmpty)
      }.andThen { case _ => owner.killSubscriptions() }
    }
  }

  test("workbook selection from an Airstream observer starts reads for the replacement binding") {
    val fixture = new Fixture
    val gate = new ResponseGate
    val owner = new ManualOwner
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap { _ =>
        val (other, interactions) = fixture.anotherWorkbook(WorkbookId("selected-workbook"))
        val context = fixture.info.homepageInfoNow().toContext.copy(scenarioId = Some(other.loadedWorkbook.workbookId))
        fixture.seed(context, "selected workbook", Instant.now().plus(Duration.ofDays(1)))
        fixture.beforeResponse.set(command =>
          if command.name == fetchHistoryInformationCommand.name && usages(read[FetchHistoryInformationRequest](command.json)).contains(context) then gate.hold()
          else Future.unit)
        val select = Var(false)
        select.signal.changes.foreach(_ => fixture.info.workbookNavigationControl.changeWorkbook(Some(other)))(using owner)
        fixture.requests.set(Vector.empty)
        select.set(true)
        // Await the navigation's own reads before making any explicit request for the new binding.
        gate.arrived.flatMap { _ =>
          val reads = fixture.fetchRequests
          assertEquals(reads.size, 2)
          assert(reads.forall(usages(_) == Set(context)))
          gate.release()
          fixture.info.interactions.sync.ensureSynced().map { _ =>
            assertEquals(interactions.map(fixture.info.interactions.currentValue(_)), Seq.fill(2)("selected workbook"))
          }
        }
      }.andThen { case _ => gate.release(); owner.killSubscriptions() }
    }
  }

  test("changing configured destinations replaces the cache without inheriting old cursors or removed locations") {
    val fixture = new Fixture
    val owner = new ManualOwner
    fixture.withHttp {
      fixture.info.interactions.sync.ensureSynced().flatMap(_ => settled(fixture)).flatMap { _ =>
        val onlyRelational = fixture.user.config.copy(syncDestinations = Seq(
          SyncInformation(defaultDatabase)))
        fixture.requests.set(Vector.empty)
        // The switch reads and writes everything once the edits made with it have been applied.
        val switched = fixture.info.state.switchUser(Some(fixture.user.copy(config = onlyRelational)))
        fixture.elements.foreach(fixture.info.interactions.setStateFromUserInteraction(_, "after destination change", UpdateImportance.MAJOR))
        val report = fixture.info.interactions.reportSignal(fixture.elements.head).observe(using owner)
        val sharedReporter = fixture.info.reporters.reportersFor(fixture.elements.head).sync
        val summary = sharedReporter.report.observe(using owner)
        switched.flatMap { _ =>
          val reads = fixture.fetchRequests.filterNot(readsLatest)
          val writes = fixture.storeRequests
          assertEquals(reads.size, 1)
          assertEquals(reads.head.databaseFormat, defaultDatabase.format)
          assert(lists(reads.head))
          assertEquals(writes.size, 1)
          assertEquals(writes.head.databaseFormat, defaultDatabase.format)
          assertEquals(report.now().allSyncDestinations.size, 1)
          assertEquals(summary.now().total, 1)
          fixture.info.interactions.sync.fetchAll(true)
        }.map { _ =>
          assertEquals(report.now().destinationsWithSufficientWrites.size, 1)
          assertEquals(summary.now().confirmed, 1)
        }
      }.andThen { case _ => owner.killSubscriptions() }
    }
  }

  test("language and display changes preserve the binding's cursor and confirmations") {
    val fixture = new Fixture
    val owner = new ManualOwner
    fixture.withHttp {
      synchronizedAndRead(fixture).flatMap { _ =>
        val report = fixture.info.interactions.reportSignal(fixture.elements.head).observe(using owner)
        val sharedReporter = fixture.info.reporters.reportersFor(fixture.elements.head).sync
        val summary = sharedReporter.report.observe(using owner)
        assertEquals(report.now().destinationsWithSufficientWrites.size, 2)
        assertEquals(summary.now().confirmed, 2)
        fixture.requests.set(Vector.empty)
        fixture.info.displayControl.changeHumanLanguage(AppLanguage.German)
        fixture.info.homepage.updateDisplay(_.copy(sectionGraphHidden = true))
        assertEquals(report.now().destinationsWithSufficientWrites.size, 2)
        assertEquals(summary.now().confirmed, 2)
        fixture.info.interactions.sync.ensureSynced().map { _ =>
          val reads = fixture.fetchRequests
          assertEquals(reads.size, 2)
          assert(reads.forall(polls))
          assert(!fixture.requests.now().exists(_.name == bulkStoreToDbCommand.name))
        }
      }.andThen { case _ => owner.killSubscriptions() }
    }
  }

  test("the answers carry the execution context of their connection; new credentials keep the session") {
    val fixture = new Fixture

    def answers = fixture.info.interactions.info

    val session = answers.session
    assertEquals(answers.connection.execution.llmConfiguration, None)
    val llm = LlmConfiguration("http://localhost:1234/v1/chat/completions", "local-model", None, Some(100))
    fixture.info.state.switchUser(Some(fixture.user.copy(credentials =
      fixture.user.credentials.copy(llmApiConfig = Some(llm)))))
    assertEquals(answers.session, session, "the sync context is unchanged")
    assertEquals(answers.connection.execution.llmConfiguration, Some(llm))
  }
}
