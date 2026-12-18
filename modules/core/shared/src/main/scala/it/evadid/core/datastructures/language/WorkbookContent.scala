package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.WorkbookContent.*
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}
import upickle.implicits.key

/** Anything a workbook shows as content: language-map text, code or images (by id, as a map or hard-coded), several
  * of those one after another, or content derived from programs and drawings under a name ([[WorkbookContent.DerivedContent]]). Content displays, choices,
  * matching and sorting all hold it, and the client shows it in one way (`WorkbookContentView`, framed as a preview
  * by `WorkbookContentPreview`).
  */
sealed trait WorkbookContent derives ReadWriter {

  def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String]

}


object WorkbookContent {


  def apply(languageMap: LanguageMap[HumanLanguage]): WorkbookContent = {
    LanguageMapBasedContent(languageMap)
  }

  def apply(id: LanguageMapContentId): WorkbookContent = {
    IdBasedContent(id)
  }

  @key("LanguageMapBasedContent")
  case class LanguageMapBasedContent(languageMap: LanguageMap[HumanLanguage]) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] =
      resolver.selectionFuture().map(languageMap.resolveText)
  }

  @key("HardcodedContent")
  case class HardcodedContent(str: String) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] = Future {
      str
    }
  }

  /** Several contents shown one after another, e.g. the explanations of all options of a choice. */
  @key("CombinedContent")
  case class CombinedContent(parts: Seq[WorkbookContent]) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] =
      Future.sequence(parts.map(_.getInLanguage(resolver))).map(_.mkString(CombinedContent.separator))
  }

  object CombinedContent {
    /** Between the texts of the parts when shown as one text. */
    val separator: String = "\n\n"
  }

  /** Content shown under a name, which names it for screen readers and wherever only text can be shown. */
  sealed trait NamedContent extends WorkbookContent derives ReadWriter {
    def label: WorkbookContent

    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] =
      label.getInLanguage(resolver)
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
  case class IdBasedContent(id: LanguageMapContentId) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] = {
      resolver.resolveToString(id)
    }
  }

}
