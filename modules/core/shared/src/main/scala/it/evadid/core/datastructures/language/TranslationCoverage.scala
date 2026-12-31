package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.util.text.Percent

/** How many of the reference language's texts a human language translates: `translated` of `reference`. The
  * reference is the fallback language ([[LanguageSelection.defaultHuman]]), whose text replaces a missing one.
  */
final case class TranslationCoverage(translated: Int, reference: Int) {

  /** Without reference texts (for example while the maps load) there is nothing to miss. */
  def share: Double = if reference == 0 then 1.0 else translated.toDouble / reference

  /** The share in whole percent, 100 only for a complete translation. */
  def percent: Int = if reference == 0 then 100 else Percent.roundedDown(translated, reference)

  def status: TranslationStatus =
    if reference > 0 && translated == 0 then TranslationStatus.Unsupported
    else if share >= TranslationCoverage.completeShare then TranslationStatus.Complete
    else TranslationStatus.Partial
}

enum TranslationStatus {
  case Complete, Partial, Unsupported
}

object TranslationCoverage {

  /** The one definition of a complete translation: at least this share of the reference texts. */
  val completeShare: Double = 0.95

  /** Every human language's coverage of the reference texts in the language maps `areas` (language-map IDs).
    * Language-independent (universal) entries count for no language.
    */
  def of(triples: ParsedTriples, areas: Set[String]): Map[HumanLanguage, TranslationCoverage] = {
    val wanted = areas.map(_.toLowerCase)
    val written: Map[HumanLanguage, Set[LanguageMapContentId]] = triples.entries.toSeq.collect {
      case LanguageMapEntry(id, LanguageScope.Only(language), _, _) if wanted.contains(id.languageMapId) => language -> id
    }.groupMap(_._1)(_._2).view.mapValues(_.toSet).toMap
    val reference = written.getOrElse(LanguageSelection.defaultHuman, Set.empty)
    AppLanguage.humanLanguages.map(language =>
      language -> TranslationCoverage(written.getOrElse(language, Set.empty).count(reference.contains), reference.size)).toMap
  }
}
