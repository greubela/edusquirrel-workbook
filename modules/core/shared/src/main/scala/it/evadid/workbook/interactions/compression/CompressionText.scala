package it.evadid.workbook.interactions.compression

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookContentLabel.CompressionWorkbook

/** Where the compression workbook's lesson texts live: their keys follow the dotted paths of the lesson's source
  * (`lossless.task2.b.text` is `sourceLosslessTask2BText`), so a source text and its key can be found from each other.
  */
object CompressionText {
  def sourceKey(path: String): String = "source" + path.split('.').map(_.capitalize).mkString

  def source(path: String): LanguageMapContentId = CompressionWorkbook(sourceKey(path))
}
