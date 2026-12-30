package it.evadid.server.share

import it.evadid.server.BlockingExecution
import it.evadid.server.account.AccountRows
import it.evadid.server.database.Database
import it.evadid.server.database.history.HistoryDatabase
import it.evadid.workbook.session.share.WorkbookShare
import it.evadid.workbook.session.share.WorkbookShareCommands.*
import it.evadid.workbook.session.user.{User, UserId}
import it.evadid.workbook.sync.{Application, EventSyncStrategy, SyncContext}
import it.evadid.workbook.sync.SQLCommands.FetchHistoryInformationRequest
import it.evadid.workbook.sync.destination.{BackendDatabase, DatabaseConfigWithCredentials, DatabaseHistoryFormat}
import it.evadid.workbook.sync.model.HistoryInformation
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest}
import it.evadid.core.util.logging.Logger

import java.time.Instant
import scala.concurrent.Future

/** The handlers of [[it.evadid.workbook.session.share.WorkbookShareCommands]] on the backend database; `account` is
  * the signed-in account. Answers are read from the backend's relational layout, the default server destination.
  */
final class WorkbookShares(database: => DatabaseConfigWithCredentials, histories: HistoryDatabase) {

  private def withRows[A](logger: Logger)(operation: (AccountRows, WorkbookShareRows) => A): Future[A] = BlockingExecution {
    Database.withConnection(database, "executing workbook share request", logger)(connection =>
      operation(AccountRows(connection, logger), WorkbookShareRows(connection, logger)))
  }

  /** Shares with the account whose mail address or, failing that, user ID is the request's teacher; only a confirmed
    * teacher other than the learner receives shares.
    */
  def share(request: ShareRequest, account: User, logger: Logger): Future[ShareOutcome] = withRows(logger) { (accounts, shares) =>
    val named = request.teacher.trim
    accounts.findUserWithMail(named).orElse(accounts.readUserInfoFromDb(UserId(named))) match {
      case None => ShareOutcome.UnknownAccount
      case Some(found) if found.user.id == account.id => ShareOutcome.OwnAccount
      case Some(found) if !found.teacherVerified => ShareOutcome.NotATeacher
      // The share reads back without its accounts only when one of them was deleted meanwhile.
      case Some(found) => shares.insert(request.workbookId, account.id, found.user.id, Instant.now())
        .fold(ShareOutcome.UnknownAccount)(ShareOutcome.Shared(_))
    }
  }

  def list(account: User, logger: Logger): Future[Seq[WorkbookShare]] =
    withRows(logger)((_, shares) => shares.ofStudent(account.id))

  def revoke(request: RevokeRequest, account: User, logger: Logger): Future[Boolean] =
    withRows(logger)((_, shares) => shares.delete(request.workbookId, account.id, request.teacher))

  /** The shares of the workbook with `account` and the learners' latest answers; a teacher no longer confirmed reads
    * nothing.
    */
  def classAnswers(request: ClassRequest, account: User, logger: Logger): Future[ClassAnswers] = withRows(logger) { (accounts, shares) =>
    if accounts.readUserInfoFromDb(account.id).exists(_.teacherVerified) then shares.ofTeacher(account.id, request.workbookId) else Nil
  }.map { found =>
    val keys = for {
      share <- found
      key <- request.keys
    } yield SyncContext(Application.Edusquirrel, Some(request.workbookId), share.student.id, key)
    val latest = if keys.isEmpty then HistoryInformation.empty else {
      val fetch = FetchHistoryInformationRequest(HistoryRequest(Seq(HistoryQuery.Latest(keys.toSet)), Map.empty),
        EventSyncStrategy.SYNC_SETTLED, BackendDatabase, DatabaseHistoryFormat.RelationalFormat)
      histories.run(fetch, logger)(_.fetch(fetch))
    }
    ClassAnswers(found, latest)
  }(using BlockingExecution.context)
}
