package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.WorkbookContent.*
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}

sealed trait WorkbookContent derives ReadWriter {

  def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String]

}


object WorkbookContent {


  def apply(languageMap: LanguageMap[HumanLanguage]): WorkbookContent = {
    LanguageMapBasedContent(languageMap)
  }

  def apply(str: String): WorkbookContent = {
    println("[UGLY WARN] LanguageMapContent: Hardcoded string!")
    HardcodedContent(str)
  }

  def apply(id: LanguageMapContentId): WorkbookContent = {
    IdBasedContent(id)
  }

  @upickle.implicits.key("LanguageMapBasedContent")
  case class LanguageMapBasedContent(languageMap: LanguageMap[HumanLanguage]) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] =
      resolver.selectionFuture().map(languageMap.resolveText)
  }

  @upickle.implicits.key("HardcodedContent")
  case class HardcodedContent(str: String) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] = Future {
      str
    }
  }

  /** Several contents shown one after another, e.g. the explanations of all options of a choice. */
  @upickle.implicits.key("CombinedContent")
  case class CombinedContent(parts: Seq[WorkbookContent]) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] =
      Future.sequence(parts.map(_.getInLanguage(resolver))).map(_.mkString(CombinedContent.separator))
  }

  object CombinedContent {
    /** Between the texts of the parts when shown as one text. */
    val separator: String = "\n\n"
  }

  @upickle.implicits.key("IdBasedContent")
  case class IdBasedContent(id: LanguageMapContentId) extends WorkbookContent derives ReadWriter {
    override def getInLanguage(resolver: LanguageMapIdResolver)(implicit ec: ExecutionContext): Future[String] = {
      resolver.resolveToString(id)
    }
  }

}
