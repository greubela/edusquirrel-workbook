package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.LanguageMap.Entry
import upickle.default.*

/** Content per language key `K`, as ordered scoped entries. An entry covers every key its scope names; a more
  * specific entry beats a language-independent one, and among equally specific entries the earlier one wins.
  */
final case class LanguageMap[K](entries: Seq[Entry[K]])(using val keys: LanguageKey[K]) {

  /** The content for exactly `key`, without falling back to another language. */
  def contentIn(key: K): Option[LanguageMapContent] = LanguageMap.winner(entries, key).map(entries(_).content)

  /** The text for exactly `key`, or a note naming the available languages. */
  def getInLanguage(key: K): String = contentIn(key).map(_.asString).getOrElse(s"[no $key (available: ${availableLanguages.mkString(", ")})]")

  lazy val availableLanguages: Seq[K] = keys.all.filter(key => entries.exists(entry => keys.covers(entry.scope, key)))

  /** The content for `selection`: its first candidate key with content, else any content of this map. */
  def resolve(selection: LanguageSelection): Option[LanguageMapContent] =
    keys.candidates(selection).iterator.flatMap(contentIn).nextOption().orElse(entries.headOption.map(_.content))

  def resolveText(selection: LanguageSelection): String =
    resolve(selection).map(_.asString).getOrElse(s"[no content (selected: ${selection.human}, ${selection.programming})]")

  /** This map's entries before `fallback`'s, keeping only entries that win for some key: `fallback` fills the keys
    * this map does not cover as specifically.
    */
  def withFallback(fallback: LanguageMap[K]): LanguageMap[K] = {
    val combined = entries ++ fallback.entries

    val winners = keys.all.flatMap(LanguageMap.winner(combined, _)).toSet
    LanguageMap(combined.indices.filter(winners.contains).map(combined))
  }

  override def toString: String = entries.map(entry => s"${entry.scope} -> ${entry.content}").mkString("LanguageMap(", ", ", ")")
}

object LanguageMap {

  final case class Entry[K](scope: ScopeOf[K], content: LanguageMapContent)

  def empty[K: LanguageKey]: LanguageMap[K] = LanguageMap(Nil)

  /** The index of the entry that holds `key`'s content: the most specific entry covering it, the earliest among equals. */
  private def winner[K](entries: Seq[Entry[K]], key: K)(using keys: LanguageKey[K]): Option[Int] =
    entries.indices.filter(index => keys.covers(entries(index).scope, key)).maxByOption(index => keys.specificity(entries(index).scope))

  /** `content` for every language. */
  def universal[K](content: LanguageMapContent)(using keys: LanguageKey[K]): LanguageMap[K] =
    LanguageMap(Seq(Entry[K](keys.everyLanguage, content)))

  def universalMap[K](text: String)(using keys: LanguageKey[K]): LanguageMap[K] = universal(LanguageMapContent.plain(text))

  def mapBasedLanguageMap[K](translations: Map[K, String])(using keys: LanguageKey[K]): LanguageMap[K] =
    tabulate(translations.view.mapValues(LanguageMapContent.plain).toMap)

  def mapBasedLanguageMapWithFallback[K: LanguageKey](translations: Map[K, String], fallback: String): LanguageMap[K] =
    mapBasedLanguageMap(translations).withFallback(universalMap(fallback))

  /** One entry per key in display order; content shared by every key becomes one language-independent entry. */
  def tabulate[K](contents: Map[K, LanguageMapContent])(using keys: LanguageKey[K]): LanguageMap[K] =
    contents.values.toSeq.distinct match {
      case Seq(shared) if keys.all.forall(contents.contains) => LanguageMap(Seq(Entry[K](keys.everyLanguage, shared)))
      case _ => LanguageMap(keys.all.flatMap(key => contents.get(key).map(content => Entry[K](keys.exactly(key), content))))
    }

  /** Per key both maps cover, the first map's text followed by the second's. */
  def concatLanguageMaps[K: LanguageKey](first: LanguageMap[K], second: LanguageMap[K]): LanguageMap[K] =
    tabulate(first.keys.all.flatMap { key =>
      first.contentIn(key).zip(second.contentIn(key)).map((a, b) => key -> concatenated(a, b))
    }.toMap)

  private def concatenated(first: LanguageMapContent, second: LanguageMapContent): LanguageMapContent = (first, second) match {
    case (LanguageMapContent.Text(a, format), LanguageMapContent.Text(b, other)) if format == other => LanguageMapContent.Text(a + b, format)
    case _ => LanguageMapContent.plain(first.asString + second.asString)
  }

  /** Saved as `[[scope, content], …]` with content in the authored vocabulary of [[LanguageMapContent]]. */
  given [K](using keys: LanguageKey[K]): ReadWriter[LanguageMap[K]] = {
    given ReadWriter[ScopeOf[K]] = keys.scopeReadWriter

    readwriter[Seq[(ScopeOf[K], LanguageMapContent)]].bimap[LanguageMap[K]](
      _.entries.map(entry => entry.scope -> entry.content),
      pairs => LanguageMap(pairs.map((scope, content) => Entry[K](scope, content))))
  }

  extension [A](map: LanguageMap[A]) {
    /** This map for every value of a second dimension, e.g. text that is the same for every programming language. */
    def forEverySecond[B](using first: LanguageKey[A], second: LanguageKey[B]): LanguageMap[CombinedLanguage[A, B]] =
      LanguageMap(map.entries.map(entry => Entry[CombinedLanguage[A, B]](CombinedLanguage(entry.scope, second.everyLanguage), entry.content)))
  }

  extension [A, B](map: LanguageMap[CombinedLanguage[A, B]]) {
    /** The first dimension's map for one value of the second, e.g. each human language's text for Java. */
    def withSecond(value: B)(using first: LanguageKey[A], second: LanguageKey[B]): LanguageMap[A] =
      LanguageMap(map.entries.filter(entry => second.covers(entry.scope.second, value))
        .sortBy(entry => -second.specificity(entry.scope.second))
        .map(entry => Entry[A](entry.scope.first, entry.content)))
  }
}
