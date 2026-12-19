package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.LanguageScope

import it.evadid.core.datastructures.language.AppLanguage.{Danish, German}
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.{EvaDirectorySource, LanguageMapFileBasedSourceInfo}
import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples
import it.evadid.core.datastructures.language.serialization.{LanguageMapCollectionSource, LanguageMapInputSource, LanguageMapSourceFileBased}
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.syncDestination.LocalIndexedDbStorageSyncHandler
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.sync.destination.SyncDestinationForKey
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Failure, Success, Try}
import scala.util.control.NonFatal

object LanguageMapStorageControl {

  enum STARTUP_STRATEGY {
    case CONTINUE_IMMEDIATELY
    case CONTINUE_AFTER_LOCAL_CACHE_SUCCESS
    case CONTINUE_AFTER_FULL_LOAD
  }

}

case class LanguageMapStorageControl(fullInfo: FullInfo, contentControlLogger: Logger, ec: ExecutionContext) {

  given ExecutionContext = ec

  val syncLogger: SyncLogger = fullInfo.loggerSystemInfo.syncControlLogger

  private lazy val localCache: SyncDestinationForKey[String, ParsedTriples] = {
    LocalIndexedDbStorageSyncHandler(LocalIndexedDbStorageSyncHandler.instanceForCaching)
      .withSyncLogger(syncLogger)
      .forSpecificType[String, ParsedTriples]
      .forSpecificKey("tripleCache")
  }


  def ensureStartup(startupStrategy: STARTUP_STRATEGY): Future[Unit] =
    LanguageCacheStartup.run(
      startupStrategy,
      // upickle reads a JSON `null` as a null reference; such a cache is unusable, not empty.
      () => localCache.readValue.map(triples => {
        require(triples != null && triples.entries != null && !triples.entries.contains(null), "The language cache is null");
        triples
      }),
      triples => {
        syncLogger.logInfo(s"Restoring ${triples.size} language triples from IndexedDB")
        // Installing an existing cache must not serialize and write it again.
        addTriples(Set.empty, triples)
      },
      () => ensureDefaultLanguageSourcesLoaded(),
      work => {
        org.scalajs.dom.window.setTimeout(() => work(), 0);
        ()
      },
      error => syncLogger.logExceptionWarn("Language cache/startup refresh unavailable", error))

  private def addTriples(loadedSources: Set[LanguageMapInputSource], loadedTriples: ParsedTriples): Unit =
    fullInfo.homepage.updateLanguageMaps(_.withLoadedTriples(contentControlLogger, loadedSources, loadedTriples))

  /** Adds what a load read and caches the result; a load that changes no entry (the usual refresh after starting from
    * the cache) leaves the shown texts and the cache as they are.
    */
  private def addTriplesAndStoreToCache(loadedSources: Set[LanguageMapInputSource], loadedTriples: ParsedTriples): Unit = {
    val before = fullInfo.homepageInfoNow().languageMapStore.parsedTriples
    addTriples(loadedSources, loadedTriples)
    if !(fullInfo.homepageInfoNow().languageMapStore.parsedTriples eq before) then {
      Try(localCache.storeValue(fullInfo.homepageInfoNow().languageMapStore.parsedTriples))
        .fold(Future.failed, identity).recover { case NonFatal(error) =>
          syncLogger.logExceptionWarn("Could not persist language cache", error)
          false
        }
    }
  }

  private def ensureDefaultLanguageSourcesLoaded(): Future[?] = {
    val snapFiles: Set[LanguageMapInputSource] = Set(
      // The translations the bundled Snap editor itself shows (Snap's, extended by TurtleStitch).
      LanguageMapFileBasedSourceInfo(fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"programs/20260212TurtleStitch/adjusted/lang-de.js"), "originalSnap", LanguageScope.Only(German), ec),
      LanguageMapFileBasedSourceInfo(fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"programs/20260212TurtleStitch/adjusted/lang-dk.js"), "originalSnap", LanguageScope.Only(Danish), ec)
    ).flatMap(LanguageMapSourceFileBased.forSnapFile(_, str => str))

    def evaLangDir(dirName: String, suffixes: Set[String]): EvaDirectorySource =
      EvaDirectorySource(dirName, fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"/languageMaps/eva/${dirName}"), suffixes)

    val defaultEvaFiles: Set[LanguageMapInputSource] = Set(
      LanguageMapInputSource.forEvaLanguageMapFiles(contentControlLogger, AvailableLanguageMaps.suffixesByDirectory.map((name, suffixes) => evaLangDir(name, suffixes)).toSet)
    )
    ensureLanguageSourcesLoaded(snapFiles ++ defaultEvaFiles)
  }

  /** Shows `triples` as the texts of `group`, without caching them: the workbook editor's texts while they are written. */
  def showUnsavedGroup(group: String, triples: ParsedTriples): Unit =
    fullInfo.homepage.updateLanguageMaps(_.withGroupReplaced(group, triples))

  def ensureLanguageSourceLoaded(source: LanguageMapInputSource): Future[?] = {
    ensureLanguageSourcesLoaded(List(source))
  }


  def ensureLanguageSourcesLoaded(newSources: IterableOnce[LanguageMapInputSource]): Future[?] = {
    val loadSources = newSources.iterator.toSet.diff(fullInfo.homepageInfoNow().languageMapStore.loadedSources)
    val resPromise: Promise[Unit] = Promise[Unit]()
    contentControlLogger.logInfo(s"Fetching ${loadSources} / ${newSources} (other did already exist)")
    LanguageMapCollectionSource(loadSources, ec).loadAllTriples(contentControlLogger).onComplete {
      case Success(triples) => {
        addTriplesAndStoreToCache(loadSources, triples)
        resPromise.success(())
      }
      case Failure(err) => {
        contentControlLogger.logExceptionWarn(s"ignoring all sources (${loadSources}) because of an uncatched error at loading", err)
        resPromise.failure(err)
      }
    }
    resPromise.future
  }


}
