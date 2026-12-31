package it.evadid.workbook.support

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The language-map entries a workbook (or any value built of products and collections) names in one language map. */
object LanguageMapUsage {
  /** The keys of the entries of the language map `group` that `value` names, in order and with repetitions. */
  def keys(value: Any, group: String): List[String] = value match {
    case id: LanguageMapContentId => if id.languageMapId == group.toLowerCase then List(id.entryKey) else Nil
    case values: IterableOnce[?] => values.iterator.toList.flatMap(keys(_, group))
    case product: Product => product.productIterator.toList.flatMap(keys(_, group))
    case _ => Nil
  }
}
