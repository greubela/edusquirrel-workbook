package it.evadid.homepage.control.change

import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.abstractions.{WorkbookId, WorkbookLabel}
import it.evadid.workbook.session.share.WorkbookShare
import it.evadid.workbook.session.share.WorkbookShareCommands.*
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken

import scala.concurrent.{ExecutionContext, Future}

/** Sends the signed-in account's [[WorkbookShare]] commands to the backend (docs/architecture/workbook-shares.md).
  * Without a login token every call fails with `login/errorLogin`; a refused share fails with its reason's label.
  */
final class WorkbookShareControl(fullInfo: FullInfo) {
  private given ExecutionContext = ExecutionContext.global

  private def signedIn[A](send: SignedToken => Future[A]): Future[A] =
    fullInfo.current.userInfo.flatMap(_.credentials.signedBackendToken)
      .fold(Future.failed(AuthenticationFailure("login/errorLogin")))(send)

  private def backend(token: SignedToken) = fullInfo.defaults.backendExecutorWithCredentials(Some(token))

  /** Shares `workbookId` with the account whose mail address or user ID is `teacher`. */
  def share(workbookId: WorkbookId, teacher: String): Future[WorkbookShare] =
    if teacher.trim.isEmpty then Future.failed(AuthenticationFailure(WorkbookLabel.Share("TeacherRequired").fullId))
    else signedIn(token => shareCommand.sendCommandTo(backend(token), ShareRequest(workbookId, teacher.trim)).flatMap(_.result match {
      case ShareOutcome.Shared(share) => Future.successful(share)
      case ShareOutcome.UnknownAccount => Future.failed(AuthenticationFailure(WorkbookLabel.Share("UnknownAccount").fullId))
      case ShareOutcome.NotATeacher => Future.failed(AuthenticationFailure(WorkbookLabel.Share("NotATeacher").fullId))
      case ShareOutcome.OwnAccount => Future.failed(AuthenticationFailure(WorkbookLabel.Share("OwnAccount").fullId))
    }))

  /** The shares the account granted, of every workbook. */
  def list(): Future[Seq[WorkbookShare]] = signedIn(token => listCommand.sendCommandTo(backend(token), ListRequest()).map(_.result))

  def revoke(share: WorkbookShare): Future[Boolean] =
    signedIn(token => revokeCommand.sendCommandTo(backend(token), RevokeRequest(share.workbookId, share.teacher.id)).map(_.result))

  /** The latest answers of the interactions `keys` of every learner who shared `workbookId` with the account. */
  def classAnswers(workbookId: WorkbookId, keys: Set[String]): Future[ClassAnswers] =
    signedIn(token => classCommand.sendCommandTo(backend(token), ClassRequest(workbookId, keys)).map(_.result))
}
