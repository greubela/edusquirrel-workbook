package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.LanguageScope

import it.evadid.core.datastructures.language.AppLanguage.{Danish, German, HumanLanguage}
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.{EvaDirectorySource, LanguageMapFileBasedSourceInfo}
import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples
import it.evadid.core.datastructures.language.serialization.{LanguageMapCollectionSource, LanguageMapInputSource, LanguageMapSourceFileBased}
import it.evadid.homepage.control.change.LanguageMapStorageControl.STARTUP_STRATEGY
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.syncDestination.LocalIndexedDbStorageSyncHandler
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.sync.destination.*
import it.evadid.workbook.sync.destination.SyncDestinationForKey
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Failure, Success}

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
      () => localCache.readValue.map(triples => { require(triples != null && triples.entries != null && !triples.entries.contains(null), "The language cache is null"); triples }),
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

  private def addTriplesAndStoreToCache(loadedSources: Set[LanguageMapInputSource], loadedTriples: ParsedTriples): Unit = {
    addTriples(loadedSources, loadedTriples)
    if (loadedTriples.size > 0) {
      scala.util.Try(localCache.storeValue(fullInfo.homepageInfoNow().languageMapStore.parsedTriples))
        .fold(Future.failed, identity).recover { case scala.util.control.NonFatal(error) =>
          syncLogger.logExceptionWarn("Could not persist language cache", error)
          false
        }
    }
  }

  private def ensureDefaultLanguageSourcesLoaded(): Future[?] = {
    val snapFiles: Set[LanguageMapInputSource] = Set(
      LanguageMapFileBasedSourceInfo(fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"programs/20260704Snap/locale/lang-de.js"), "originalSnap", LanguageScope.Only(German), ec),
      LanguageMapFileBasedSourceInfo(fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"programs/20260704Snap/locale/lang-dk.js"), "originalSnap", LanguageScope.Only(Danish), ec)
      //LanguageMapFileBasedSourceInfo(fileFactory.relativeToResourceFolder(s"programs/20260704Snap/locale/lang-en.js"), "originalSnap", LanguageScope.Only(English), ec),
    ).flatMap(LanguageMapSourceFileBased.forSnapFile(_, str => str))

    def evaLangDir(dirName: String, suffixes: Set[String]): EvaDirectorySource =
      EvaDirectorySource(dirName, fullInfo.contentControl.fileFactory.relativeToTechnicalResources(s"/languageMaps/eva/${dirName}"), suffixes)

    val defaultEvaFiles: Set[LanguageMapInputSource] = Set(
      LanguageMapInputSource.forEvaLanguageMapFiles(AvailableLanguageMaps.suffixesByDirectory.map((name, suffixes) => evaLangDir(name, suffixes)).toSet)
    )
    ensureLanguageSourcesLoaded(snapFiles ++ defaultEvaFiles)
  }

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
