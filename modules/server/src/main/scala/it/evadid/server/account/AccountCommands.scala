package it.evadid.server.account

import it.evadid.workbook.session.user.{AllUserInfo, User, UserCredentials}
import it.evadid.workbook.session.user.User.*
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.workbook.session.MailCommands.SendMailResponse
import it.evadid.workbook.session.user.UserCommands.*
import it.evadid.server.BlockingExecution
import it.evadid.server.database.Database
import it.evadid.server.events.mail.MailSender
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import it.evadid.core.util.logging.Logger

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.Instant
import scala.concurrent.Future
import scala.util.Try

/** Registration, login and account updates on the backend database. `operator` receives teacher verification
  * requests and is named in account notices.
  */
final class AccountCommands(database: => DatabaseConfigWithCredentials, tokens: SignedTokens, mail: MailSender, operator: String) {

  import AccountCommands.*

  private def withAccounts[A](logger: Logger)(operation: AccountRows => A): Future[A] = BlockingExecution {
    Database.withConnection(database, "executing user account request", logger)(connection => operation(AccountRows(connection, logger)))
  }

  def requestAuthMail(request: AuthMailRequest, logger: Logger): Future[SendMailResponse] = withAccounts(logger) { rows =>
    rows.findUserWithMail(request.userMail).flatMap(account => rows.ensureTokenInDb(account.user.id).map(account.user -> _))
  }.map {
    case None =>
      logger.logWarn(s"No account for '${request.userMail}' found in the database!")
      SendMailResponse(None, false)
    case Some((account, token)) =>
      SendMailResponse(Some(account), mail.send(LoginMail(request.userMail, token), logger).sent)
  }(using BlockingExecution.context)

  def handleLoginCommand(request: LoginRequest, logger: Logger): Future[LoginResponse] = withAccounts(logger) { rows =>
    val account = rows.findUserWithMail(request.userMail)

    def accepted(found: UserInDatabase, token: SignedToken): LoginResponse =
      LoginResponse(userKnown = true, tokenValid = true,
        Some(AllUserInfo(found.user, UserCredentials(signedBackendToken = Some(token)), found.config)))

    // Every accepted login issues a new token, so its claims follow the stored verification.
    (request.accessToken, account) match {
      case (Left(code), Some(found)) if acceptsLoginCode(rows.getTokenFromDb(found.user.id), code, logger) =>
        // Only the mailed code proves access to the address; signed-token logins leave the flag unchanged.
        rows.markMailVerified(found.user.id)
        val verified = found.copy(mailVerified = true)
        accepted(verified, tokens.createToken(verified))
      case (Right(signed), Some(found)) if found.user.id == signed.info.user.id && tokens.isTokenValid(logger, signed) =>
        accepted(found, tokens.createToken(found))
      case _ => LoginResponse(account.isDefined, tokenValid = false, None)
    }
  }

  /** Inserts the account in one transaction; an ID or mail address already in use rejects it without changes. */
  def handleCreateAccountCommand(request: CreateAccountRequest, logger: Logger): Future[CreateAccountResponse] = withAccounts(logger) { rows =>
    val user = request.userInfo.user
    val created = rows.transaction {
      rejection(rows, user) match {
        case Some(reason) =>
          logger.logWarn(reason)
          false
        case None => rows.insertUser(user, request.userInfo.config)
      }
    }
    CreateAccountResponse(created, Option.when(created)(tokens.createToken(UserInDatabase(user, request.userInfo.config))))
  }

  /** Updates name, address and settings. A changed address is unverified again (teacher confirmation stays) and is
    * announced to the previous and the new address, for a confirmed teacher also to `operator`; a failed notice does
    * not undo the change.
    */
  def handleUpdateAccountCommand(request: UpdateAccountRequest, logger: Logger): Future[UpdateAccountResponse] = withAccounts(logger) { rows =>
    val requested = request.allUserInfo
    val before = rows.readUserInfoFromDb(requested.user.id)
    val changed = rows.updateUser(requested.user, requested.config)
    val after = rows.readUserInfoFromDb(requested.user.id)
    val notice = before.zip(after).filter((previous, current) => changed && previous.user.mail != current.user.mail)
    // Only the signed-in account itself may update (`OwnRecords`), so its row exists.
    val stored = after.getOrElse(throw IllegalStateException(s"The signed-in account ${requested.user.id} is not stored."))
    (UpdateAccountResponse(changed, tokens.createToken(stored)), notice)
  }.map { (response, notice) =>
    notice.foreach((previous, current) => Try(mail.send(MailChangeMail(previous.user.mail, current.user.mail, operator), logger,
      current.user.mail +: Option.when(current.teacherVerified)(operator).toSeq)).failed
      .foreach(error => logger.logExceptionWarn("Could not announce a changed mail address", error)))
    response
  }(using BlockingExecution.context)

  /** Mails `request` to `operator`, with the account's address in CC; only an account that verified its address may
    * ask.
    */
  def requestTeacherVerification(request: TeacherVerificationRequest, account: User, logger: Logger): Future[SendMailResponse] =
    withAccounts(logger)(_.readUserInfoFromDb(account.id)).map {
      case Some(stored) if stored.mailVerified =>
        mail.send(TeacherVerificationMail(operator, stored.user, request), logger, Seq(stored.user.mail))
      case _ => throw IllegalStateException("Only an account with a verified mail address can ask for teacher verification.")
    }(using BlockingExecution.context)
}

object AccountCommands {
  /** Why `user` cannot be registered, for the log; the unique keys decide concurrent registrations. */
  private def rejection(rows: AccountRows, user: User): Option[String] =
    rows.findUserWithMail(user.mail).map(existing => s"Mail ${user.mail} is already associated with user ${existing.user.id}!")
      .orElse(rows.readUserInfoFromDb(user.id).map(existing => s"Id ${user.id} is already in use (associated with mail ${existing.user.mail})!"))

  /** The submitted code must equal the stored, unexpired code; the submitted expiry is ignored. */
  private[account] def acceptsLoginCode(stored: Option[SingleAccessToken], submitted: SingleAccessToken, logger: Logger): Boolean =
    stored match {
      case None =>
        logger.logWarn("Dismissing login code: none is stored!")
        false
      case Some(code) if !MessageDigest.isEqual(code.token.getBytes(UTF_8), submitted.token.getBytes(UTF_8)) =>
        logger.logWarn("Dismissing login code: code invalid!")
        false
      case Some(code) if code.expires.isBefore(Instant.now()) =>
        logger.logWarn(s"Dismissing login code: it expired at ${code.expires}!")
        false
      case Some(_) => true
    }
}
