package it.evadid.homepage.control.change

import it.evadid.core.util.io.JsonText
import it.evadid.core.datastructures.user.*
import it.evadid.homepage.control.model.*
import it.evadid.homepage.workbook.syncDestination.{LocalIndexedDbStorageSyncHandler, LocalStorageSyncHandler}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.SyncLogger
import upickle.default.*
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

/** Browser persistence for the current session and credential-free profile preferences. */
private[change] final class UserSessionStorage(logger: Logger, syncLogger: SyncLogger)(using ExecutionContext) {
  private val allUserInfoStorageKey: String = "edusquirrel-alluserinfo"

  private val sessionStorageKey = "edusquirrel-session"
  private val sessionCache = LocalIndexedDbStorageSyncHandler(LocalIndexedDbStorageSyncHandler.instanceForCaching)

  def saveSession(info: Option[AllUserInfo]): Future[Unit] = {
    val stored = info match {
      case Some(user) => sessionCache.storeElementRaw(syncLogger, sessionStorageKey, JsonText.write(user))
      case None => sessionCache.removeKeyRaw(syncLogger, sessionStorageKey)
    }
    stored.map(_ => ()).recover { case scala.util.control.NonFatal(error) =>
      logger.logExceptionWarn("Could not update cached login", error)
    }
  }

  def restoreSession(): Future[Option[AllUserInfo]] =
    sessionCache.readElementRaw(syncLogger, sessionStorageKey).transformWith {
      case Failure(_: NoSuchElementException) => Future.successful(None)
      case Failure(error) =>
        logger.logExceptionWarn("Could not read cached login", error)
        Future.successful(None)
      case Success(raw) => scala.util.Try(JsonText.read[AllUserInfo](raw)).map { info =>
        require(info != null && info.credentials != null, "The cached login has missing parts")
        requireComplete(info.user, info.config)
        info
      } match {
        case Success(info) => Future.successful(Some(info))
        case Failure(error) =>
          logger.logExceptionWarn("Discarded an invalid cached login; please sign in again.", error)
          saveSession(None).map(_ => None)
      }
    }

  /** upickle reads a JSON `null` as a null reference; a login whose user or configuration has one cannot be used.
    * Checked here, at the storage boundary, so that no null reaches the page.
    */
  private def requireComplete(user: User, config: UserConfig): Unit = require(
    user != null && Seq(user.name, user.id, user.mail).forall(_ != null) &&
      config != null && config.syncDestinations != null && !config.syncDestinations.contains(null),
    "The login has missing parts")

  def loadSavedProfile(): Option[AllUserInfo] = {
    val restored: scala.util.Try[Option[AllUserInfo]] = scala.util.Try(Option(org.scalajs.dom.window.localStorage.getItem(allUserInfoStorageKey)))
      .flatMap {
        case None => Success(None)
        case Some(raw) => scala.util.Try {
          val json = ujson.read(raw)
          require(json.obj.keySet.toSet == Set("user", "config"), "Saved credentials are not supported")
          val saved = JsonText.read[SavedUserPreferences](json)
          requireComplete(saved.user, saved.config)
          Some(AllUserInfo(saved.user, UserCredentials(), saved.config))
        }
      }
    restored.recover { case scala.util.control.NonFatal(error) =>
      scala.util.Try(org.scalajs.dom.window.localStorage.removeItem(allUserInfoStorageKey))
      logger.logExceptionWarn("Discarded an invalid saved login; please sign in again.", error)
      None
    }.get
  }


  def clearSavedProfile(): Unit = {
    scala.util.Try(LocalStorageSyncHandler.removeKey(allUserInfoStorageKey))
    ()
  }

  def saveProfile(info: Option[AllUserInfo]): Unit = {
    try {
      LocalStorageSyncHandler.removeKey(allUserInfoStorageKey)
      info.foreach { user =>
        logger.logInfo(s"Loading user $user")
        val serialized = JsonText.write(SavedUserPreferences(user.user, user.config.withoutCredentials))
        LocalStorageSyncHandler.instance.storeElementRaw(syncLogger, allUserInfoStorageKey, serialized)
          .failed.foreach(error => logger.logExceptionWarn("Could not save user preferences", error))
      }
    } catch case scala.util.control.NonFatal(error) =>
      logger.logExceptionWarn("Could not update saved user preferences", error)
  }
}
