package it.evadid.server.commands

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.session.user.User
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.workbook.session.SubmissionCommands.submitSessionCommand
import it.evadid.workbook.interactions.sql.SqlEditorCommands
import munit.FunSuite
import java.net.InetAddress
import java.time.Instant
import scala.concurrent.Future
import scala.util.Try
import it.evadid.server.TestServerConfig
import it.evadid.server.database.schema.SchemaValidation
import it.evadid.server.account.SignedTokens

class CommandAccessSpec extends FunSuite {

  import CommandAccess.*

  private val owner = User("Owner", UserId("owner"), "owner@example.org")
  private val other = User("Other", UserId("other"), "other@example.org")

  test("record and mail rules admit only the signed-in owner of every addressed record") {
    val records = OwnRecords[Seq[UserId]](identity)
    assert(records.allows(Seq(owner.id, owner.id), Some(owner)))
    assert(!records.allows(Seq(owner.id, other.id), Some(owner)))
    assert(!records.allows(Seq(owner.id), None))
    val mail = OwnMail[String](identity)
    assert(mail.allows(owner.mail, Some(owner)))
    assert(!mail.allows(owner.mail, Some(other)))
    assert(SignedIn.allows((), Some(other)) && !SignedIn.allows((), None))
    assert(Public.allows((), None))
  }

  test("history reads and deletions admit only the owner of every context they address, in any query") {
    import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
    import it.evadid.workbook.sync.SQLCommands.{DbRequest, DeleteHistoryEventsRequest, FetchHistoryInformationRequest}
    import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
    import it.evadid.workbook.history.events.EventId
    import it.evadid.workbook.sync.{EventSyncStrategy, UsageContext}
    val rule = OwnRecords[DbRequest](_.ownerUserIds)

    def context(user: User) = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), user.id).toSyncContext("answer")

    val event = EventId("00000000-0000-4000-8000-000000000001")

    def requests(user: User): Seq[DbRequest] = Seq(
      HistoryQuery.AllKnown(Set(context(user))),
      HistoryQuery.StoredSince(Map(context(user) -> RemoteCursor("1"))),
      HistoryQuery.Details(Map(context(user) -> Set(event)))
    ).map(query => FetchHistoryInformationRequest(HistoryRequest(Seq(HistoryQuery.AllKnown(Set(context(owner)).filter(_ => user == other)), query),
      Map.empty), EventSyncStrategy.SYNC_EVERYTHING, BackendDatabase, DatabaseHistoryFormat.RelationalFormat)) :+
      DeleteHistoryEventsRequest(Map(context(owner) -> Set(event), context(user) -> Set(event)), BackendDatabase, DatabaseHistoryFormat.RelationalFormat)

    requests(owner).foreach(request => assert(rule.allows(request, Some(owner)), request.toString))
    // Each request below also addresses a context of the owner's: one foreign context refuses all of it.
    requests(other).foreach(request => assert(!rule.allows(request, Some(owner)) && !rule.allows(request, None), request.toString))
  }

  test("a handler's rule must match its command's login declaration, and only public handlers serve anonymous requests") {
    val anonymous = RequestContext(Instant.now(), InetAddress.getLoopbackAddress, None)
    val submit = Handler(submitSessionCommand, Public, (_, _, _) => Future.never)
    assert(submit.availableTo(anonymous))
    val editor = Handler(SqlEditorCommands.execute, SignedIn, (_, _, _) => Future.never)
    assert(!editor.availableTo(anonymous))
    assert(editor.availableTo(anonymous.copy(user = Some(owner))))
    intercept[IllegalArgumentException](Handler(SqlEditorCommands.execute, Public, (_, _, _) => Future.never))
    intercept[IllegalArgumentException](Handler(submitSessionCommand, SignedIn, (_, _, _) => Future.never))
    val unlisted = ExecutionCommandFactory[String, String]("fixture", requiresLogin = true)
    intercept[IllegalArgumentException](Handler(unlisted, Public, (_, _, _) => Future.never))
  }

  test("every backend handler declares a rule consistent with its command") {
    // Each Handler checks its rule against its command when it is built, so building all of them is the check.
    val built = Try(BackendCommandHandler(TestServerConfig(), SignedTokens("secret"), SchemaValidation()))
    assert(built.isSuccess, built.failed.map(_.getMessage).getOrElse(""))
  }
}
