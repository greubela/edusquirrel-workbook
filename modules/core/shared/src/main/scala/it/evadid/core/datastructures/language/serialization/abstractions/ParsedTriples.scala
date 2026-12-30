package it.evadid.core.datastructures.language.serialization.abstractions

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.*
import it.evadid.core.util.io.Serializer
import upickle.default.*

/** Collected language-map entries, from which the language maps are built. */
final case class ParsedTriples(entries: Set[LanguageMapEntry]) {

  /** `other`'s entries replace these entries with the same [[LanguageMapEntry.overrideKey]]; these triples themselves
    * where that changes no entry (a refresh that loads what the cache held), so that the maps built from them stay.
    */
  def withOverrides(other: ParsedTriples): ParsedTriples = {
    val replaced = other.entries.map(_.overrideKey)
    val merged = entries.filterNot(entry => replaced.contains(entry.overrideKey)) ++ other.entries
    if merged == entries then this else ParsedTriples(merged)
  }

  lazy val size: Int = entries.size

  override lazy val toString: String = s"ParsedTriples($size entries)"

  /** One map per content ID, its entries in a deterministic order; built once per triples. */
  lazy val languageMaps: Map[LanguageMapContentId, LanguageMap[HumanAndProgrammingLanguage]] =
    entries.groupBy(_.contentId).map((id, group) => id -> LanguageMap(group.toSeq.sortBy(_.toString).map(_.asMapEntry)))

  /** Content IDs with both text and code entries, which no single display element can show. */
  lazy val mixedKindIds: Set[LanguageMapContentId] =
    entries.groupBy(_.contentId).collect {
      case (id, group) if group.exists(isCode) && !group.forall(isCode) => id
    }.toSet

  private def isCode(entry: LanguageMapEntry): Boolean = entry.content.isInstanceOf[LanguageMapContent.Code]
}

object ParsedTriples {

  val empty: ParsedTriples = ParsedTriples(Set.empty)

  /** Saved per content ID as `[id, [[language, programming language, content], …]]`, with content in the authored
    * vocabulary; a cache in the earlier form without programming language fails to read and is refreshed.
    */
  given rw: ReadWriter[ParsedTriples] =
  readwriter[Seq[(LanguageMapContentId, Seq[(LanguageScope[HumanLanguage], LanguageScope[ProgrammingLanguage], LanguageMapContent)])]].bimap[ParsedTriples](
    triples => triples.entries.groupBy(_.contentId).toSeq.map((id, group) =>
      id -> group.toSeq.map(entry => (entry.language, entry.programmingLanguage, entry.content))),
    grouped => ParsedTriples(grouped.flatMap((id, contents) => contents.map((language, programming, content) =>
      LanguageMapEntry(id, language, programming, content))).toSet))

  val serializer: Serializer[ParsedTriples] = Serializer.fromUpickleJson(using rw)
}
