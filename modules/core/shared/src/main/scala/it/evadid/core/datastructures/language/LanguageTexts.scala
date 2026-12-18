package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap.withSecond
import it.evadid.core.datastructures.language.control.LanguageMapStorage

/** The loaded language maps (`maps` finds one by id) read for one [[LanguageSelection]]: the one lookup of language-map texts. The client's
  * views read it as a signal (`HomepageSignalInfo.texts`), core through
  * [[it.evadid.workbook.abstractions.ExecutionContextInformation.languageTexts]], which is that signal
  * ([language-map texts](../../../../../../../../../../docs/language-map-texts.md)).
  */
final class LanguageTexts(maps: LanguageMapContentId => Option[LanguageMap[HumanAndProgrammingLanguage]], val selection: LanguageSelection) {

  def human: HumanLanguage = selection.human

  /** The content of `id` for the selection; `None` while its map is not loaded or where it has none. */
  def contentOption(id: LanguageMapContentId): Option[LanguageMapContent] = maps(id).flatMap(_.resolve(selection))

  /** The content of `id` for the selection, a placeholder naming `id` while its map loads or where it has none. */
  def content(id: LanguageMapContentId): LanguageMapContent =
    contentOption(id).orElse(Option.when(maps(id).isEmpty)(LanguageMapStorage.languageMapLoading(id)).flatMap(_.resolve(selection)))
      .getOrElse(LanguageMapContent.plain(s"[${id.fullId}]"))

  /** The text of `id`; see [[content]]. */
  def text(id: LanguageMapContentId): String = content(id).asString

  /** The text of `id` with a template's places filled by `values` in order ([[LanguageMapContent.Text.filledIn]]). */
  def text(id: LanguageMapContentId, values: Seq[String]): String = content(id) match {
    case text: LanguageMapContent.Text => text.filledIn(values)
    case other => other.asString
  }

  /** `message` in words ([[MessageText.in]]). */
  def message(message: MessageText): String = message.in(content)

  /** Every human language's content of `id` for the selected programming language; `None` while its map is not loaded. */
  def translations(id: LanguageMapContentId): Option[LanguageMap[HumanLanguage]] =
    maps(id).map(_.withSecond(selection.programming))

  /** The content workbook content shows: an entry's, its own translations', a hard-coded text, the label of named
    * content, or the parts of combined content one after another in their common format (Markdown where they differ).
    */
  def content(workbookContent: WorkbookContent): LanguageMapContent = workbookContent match {
    case WorkbookContent.IdBasedContent(id) => content(id)
    case named: WorkbookContent.NamedContent => content(named.label)
    case WorkbookContent.LanguageMapBasedContent(map) =>
      map.resolve(selection).getOrElse(LanguageMapContent.plain(map.resolveText(selection)))
    case WorkbookContent.HardcodedContent(text) => LanguageMapContent.plain(text)
    case WorkbookContent.CombinedContent(parts) =>
      val contents = parts.map(content)
      val formats = contents.map { case text: LanguageMapContent.Text => Some(text.format); case _ => None }.distinct
      LanguageMapContent.Text(contents.map(_.asString).mkString(WorkbookContent.CombinedContent.separator),
        formats match { case Seq(Some(format)) => format; case _ => LanguageMapContent.TextFormat.Markdown })
  }

  /** The text of workbook content; see [[content]]. */
  def text(workbookContent: WorkbookContent): String = content(workbookContent).asString
}
