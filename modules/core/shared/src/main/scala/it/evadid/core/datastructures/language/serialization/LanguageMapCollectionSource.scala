package it.evadid.core.datastructures.language.serialization

import it.evadid.core.datastructures.language.serialization.abstractions.ParsedTriples
import it.evadid.core.util.logging.Logger

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scala.util.control.NonFatal

case class LanguageMapCollectionSource(inputSources: Set[LanguageMapInputSource], ec: ExecutionContext) extends LanguageMapInputSource {

  given ExecutionContext = ec

  def loadTriples(logger: Logger, source: LanguageMapInputSource): Future[ParsedTriples] =
    if inputSources.isEmpty then Future.successful(ParsedTriples.empty)
    else Try(source.loadAllTriples(logger)).fold(Future.failed, identity).recover {
      case NonFatal(error) =>
        logger.logExceptionWarn(s"Ignoring triples of source $source because of error", error)
        ParsedTriples.empty
    }

  override def loadAllTriples(logger: Logger): Future[ParsedTriples] = {
    if inputSources.isEmpty then {
      logger.logWarn("Ignoring input source collection (collection is empty)")
      Future.successful(ParsedTriples.empty)
    } else {
      logger.logInfo(s"Fetching language maps from ${inputSources.size} sources")
      Future.traverse(inputSources)(source => loadTriples(logger, source)).map { sources =>
        ParsedTriples(sources.flatMap(_.entries))
      }
    }
  }
}
