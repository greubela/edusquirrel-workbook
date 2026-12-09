package it.evadid.core.datastructures.language.serialization.abstractions

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.*
import it.evadid.core.util.io.Serializer
import upickle.default.*

/** Collected language-map entries, from which the language maps are built. */
final case class ParsedTriples(entries: Set[LanguageMapEntry]) {

  /** `other`'s entries replace these entries with the same [[LanguageMapEntry.overrideKey]]. */
  def withOverrides(other: ParsedTriples): ParsedTriples = {
    val replaced = other.entries.map(_.overrideKey)
    ParsedTriples(entries.filterNot(entry => replaced.contains(entry.overrideKey)) ++ other.entries)
  }

  lazy val size: Int = entries.size

  override lazy val toString: String = s"ParsedTriples($size entries)"

  /** One map per content ID, its entries in a deterministic order. */
  def createMapsFromTriples(): Map[LanguageMapContentId, LanguageMap[HumanAndProgrammingLanguage]] =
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

  /** Saved per content ID as `[id, [[language, content], …]]`, with content in the authored vocabulary. */
  given rw: ReadWriter[ParsedTriples] =
    readwriter[Seq[(LanguageMapContentId, Seq[(LanguageScope[HumanLanguage], LanguageMapContent)])]].bimap[ParsedTriples](
      triples => triples.entries.groupBy(_.contentId).toSeq.map((id, group) => id -> group.toSeq.map(entry => entry.language -> entry.content)),
      grouped => ParsedTriples(grouped.flatMap((id, contents) => contents.map((language, content) => LanguageMapEntry(id, language, content))).toSet))

  val serializer: Serializer[ParsedTriples] = Serializer.fromUpickleJson(using rw)
}
