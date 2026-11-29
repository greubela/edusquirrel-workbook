package it.evadid.core.datastructures.language.serialization

import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageScope
import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples
import it.evadid.util.logging.Logger

import scala.concurrent.{ExecutionContext, Future}

trait LanguageMapInputSource {

  def loadAllTriples(logger: Logger): Future[ParsedTriples]

}

object LanguageMapInputSource {

  case class LanguageMapFileBasedSourceInfo
  (
    fileDescription: FileDescription,
    associatedLanguageMapName: String,
    language: LanguageScope[HumanLanguage],
    ec: ExecutionContext
  )

  def forEvaLanguageMapFiles(directoryNames: Set[EvaDirectorySource])(implicit ec: ExecutionContext): LanguageMapCollectionSource = {
    val files: Set[LanguageMapInputSource] = directoryNames.flatMap { source =>
      source.availableFileSuffixes.flatMap { suffix =>
        languageByEvaFileSuffix.get(suffix).flatMap(language => buildEvaReader(source, language, suffix, ec))
      }
    }
    LanguageMapCollectionSource(files, ec)
  }

  case class EvaDirectorySource(languageMapName: String, dirFileDescription: FileDescription,
                                availableFileSuffixes: Set[String])

  /** `map-universal.json` holds the entries that do not depend on the human language. */
  private lazy val languageByEvaFileSuffix: Map[String, LanguageScope[HumanLanguage]] = Map(
    "en" -> English, "de" -> German, "fr" -> French, "ua" -> Ukrainian,
    "ru" -> Russian, "tr" -> Turkish, "dk" -> Danish, "es" -> Spanish
  ).view.mapValues(LanguageScope.Only(_)).toMap + ("universal" -> LanguageScope.AllLanguages)

  private def buildEvaReader(source: EvaDirectorySource, language: LanguageScope[HumanLanguage], languageSuffix: String, ec: ExecutionContext): Option[LanguageMapSourceFileBased] =
    source.dirFileDescription.getChildrenFile(s"map-${languageSuffix}.json")
      .map(LanguageMapFileBasedSourceInfo(_, source.languageMapName, language, ec))
      .flatMap(LanguageMapSourceFileBased.forEvaFile)

}
