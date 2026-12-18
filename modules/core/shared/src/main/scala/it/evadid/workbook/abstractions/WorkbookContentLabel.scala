package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The language maps of workbook content whose entries renderers and editors name in code, e.g.
  * `WorkbookContentLabel.DigitalWorkbooks("evacuationTitle")` for `digitalWorkbooks/evacuationTitle`. Each key is a
  * literal where it is named; chrome and editor labels are [[WorkbookLabel]] and [[InteractionEditorLabel]].
  */
enum WorkbookContentLabel(val languageMapId: String) {
  case DigitalWorkbooks extends WorkbookContentLabel("digitalWorkbooks")
  case BlockchainWorkbook extends WorkbookContentLabel("blockchainWorkbook")
  case CompressionWorkbook extends WorkbookContentLabel("compressionWorkbook")

  /** This map's entry `key`. */
  def apply(key: String): LanguageMapContentId = LanguageMapContentId(languageMapId, key)
}
