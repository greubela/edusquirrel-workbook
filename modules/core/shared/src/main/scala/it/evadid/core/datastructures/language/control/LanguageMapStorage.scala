package it.evadid.core.datastructures.language.control

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.serialization.*
import it.evadid.core.datastructures.language.serialization.abstractions.*
import it.evadid.core.util.logging.Logger
import upickle.default.*

case class LanguageMapStorage
(
    parsedTriples: ParsedTriples,
    loadedSources: Set[LanguageMapInputSource]
) {

  def languageMaps: Map[LanguageMapContentId, LanguageMap[HumanAndProgrammingLanguage]] = parsedTriples.languageMaps

  private def languageCoverage(maps: Map[LanguageMapContentId, LanguageMap[HumanAndProgrammingLanguage]]): String = {
    val counts = maps.toList.map((id, map) => id -> map.entries.size)
    (counts.minByOption(_._2), counts.maxByOption(_._2)) match {
      case (Some((fewestId, fewestCount)), Some((mostId, mostCount))) =>
        s"$fewestId has the fewest entries ($fewestCount) and $mostId the most entries ($mostCount)"
      case _ => "no maps are present"
    }
  }

  /** Adds `additionalTriples` from `additionalSources`. Triples that change no entry (a refresh that loads what the
    * cache held) keep the same [[parsedTriples]], so that their maps are not built again.
    */
  def withLoadedTriples(logger: Logger, additionalSources: IterableOnce[LanguageMapInputSource], additionalTriples: ParsedTriples): LanguageMapStorage = {
    val unionTriples: ParsedTriples = parsedTriples.withOverrides(additionalTriples)
    val newStorage = LanguageMapStorage(unionTriples, loadedSources ++ additionalSources)
    if !(unionTriples eq parsedTriples) then {
      val stats = languageCoverage(newStorage.languageMaps)
      logger.logInfo(s"Increased Language Map Storage from ${parsedTriples.size} to ${newStorage.parsedTriples.size} triples, (stats: ${stats})!")
      if unionTriples.mixedKindIds.nonEmpty then
        logger.logWarn(s"Language maps mixing text and code entries: ${unionTriples.mixedKindIds.map(_.fullId).toSeq.sorted.mkString(", ")}")
    }
    newStorage
  }

  /** The entries of language-map group `group` replaced by `triples` (the workbook editor's texts, which an author may
    * also remove); other groups and the loaded sources stay.
    */
  def withGroupReplaced(group: String, triples: ParsedTriples): LanguageMapStorage =
    copy(parsedTriples = ParsedTriples(parsedTriples.entries.filterNot(_.contentId.languageMapId.equalsIgnoreCase(group)) ++
      triples.entries.filter(_.contentId.languageMapId.equalsIgnoreCase(group))))
}

object LanguageMapStorage {

  lazy val empty = LanguageMapStorage(ParsedTriples.empty, Set())

  def languageMapLoading(languageMapId: LanguageMapContentId): LanguageMap[HumanAndProgrammingLanguage] = {
    def text(human: LanguageScope[HumanLanguage], value: String) =
      LanguageMap.Entry[HumanAndProgrammingLanguage](CombinedLanguage(human, LanguageScope.AllLanguages), LanguageMapContent.plain(value))

    LanguageMap(Seq(
      text(LanguageScope.Only(English), s"[Language data loading: ${languageMapId.fullId}]"),
      text(LanguageScope.Only(German), s"[Sprachdaten werden geladen: ${languageMapId.fullId}]"),
      text(LanguageScope.AllLanguages, s"[${languageMapId.fullId}]")))
  }

  /** Saved as its triples; the loaded sources are not kept. */
  given rw: ReadWriter[LanguageMapStorage] = ParsedTriples.rw.bimap[LanguageMapStorage](_.parsedTriples, LanguageMapStorage(_, Set()))

}
