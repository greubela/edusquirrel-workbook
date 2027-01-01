package it.evadid.homepage.control.model


import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData}
import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, User, UserConfig, UserId}
import it.evadid.homepage.workbook.syncDestination.{DatabaseSyncViaBackendServerHandler, LocalIndexedDbEventStore, LocalStorageSyncHandler}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.{LocalIndexedDbSyncDefinition, LocalStorageSyncDefinition, SyncDestinationBasedOnHistoryDatabase}
import it.evadid.workbook.sync.destination.{BufferedSyncDestinationHandler, SyncDestinationDefinition, SyncDestinationHistoryHandler}
import it.evadid.workbook.sync.destination.BufferedSyncDestinationHandler.Flushing
import it.evadid.workbook.sync.{Application, SyncInformationWithContext, UsageContext}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.content.SiteRoute
import it.evadid.workbook.model.InteractionInfo
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant


case class HomepageInfo(
    //private[control] val homepageDefaults: HomepageDefaults,
    languageSelection: LanguageSelection,
    workbookInfo: Option[AllWorkbookInfo],
    userInfo: Option[AllUserInfo],
    displayInfo: AllDisplayInfo,
    languageMapStore: LanguageMapStorage,

    /** The open workbook's chosen level ([[it.evadid.workbook.elements.structure.LevelConfig.opening]]); the default
      * for workbooks offering none.
      */
    level: WorkbookLevel = WorkbookLevel.default,
) {


  // Written only when asked: a workbook is large, and every change of the page makes a new state.
  override def toString: String = s"HomepageInfo(userInfo: $userInfo, workbookInfo: $workbookInfo)"

  /** The language maps whose texts the page shows first: the workbook chrome's, the editors', the login's and the open
    * workbook's own ([[it.evadid.workbook.elements.structure.Workbook.languageMapIds]]), or the catalogue's without a
    * workbook. Maps only some pages and renderers name in code (`WorkbookContentLabel`, e.g. the workbook editor's) are
    * not among them: the page state does not know that page.
    */
  def shownLanguageMaps: Set[String] = Set(WorkbookLabel.languageMapId, InteractionEditorLabel.languageMapId, "login") ++
    workbookInfo.fold(Set(SiteRoute.CatalogueTitle.languageMapId))(_.loadedWorkbook.languageMapIds)

  lazy val toContext = UsageContext(Application.Edusquirrel, workbookInfo.map(_.loadedWorkbook.workbookId), userInfo.map(_.user.id).getOrElse(UserId("[no user]")))

  /** The open session without credentials, with the format-coded history of every interaction
    * whose answers are kept, the study mode's questions included; `None` without a workbook or user. */
  def toSessionData(answers: InteractionInfo): Option[SessionData] = for {
    workbook <- workbookInfo
    user <- userInfo.map(_.withoutCredentials())
  } yield sessionOf(workbook, user.user, user.config, workbook.loadedWorkbook.interactionsWithAnswers, answers)

  /** The open workbook handed in by `submitter` instead of the bound user; `None` without a workbook. Every current
    * history is kept under its bound context, and the configuration is local-only, so continuing the copy never
    * syncs to or creates an account in a database. The study mode's answers stay out, since a submission names its
    * submitter. The bound user and its bindings are not changed.
    */
  def toSubmissionBy(submitter: User, answers: InteractionInfo): Option[SessionData] =
    workbookInfo.map(workbook => sessionOf(workbook, submitter, UserConfig.defaults(isLocalAccount = true),
      workbook.loadedWorkbook.allContainedInteractionsById.values.toSeq, answers))

  private def sessionOf(workbook: AllWorkbookInfo, user: User, config: UserConfig,
      interactions: Seq[WorkbookInteractionElement[? <: InteractionFormat]], answers: InteractionInfo): SessionData = {
    val histories = interactions.map { interaction =>
      toContext.toSyncContext(interaction.keyForSerialization) ->
        InteractionHistoryJson.fromHistory(interaction.interactionFormat, answers.historyOf(interaction))
    }.toMap
    SessionData(Instant.now(), histories, user, Some(config), workbook)
  }

  def syncDestinations(fullInfo: FullInfo): Seq[SyncInformationWithContext] = {
    userInfo.toList.flatMap(curUserInfo => curUserInfo.config.syncDestinations.map(_.forContext(toContext, dest => resolveSyncDefinition(dest, fullInfo))))
  }

  /** The handler that stores the answers in `dest`, with this user's credentials. */
  def resolveSyncDefinition(dest: SyncDestinationDefinition, fullInfo: FullInfo): SyncDestinationHistoryHandler = dest.match {
    case db: SyncDestinationBasedOnHistoryDatabase =>
      val backend = fullInfo.defaults.backendExecutorWithCredentials(userInfo.flatMap(_.credentials.signedBackendToken))
      val database = userInfo.flatMap(_.credentials.databaseConfig).getOrElse(db.databaseConfig)
      val handler = DatabaseSyncViaBackendServerHandler(fullInfo.loggerSystemInfo.syncControlLogger, db, backend, database)
      if db.buffered then handler.toBuffered else handler
    case li: LocalIndexedDbSyncDefinition =>
      BufferedSyncDestinationHandler(LocalIndexedDbEventStore(li, fullInfo.loggerSystemInfo.syncControlLogger), Flushing.AfterTask(fullInfo.afterCurrentTask))
    case ls: LocalStorageSyncDefinition => LocalStorageSyncHandler(ls).withSyncLogger(fullInfo.loggerSystemInfo.syncControlLogger).forHistory()
  }

}

object HomepageInfo {


}


