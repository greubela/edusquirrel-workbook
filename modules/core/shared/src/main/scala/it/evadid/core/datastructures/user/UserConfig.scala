package it.evadid.core.datastructures.user

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.sync.SyncInformation
import it.evadid.workbook.sync.EventSyncStrategy.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
import upickle.default.*

/** A user's settings, saved with their profile (in the browser, and in the account of online users): where their
  * answers are synchronized, and the configuration of Eva's structure editors, which stays the same across exercises.
  * Every field defaults to the default configuration of a local (offline) account ([[UserConfig.defaults]]), so a
  * saved configuration missing some of them reads as that default in their place (and writing leaves them out).
  */
case class UserConfig(syncDestinations: Seq[SyncInformation] = UserConfig.defaultSyncDestinations(isLocalAccount = true),
    isOnlineAccount: Boolean = false,
    structureEditorConfig: FractionalCodeEditorConfig = FractionalCodeEditorConfig.Default) derives ReadWriter {
  def withoutCredentials: UserConfig = copy(syncDestinations = syncDestinations.map(_.withoutCredentials))

  lazy val toJson: String = JsonText.write(this)(using UserConfig.derived$ReadWriter)
}


object UserConfig {
  /** The one definition of default destinations. Local users cannot sign in to the backend, so they keep their
    * answers only in the browser; online accounts also send committed (non-TEMPORARY) answers to both backend layouts.
    */
  def defaultSyncDestinations(isLocalAccount: Boolean): Seq[SyncInformation] =
    SyncInformation(defaultBrowserHistory, SYNC_LAST) +: (if isLocalAccount then Seq.empty else Seq(
      SyncInformation(defaultDatabase, SYNC_MAJOR),
      SyncInformation(defaultBlobDatabase, SYNC_MAJOR)))

  def defaults(isLocalAccount: Boolean): UserConfig =
    if isLocalAccount then UserConfig() else UserConfig(defaultSyncDestinations(isLocalAccount), isOnlineAccount = true)

}
