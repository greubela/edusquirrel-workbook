package it.evadid.workbook.support

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The language-map entries a workbook (or any value built of products and collections) names in one language map. */
object LanguageMapUsage {
  /** The keys of the entries of the language map `group` that `value` names, in order and with repetitions. */
  def keys(value: Any, group: String): List[String] = ids(value).filter(_.languageMapId == group.toLowerCase).map(_.entryKey)

  /** The language-map entries of every map that `value` names, in order and with repetitions. */
  def ids(value: Any): List[LanguageMapContentId] = value match {
    case id: LanguageMapContentId => List(id)
    case values: IterableOnce[?] => values.iterator.toList.flatMap(ids)
    case product: Product => product.productIterator.toList.flatMap(ids)
    case _ => Nil
  }
}
