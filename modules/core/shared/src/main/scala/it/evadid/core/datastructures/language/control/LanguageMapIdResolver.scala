package it.evadid.core.datastructures.language.control

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap.withSecond
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.core.util.logging.Logger

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

/** Resolves language-map IDs for the current [[LanguageSelection]]; `logger` reports ids it cannot resolve. */
trait LanguageMapIdResolver(private val selection: ObservableValue[LanguageSelection], logger: Logger) {

  private given ExecutionContext = ExecutionContext.global

  def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]]

  def selectionFuture(): Future[LanguageSelection] = selection.currentValueOrWaitForUpdate

  def languageFuture(): Future[HumanLanguage] = selectionFuture().map(_.human)

  /** Every human language's text for the selected programming language. */
  def resolveTranslations(id: LanguageMapContentId): Future[LanguageMap[HumanLanguage]] =
    resolveMap(id).zip(selectionFuture()).map((map, current) => map.withSecond(current.programming))

  def resolveToString(id: LanguageMapContentId): Future[String] =
    resolveMap(id).zip(selectionFuture()).map((map, current) => map.resolveText(current))

  def resolveAll(ids: Seq[LanguageMapContentId]): Future[(Map[LanguageMapContentId, String], HumanLanguage)] =
    resolveToStrings(ids).flatMap(resMap => languageFuture().map(lang => (resMap, lang)))

  private def resolveEntry(id: LanguageMapContentId): Future[Option[(LanguageMapContentId, String)]] =
    Try(resolveToString(id)).fold(Future.failed, identity).map(text => Some(id -> text)).recover {
      case NonFatal(error) =>
        logger.logWarn(s"Could not resolve language map $id: ${error.getMessage}")
        None
    }

  def resolveToStrings(ids: Seq[LanguageMapContentId]): Future[Map[LanguageMapContentId, String]] =
    Future.traverse(ids)(resolveEntry).map(_.flatten.toMap)
}
