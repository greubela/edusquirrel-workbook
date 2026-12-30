package it.evadid.core.datastructures.language.serialization

import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageScope
import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples
import it.evadid.core.util.logging.Logger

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

  /** The language maps of `directoryNames`; `logger` reports files that cannot be read as a language map. */
  def forEvaLanguageMapFiles(logger: Logger, directoryNames: Set[EvaDirectorySource])(implicit ec: ExecutionContext): LanguageMapCollectionSource = {
    val files: Set[LanguageMapInputSource] = directoryNames.flatMap { source =>
      source.availableFileSuffixes.flatMap { suffix =>
        languageByEvaFileSuffix.get(suffix).flatMap(language => buildEvaReader(logger, source, language, suffix, ec))
      }
    }
    LanguageMapCollectionSource(files, ec)
  }

  case class EvaDirectorySource(languageMapName: String, dirFileDescription: FileDescription,
      availableFileSuffixes: Set[String])

  /** The suffix of `language`'s map file (`map-<suffix>.json`): `map-universal.json` holds the entries that do not
    * depend on the human language.
    */
  def evaFileSuffix(language: LanguageScope[HumanLanguage]): String = language match {
    case LanguageScope.Only(human) => human.localeCode
    case LanguageScope.AllLanguages => "universal"
  }

  /** The human language of each map file suffix ([[evaFileSuffix]]). */
  lazy val languageByEvaFileSuffix: Map[String, LanguageScope[HumanLanguage]] =
    (humanLanguages.map(LanguageScope.Only(_)) :+ LanguageScope.AllLanguages).map(language => evaFileSuffix(language) -> language).toMap

  private def buildEvaReader(logger: Logger, source: EvaDirectorySource, language: LanguageScope[HumanLanguage], languageSuffix: String, ec: ExecutionContext): Option[LanguageMapSourceFileBased] =
    source.dirFileDescription.getChildrenFile(s"map-${languageSuffix}.json")
      .map(LanguageMapFileBasedSourceInfo(_, source.languageMapName, language, ec))
      .flatMap(LanguageMapSourceFileBased.forEvaFile(logger, _))

}
