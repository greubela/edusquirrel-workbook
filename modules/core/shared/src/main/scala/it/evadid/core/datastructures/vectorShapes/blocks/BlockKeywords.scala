package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.language.LanguageMapContentId

/** The headers of C-blocks and hat blocks in the display language, as templates: each run of `_` marks where the
  * condition, count or variable goes, in the language's word order. The texts are the entries
  * `BlockKeyword-<keyword>` of the `blockKeywords` language map; a keyword without text shows only its values.
  */
final case class BlockKeywords(templates: Map[BlockKeywords.Keyword, String]) {
  def apply(keyword: BlockKeywords.Keyword): String = templates.getOrElse(keyword, "")
}

object BlockKeywords {
  val languageMapId = "blockKeywords"

  enum Keyword(key: String) {
    case IfThen extends Keyword("BlockKeyword-IfThen")
    case Else extends Keyword("BlockKeyword-Else")
    case RepeatTimes extends Keyword("BlockKeyword-RepeatTimes")
    case RepeatWhile extends Keyword("BlockKeyword-RepeatWhile")
    // As Snap's dictionaries (lang-xx.js) translate its `set` and `when … clicked` blocks.
    case SetTo extends Keyword("BlockKeyword-SetTo")
    case WhenFlagClicked extends Keyword("BlockKeyword-WhenFlagClicked")
    case ForEachIn extends Keyword("BlockKeyword-ForEachIn")

    def id: LanguageMapContentId = LanguageMapContentId(languageMapId, key)
  }

  val empty: BlockKeywords = BlockKeywords(Map.empty)

  def from(text: Keyword => String): BlockKeywords = BlockKeywords(Keyword.values.map(keyword => keyword -> text(keyword)).toMap)
}
