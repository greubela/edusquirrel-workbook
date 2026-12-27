package it.evadid.workbook.sync.destination

import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseConfiguration
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookLabel
import upickle.default.*
import upickle.implicits.key

sealed trait SyncDestinationDefinition derives ReadWriter {

  def isRemote: Boolean = this match {
    case _: SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase => true
    case _: SyncDestinationDefinition.LocalIndexedDbSyncDefinition => false
    case _: SyncDestinationDefinition.LocalStorageSyncDefinition => false
  }

  /** What the learner reads for this place, in the settings and in the sync row; any server place but the standard
    * ones reads as the Eva database.
    */
  def title: LanguageMapContentId = labels._1
  /** What the place keeps, as the settings explain it. */
  def hint: LanguageMapContentId = labels._2

  private def labels: (LanguageMapContentId, LanguageMapContentId) = this match {
    case SyncDestinationDefinition.defaultBrowserHistory => (WorkbookLabel.Settings("BrowserHistory"), WorkbookLabel.Settings("BrowserHistoryHint"))
    case SyncDestinationDefinition.defaultBrowserLatest => (WorkbookLabel.Settings("BrowserLatest"), WorkbookLabel.Settings("BrowserLatestHint"))
    case SyncDestinationDefinition.defaultBlobDatabase => (WorkbookLabel.Settings("BlobDatabase"), WorkbookLabel.Settings("BlobDatabaseHint"))
    case _ => (WorkbookLabel.Settings("Database"), WorkbookLabel.Settings("DatabaseHint"))
  }

  def withoutCredentials: SyncDestinationDefinition = this match {
    case db: SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase =>
      db.copy(databaseConfig = db.databaseConfig.withoutCredentials)
    case other => other
  }

}

object SyncDestinationDefinition {

  @key("SyncDestinationBasedOnHistoryDatabase")
  case class SyncDestinationBasedOnHistoryDatabase(databaseConfig: DatabaseConfiguration, format: DatabaseHistoryFormat, buffered: Boolean) extends SyncDestinationDefinition derives ReadWriter {
    override def toString: String =
      s"DatabaseDestination(${databaseConfig}/${format.tables.map(_.name).mkString(",")})"
  }

  /** The browser's own store of the answers, one record per event (`LocalIndexedDbEventStore`). */
  @key("LocalIndexedDbSyncDefinition")
  case class LocalIndexedDbSyncDefinition(retention: LocalRetention = LocalRetention.KEEP_ALL) extends SyncDestinationDefinition derives ReadWriter {
    override def toString: String = s"DatabaseDestination(browser/IndexedDb, $retention)"
  }

  /** What the browser keeps of a history: all of it, or only the latest answer with its feedback (older events are
    * then lost locally at once, also those no server holds).
    */
  enum LocalRetention derives ReadWriter {
    case KEEP_ALL, KEEP_LAST
  }

  @key("LocalStorageSyncDefinition")
  case class LocalStorageSyncDefinition(maxValueCharakterSize: Int) extends SyncDestinationDefinition derives ReadWriter {
    override def toString: String = "DatabaseDestination(browser/localStorage->default)"
  }

  val defaultBrowserHistory: LocalIndexedDbSyncDefinition = LocalIndexedDbSyncDefinition()

  /** The browser's `localStorage`, which keeps only the latest answer of each history. */
  val defaultBrowserLatest: LocalStorageSyncDefinition = LocalStorageSyncDefinition(50000)

  val defaultDatabase: SyncDestinationBasedOnHistoryDatabase =
    SyncDestinationBasedOnHistoryDatabase(BackendDatabase, DatabaseHistoryFormat.RelationalFormat, true)

  val defaultBlobDatabase: SyncDestinationBasedOnHistoryDatabase =
    SyncDestinationBasedOnHistoryDatabase(BackendDatabase, DatabaseHistoryFormat.BlobFormat, true)

  /** The destinations a user can switch on and off in the settings, in their order there; the server ones only with
    * an online account ([[isRemote]]).
    */
  val standard: Seq[SyncDestinationDefinition] = Seq(defaultBrowserHistory, defaultBrowserLatest, defaultDatabase, defaultBlobDatabase)

}
