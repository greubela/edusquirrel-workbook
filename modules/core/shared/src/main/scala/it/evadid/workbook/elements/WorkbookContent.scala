package it.evadid.workbook.elements

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent, LanguageMapContentId, LanguageTexts}
import it.evadid.workbook.elements.WorkbookContent.*
import upickle.default.*

import upickle.implicits.key

/** Anything a workbook shows as content: language-map text, code or images (by id, as a map or hard-coded), several of those one after another, or content derived from programs and drawings under a name ([[WorkbookContent.DerivedContent]]). Content displays, choices,
  * matching and sorting all hold it, and its texts come from [[content]]; the client shows it in one way (`WorkbookContentView`, framed as a preview
  * by `WorkbookContentPreview`).
  */
sealed trait WorkbookContent derives ReadWriter {

  /** The content this shows in `texts`: an entry's, its own translations', a hard-coded text, the label of named
    * content, or the parts of combined content one after another in their common format (Markdown where they differ).
    */
  def content(texts: LanguageTexts): LanguageMapContent = this match {
    case IdBasedContent(id) => texts.content(id)
    case named: NamedContent => named.label.content(texts)
    case LanguageMapBasedContent(map) =>
      map.resolve(texts.selection).getOrElse(LanguageMapContent.plain(map.resolveText(texts.selection)))
    case HardcodedContent(text) => LanguageMapContent.plain(text)
    case CombinedContent(parts) =>
      val contents = parts.map(_.content(texts))
      val formats = contents.map { case text: LanguageMapContent.Text => Some(text.format); case _ => None }.distinct
      LanguageMapContent.Text(contents.map(_.asString).mkString(CombinedContent.separator),
        formats match { case Seq(Some(format)) => format; case _ => LanguageMapContent.TextFormat.Markdown })
  }

  /** The text this shows in `texts`; see [[content]]. */
  def text(texts: LanguageTexts): String = content(texts).asString

  /** The programming language of content that is code in one language for every human language (see
    * [[WorkbookContent.code]]); `None` for anything else.
    */
  def codeLanguage: Option[ProgrammingLanguage] = this match {
    case LanguageMapBasedContent(map) => map.entries.map(_.content).distinct match {
      case Seq(LanguageMapContent.Code(language, _)) => Some(language)
      case _ => None
    }
    case _ => None
  }
}


object WorkbookContent {


  def apply(languageMap: LanguageMap[HumanLanguage]): WorkbookContent = {
    LanguageMapBasedContent(languageMap)
  }

  def apply(id: LanguageMapContentId): WorkbookContent = {
    IdBasedContent(id)
  }

  /** `code` in `language`, the same in every human language: a language map whose one entry is code. */
  def code(language: ProgrammingLanguage, code: String): WorkbookContent =
    LanguageMapBasedContent(LanguageMap.universal[HumanLanguage](LanguageMapContent.Code(language, code)))

  @key("LanguageMapBasedContent")
  case class LanguageMapBasedContent(languageMap: LanguageMap[HumanLanguage]) extends WorkbookContent derives ReadWriter

  @key("HardcodedContent")
  case class HardcodedContent(str: String) extends WorkbookContent derives ReadWriter

  /** Several contents shown one after another, e.g. the explanations of all options of a choice. */
  @key("CombinedContent")
  case class CombinedContent(parts: Seq[WorkbookContent]) extends WorkbookContent derives ReadWriter

  object CombinedContent {
    /** Between the texts of the parts when shown as one text. */
    val separator: String = "\n\n"
  }

  /** Content shown under a name, which names it for screen readers and wherever only text can be shown. */
  sealed trait NamedContent extends WorkbookContent derives ReadWriter {
    def label: WorkbookContent
  }

  /** Content derived from a source and shown in a view ([[ContentView]]): a program, a drawing, a comparison, the steps
    * of a drawing, a console or a program's data. Its sources may refer to other exercises of the same workbook, which
    * the workbook checks on loading ([[it.evadid.workbook.elements.structure.ContentReferences]]).
    */
  @key("DerivedContent")
  case class DerivedContent(label: WorkbookContent, view: ContentView) extends NamedContent derives ReadWriter

  /** `content` and the parts it shows one after another. */
  def flattened(content: WorkbookContent): Seq[WorkbookContent] = content match {
    case CombinedContent(parts) => content +: parts.flatMap(flattened)
    case other => Seq(other)
  }

  @key("IdBasedContent")
  case class IdBasedContent(id: LanguageMapContentId) extends WorkbookContent derives ReadWriter

}
