package it.evadid.homepage.control.change

import it.evadid.workbook.abstractions.{ElementId, WorkbookId, WorkbookLabel}

import it.evadid.workbook.session.{AllWorkbookInfo, SessionData}
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.workbook.session.user.*
import it.evadid.workbook.session.user.User.SingleAccessToken
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.distribution.command.ExecutionInfo.ExecutionSuccess
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.session.user.UserCommands
import it.evadid.workbook.session.user.UserCommands.{CreateAccountRequest, LoginRequest, LoginResponse, TeacherVerificationRequest, UpdateAccountRequest}
import it.evadid.homepage.control.info.WorkbookUserDataAnalyzer
import it.evadid.homepage.control.model.*

import com.raquo.laminar.api.L.{EventStream, Signal, Var}
import scala.concurrent.*
import scala.util.{Failure, Success}
import it.evadid.workbook.content.DigitalWorkbookCatalog
import scala.util.control.NonFatal

/** Authentication, session restoration and user transitions; navigation has its own control. */
final class UserSessionControl(val fullInfo: FullInfo) {
  private given ExecutionContext = ExecutionContext.global

  private val logger = fullInfo.loggerSystemInfo.contentControlLogger
  private val storage = new UserSessionStorage(logger, fullInfo.loggerSystemInfo.syncControlLogger)

  def loadSavedProfile(): Option[AllUserInfo] = storage.loadSavedProfile()

  /** Name and email the login page pre-fills: the last user (also an anonymous local one), kept after its cached
    * login is cleared.
    */
  val loginIdentity: Var[Option[User]] = Var(loadSavedProfile().map(_.user))

  private def rememberIdentity(user: User): Unit = loginIdentity.set(Some(user))

  /** The page user whenever only their configuration changed, e.g. a setting of Eva's structure editors
    * ([[HomepageControl.structureEditorConfig]]). A change of user or credentials saves the profile itself
    * ([[changeUser]], [[updateCredentials]]).
    */
  private val configChanges: EventStream[AllUserInfo] = fullInfo.signals.user
    .scanLeft(current => (Option.empty[AllUserInfo], current))((pair, next) => (pair._2, next)).changes.collect {
      case (Some(previous), Some(next)) if previous.config != next.config && previous.copy(config = next.config) == next => next
    }
  // Saved in the browser at once; the account, which online users sign in with on every visit, after a pause.
  configChanges.foreach { info =>
    storage.saveProfile(Some(info))
    storage.saveSession(Some(info))
  }(using fullInfo.owner)
  configChanges.debounce(UserSessionControl.accountSaveDelayMillis).foreach(saveInAccount)(using fullInfo.owner)

  /** Saves the configuration of an online user in their account, without their credentials. */
  private def saveInAccount(info: AllUserInfo): Unit =
    info.credentials.signedBackendToken.filter(_ => info.config.isOnlineAccount).foreach { token =>
      UserCommands.updateAccountCommand.sendCommandTo(fullInfo.defaults.backendExecutorWithCredentials(Some(token)),
          UpdateAccountRequest(info.copy(credentials = UserCredentials()))).failed
        .foreach(error => logger.logExceptionWarn("Could not save the user's settings in their account", error))
    }

  private def tryServerLoginWith(userMail: String, token: Either[SingleAccessToken, SignedToken], cachedCredentials: UserCredentials = UserCredentials()): Future[?] = {
    val loginReq = LoginRequest(User.normalizedMail(userMail), token)
    val backend = token match {
      case Left(_) => fullInfo.backendExecutor
      case Right(signed) => fullInfo.defaults.backendExecutorWithCredentials(Some(signed))
    }
    val loginRes: Future[ExecutionSuccess[LoginResponse]] = UserCommands.loginCommand.sendCommandTo(backend, loginReq)
    loginRes.flatMap { exInfo =>
      val loginResponse = exInfo.result
      loginFailureKey(loginResponse) match {
        // A failed automatic login clears the cached login ([[tryAutoLogin]]); a mistyped code leaves the profile.
        case Some(messageKey) => throw AuthenticationFailure(messageKey)
        case None =>
          logger.logInfo(s"Successfully logged in for ${loginResponse.allUserInfo.get.user}")
          changeUser(loginResponse.allUserInfo.map { info =>
            info.copy(credentials = cachedCredentials.copy(
              signedBackendToken = info.credentials.signedBackendToken,
              singleAccessToken = token.left.toOption.orElse(cachedCredentials.singleAccessToken)))
          })
      }
    }.recoverWith { case err =>
      logger.logExceptionWarn("login attempt failed", err)
      Future.failed(err)
    }
  }

  /** The login page's message for a response that does not sign the user in. */
  private def loginFailureKey(response: LoginResponse): Option[String] =
    if !response.userKnown then Some("login/errorUnknownUser")
    else if !response.tokenValid then Some("login/errorInvalidToken")
    else if response.allUserInfo.isEmpty then Some("login/errorLogin")
    else None

  private def clearSavedLogin(): Unit = {
    storage.saveSession(None)
    storage.clearSavedProfile()
  }

  def tryLoginWith(mail: String, singleAccessToken: SingleAccessToken): Future[?] = {
    tryServerLoginWith(mail, Left(singleAccessToken))
  }

  /** Continues a session file ([[SessionData.readFile]]). */
  def tryContinueWithSessionFile(loadedFile: LoadedFile): Future[Unit] =
    Future(SessionData.readFile(loadedFile.fileDataAsUtf8String, workbookOf)).flatMap(Future.fromTry).transformWith {
      case Success(session) => continueWithSession(session)
      case Failure(error) =>
        logger.logExceptionWarn("The selected file is not a readable session file", error)
        Future.failed(error)
    }

  /** The current definition of the workbook `id`: the open one, else the catalog's. */
  private def workbookOf(id: WorkbookId): Option[AllWorkbookInfo] =
    fullInfo.current.workbookInfo.filter(_.loadedWorkbook.workbookId == id).orElse(
      DigitalWorkbookCatalog.factory(id).map(_.createEverything))

  /** Signs in as the session's user if needed, opens the session's workbook and restores its answers into it.
    * The returned future completes once the answers are restored.
    */
  def continueWithSession(session: SessionData): Future[Unit] = {
    def sameUser = fullInfo.current.userInfo.exists(_.user.id == session.userInfo.id)

    val login: Future[Unit] = if sameUser then Future.unit else
      tryLoginOrLocalRegistration(Some(session.userInfo), session.userConfig).recover { case NonFatal(error) =>
        logger.logExceptionWarn("Could not sign in as the session's user; restoring the answers without an account", error)
      }
    login.map { _ =>
      if fullInfo.current.userInfo.isEmpty || sameUser then {
        val workbook = session.workbookToContinue(fullInfo.current.workbookInfo)
        fullInfo.workbookNavigationControl.changeWorkbook(Some(workbook))
        fullInfo.interactions.restoreHistories(logger, session.knownUsageData)
      } else logger.logWarn("Ignored a session file of another user")
    }
  }

  /** An online account is never continued as a local profile: if it cannot be signed in, the login page
    * shows its name and email.
    */
  def tryLoginOrLocalRegistration(withUser: Option[User], withConfig: Option[UserConfig]): Future[Unit] =
    (withUser, withConfig) match {
      case (Some(user), Some(config)) if config.isOnlineAccount =>
        logger.logInfo("TryLoginOrLocalRegistration -> requested with online account, trying to log in")
        tryOnlineRegistration(user.name, user.mail).recoverWith { case err =>
          logger.logExceptionWarn(s"Could not sign in $user; the login page shows the account instead", err)
          rememberIdentity(user)
          Future.failed(err)
        }
      case _ => tryLocalRegistration(withUser, withConfig)
    }

  /** Completes once the local profile is the page's user. */
  def tryLocalRegistration(withUser: Option[User], withConfig: Option[UserConfig]): Future[Unit] = Future {
    val userConfig: UserConfig = withConfig.getOrElse(UserConfig.defaults(isLocalAccount = true))
    val user: User = withUser.getOrElse(User.createAnonymous())
    AllUserInfo(user, UserCredentials(signedBackendToken = None), userConfig)
  }.flatMap(allUserInfo => changeUser(Some(allUserInfo))).map(_ => ())

  def tryOnlineRegistration(name: String, email: String): Future[Unit] =
    register(name, email, AllUserInfo.createNewUser(_, _, UserConfig.defaults(isLocalAccount = false)))

  /** Registers the current offline profile as an online account under its ID with `name` and `email`, keeping its
    * settings and answers; `syncToServer` also synchronizes them to the server ([[UserConfig.online]]).
    */
  def migrateToOnline(name: String, email: String, syncToServer: Boolean): Future[Unit] =
    fullInfo.current.userInfo.filterNot(_.config.isOnlineAccount).fold(Future.failed(AuthenticationFailure("login/errorRegistration"))) { local =>
      register(name, email, (cleanName, mail) => AllUserInfo(User(User.cleanUserName(cleanName), local.user.id, mail),
        local.credentials.copy(signedBackendToken = None), local.config.online(syncToServer)))
    }

  /** Creates the account `profile` builds from the validated name and address and continues as it. */
  private def register(name: String, email: String, profile: (String, String) => AllUserInfo): Future[Unit] = {
    User.validMail(email) match {
      case None => Future.failed(AuthenticationFailure("login/errorEmail"))
      case Some(_) if name.trim.isEmpty => Future.failed(AuthenticationFailure("login/errorName"))
      case Some(normalizedEmail) =>
        val info = profile(name.trim, normalizedEmail)
        UserCommands.createAccountCommand
          .sendCommandTo(fullInfo.backendExecutor, CreateAccountRequest(info.copy(credentials = UserCredentials())))
          .flatMap { exInfo =>
            val result = exInfo.result
            result.token match {
              case _ if !result.accountCreated =>
                logger.logWarn("registration refused: account already exists")
                Future.failed(AuthenticationFailure("login/errorAccountExists"))
              case None => Future.failed(AuthenticationFailure("login/errorRegistration"))
              case Some(token) =>
                changeUser(Some(info.copy(user = token.info.user, credentials = info.credentials.copy(signedBackendToken = Some(token))))).map(_ => ())
            }
          }.recoverWith { case err =>
            logger.logExceptionWarn("registration attempt failed", err)
            Future.failed(err)
          }
    }
  }

  /** Changes the signed-in account's mail address at once; the server keeps it unverified until a login with a code
    * sent to it, and announces the change to both addresses.
    */
  def changeMail(email: String): Future[Unit] = signedIn match {
    case None => Future.failed(AuthenticationFailure("login/errorLogin"))
    case Some((info, token)) => User.validMail(email).fold(Future.failed(AuthenticationFailure("login/errorEmail"))) { mail =>
      UserCommands.updateAccountCommand.sendCommandTo(fullInfo.defaults.backendExecutorWithCredentials(Some(token)),
        UpdateAccountRequest(info.copy(user = info.user.copy(mail = mail), credentials = UserCredentials()))).flatMap { exInfo =>
        val result = exInfo.result
        (result.accountChanged, result.token) match {
          case (_, None) => Future.failed(AuthenticationFailure("login/errorLogin"))
          case (false, Some(_)) => Future.failed(AuthenticationFailure(WorkbookLabel.Account("MailTaken").fullId))
          case (true, Some(issued)) => changeUser(Some(info.copy(user = issued.info.user,
            credentials = info.credentials.copy(signedBackendToken = Some(issued))))).map(_ => ())
        }
      }
    }
  }

  /** Asks to confirm the signed-in account as a teacher: `description` says how, `attachments` may support it; the
    * server mails both to the operator with the account's address in CC.
    */
  def requestTeacherVerification(description: String, attachments: Seq[LoadedFile]): Future[Unit] = signedIn match {
    case None => Future.failed(AuthenticationFailure("login/errorLogin"))
    case Some(_) if description.trim.isEmpty => Future.failed(AuthenticationFailure(WorkbookLabel.Account("TeacherDescriptionRequired").fullId))
    case Some((_, token)) =>
      UserCommands.teacherVerificationCommand.sendCommandTo(fullInfo.defaults.backendExecutorWithCredentials(Some(token)),
        TeacherVerificationRequest(description.trim, attachments.toList)).flatMap(response =>
        if response.result.sent then Future.unit else Future.failed(AuthenticationFailure(WorkbookLabel.Account("TeacherRequestFailed").fullId)))
  }

  /** The page's user with their login token, if signed in. */
  private def signedIn: Option[(AllUserInfo, SignedToken)] =
    fullInfo.current.userInfo.flatMap(info => info.credentials.signedBackendToken.map(info -> _))

  private val autoLoginRunning: Var[Boolean] = Var(false)

  /** Restores a local profile (also an anonymous one) or signs in an online account whose cached token the backend
    * accepts. Otherwise the login page stays, pre-filled with the cached name and email, and the cached login is cleared.
    */
  def tryAutoLogin(): Future[?] = {
    autoLoginRunning.set(true)
    val attempt = restoreCachedLogin()
    attempt.onComplete(_ => autoLoginRunning.set(false))
    attempt
  }

  /** Whether [[tryAutoLogin]] is running ([[it.evadid.workbook.session.WorkbookPageView.SigningIn]]). A page starts it
    * once; overlapping attempts are not tracked apart.
    */
  val autoLoginPending: Signal[Boolean] = autoLoginRunning.signal.distinct

  private def restoreCachedLogin(): Future[?] = storage.restoreSession().flatMap { cached =>
    cached.orElse(loadSavedProfile()) match {
      case None => Future.failed(SerializedException("No cached login available"))
      case Some(info) =>
        rememberIdentity(info.user)
        val restored: Future[?] =
          if info.config.isOnlineAccount then info.credentials.signedBackendToken.fold(
            Future.failed(AuthenticationFailure("login/errorLogin")))(token => tryServerLoginWith(info.user.mail, Right(token), info.credentials))
          else changeUser(Some(info))
        restored.recoverWith { case error =>
          clearSavedLogin()
          Future.failed(error)
        }
    }
  }

  def changeUser(newUserInfo: Option[AllUserInfo]): Future[?] = {
    val oldUser = fullInfo.homepageInfoNow().userInfo
    logger.logInfo(s"Change User: ${oldUser.map(_.user.mail).getOrElse("none")} -> ${newUserInfo.map(_.user.mail).getOrElse("none")}")

    if (newUserInfo == oldUser) Future.successful(()) else {
      // When another person (or nobody) takes over, the previous user's session is downloaded from their answers, so
      // the binding changes once it is written. The same person keeps their answers, e.g. after verifying or
      // registering their profile.
      val samePerson = oldUser.zip(newUserInfo).exists((before, after) => before.user.id == after.user.id)
      val downloaded: Future[Unit] = if (oldUser.isEmpty || samePerson) Future.unit else WorkbookUserDataAnalyzer().downloadAllData(fullInfo)
        .recover { case error => logger.logExceptionWarn("Could not download the previous user's session", error) }
      val waitFor: Future[?] = if (oldUser.isEmpty) Future.successful(()) else fullInfo.interactions.sync.ensureSynced()
      waitFor.failed.foreach(error => logger.logExceptionWarn("Could not finish synchronizing the previous user", error))
      // The previous user's captured IO finishes independently of the new binding.
      downloaded.flatMap(_ => {
        installUser(newUserInfo)
        storage.saveSession(newUserInfo)
      }).recover {
        err => logger.logExceptionWarn("Could not complete the user session change", err)
      }
    }
  }

  def updateCredentials(credentials: UserCredentials): Future[?] = {
    require(fullInfo.current.userInfo.nonEmpty, "Create or log in to a profile first")
    val synced = fullInfo.state.updateCredentials(credentials)
    storage.saveSession(fullInfo.current.userInfo).flatMap(_ => synced)
  }

  private def installUser(newUserInfo: Option[AllUserInfo]): Unit = {
    newUserInfo.foreach(info => rememberIdentity(info.user))
    storage.saveProfile(newUserInfo)
    // Browser storage is optional. It must never prevent clearing session credentials.
    fullInfo.state.switchUser(newUserInfo)
  }
}

object UserSessionControl {
  /** The pause after the last change of a user's configuration before it is saved in their account. */
  private val accountSaveDelayMillis = 2000
}
