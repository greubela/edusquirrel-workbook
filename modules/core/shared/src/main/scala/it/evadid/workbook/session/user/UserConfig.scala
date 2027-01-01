package it.evadid.workbook.session.user

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.sync.SyncInformation
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
import upickle.default.*

/** A user's settings, saved with their profile (in the browser, and in the account of online users): where their
  * answers are synchronized, the configuration of Eva's structure editors and of the evacuation simulators
  * ([[EvacuationEditorConfig]]), which stay the same across exercises, and
  * the languages and the level they prefer, which a workbook opens in where it offers them
  * (`LanguageConfig.selectionOpening`, `LevelConfig.opening`; `None`: no preference), and whether a
  * confirmed teacher works in the teacher mode (`teacherMode`; without effect for anyone else,
  * [[AccountStatus.usesTeacherMode]]), and whether the workbook asks the study mode's questions after each task
  * (`studyMode`, [[it.evadid.workbook.elements.structure.TaskSurvey]]). The settings page (`SettingsPage`) shows and changes all of them, except the actions the user has `learned` ([[LearnedAction]]),
  * which hints read and which nobody sets by hand.
  * Every field defaults to the default configuration of a local (offline) account ([[UserConfig.defaults]]), so a
  * saved configuration missing some of them reads as that default in their place (and writing leaves them out).
  */
case class UserConfig(syncDestinations: Seq[SyncInformation] = UserConfig.defaultSyncDestinations(isLocalAccount = true),
    isOnlineAccount: Boolean = false,
    structureEditorConfig: FractionalCodeEditorConfig = FractionalCodeEditorConfig.Default,
    evacuationConfig: EvacuationEditorConfig = EvacuationEditorConfig.Default,
    preferredHumanLanguage: Option[HumanLanguage] = None,
    preferredProgrammingLanguage: Option[ProgrammingLanguage] = None,
    preferredLevel: Option[WorkbookLevel] = None,
    learned: Set[LearnedAction] = Set.empty,
    teacherMode: Boolean = true,
    studyMode: Boolean = false) derives ReadWriter {
  def withoutCredentials: UserConfig = copy(syncDestinations = syncDestinations.map(_.withoutCredentials))

  /** Whether answers are synchronized to `destination` (compared without credentials). */
  def syncsTo(destination: SyncDestinationDefinition): Boolean =
    syncDestinations.exists(_.syncDestination.withoutCredentials == destination.withoutCredentials)

  /** The configuration that synchronizes to `destination` or no longer does; the others stay as they are. */
  def withSyncTo(destination: SyncDestinationDefinition, enabled: Boolean): UserConfig = copy(syncDestinations =
    syncDestinations.filterNot(_.syncDestination.withoutCredentials == destination.withoutCredentials) ++
      Option.when(enabled)(SyncInformation(destination)))

  /** These settings as an online account's, which an offline profile keeps when it registers: `syncToServer` also
    * synchronizes to the online defaults' destinations ([[UserConfig.defaultSyncDestinations]]).
    */
  def online(syncToServer: Boolean): UserConfig = {
    val added = if syncToServer then UserConfig.defaultSyncDestinations(isLocalAccount = false).map(_.syncDestination) else Nil
    added.filterNot(syncsTo).foldLeft(copy(isOnlineAccount = true))(_.withSyncTo(_, enabled = true))
  }

  /** These settings with `action` learned. */
  def learning(action: LearnedAction): UserConfig = copy(learned = learned + action)

  lazy val toJson: String = JsonText.write(this)(using UserConfig.derived$ReadWriter)
}


object UserConfig {
  /** The one definition of default destinations. Local users cannot sign in to the backend, so they keep their
    * answers only in the browser; online accounts also send committed (non-TEMPORARY) answers to both backend layouts.
    */
  def defaultSyncDestinations(isLocalAccount: Boolean): Seq[SyncInformation] =
    SyncInformation(defaultBrowserHistory) +: (if isLocalAccount then Seq.empty else Seq(
      SyncInformation(defaultDatabase),
      SyncInformation(defaultBlobDatabase)))

  def defaults(isLocalAccount: Boolean): UserConfig =
    if isLocalAccount then UserConfig() else UserConfig(defaultSyncDestinations(isLocalAccount), isOnlineAccount = true)

}
