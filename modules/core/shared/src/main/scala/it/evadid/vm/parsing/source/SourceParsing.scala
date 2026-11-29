package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.storage.AsyncDataCache
import it.evadid.util.logging.derived.ConsoleLogger

import scala.concurrent.{ExecutionContext, Future}

/** The single parsing entry for Java, Python and Snap text. The returned source exposes the pipeline's steps as
  * lazy values: `structured` (tolerant fastparse lexing and declarations, accepts unfinished and invalid code),
  * `syntax` (the language grammar, or a located [[SyntaxFailure]]) and `parsed` (the shared expression tree).
  * Typed models (e.g. a Snap document) enter the converters directly. Recent sources are reused from an
  * [[AsyncDataCache]]; parsing itself stays synchronous.
  */
object SourceParsing {
  /** A language this pipeline reads, typed by the source it produces. */
  sealed abstract class SourceLanguage[S <: ParsedSource](val language: ProgrammingLanguage, private[source] val create: String => S)
  object SourceLanguage {
    @upickle.implicits.key("Java")
    case object Java extends SourceLanguage[JavaSource](AppLanguage.Java, JavaSource(_))
    @upickle.implicits.key("Python")
    case object Python extends SourceLanguage[PythonSource](AppLanguage.Python, PythonSource(_))
    @upickle.implicits.key("Snap")
    case object Snap extends SourceLanguage[SnapSource](AppLanguage.SnapLanguage, SnapSource(_))
  }

  // Snap projects can embed large assets. Their owner keeps the stages; the shared cache must not retain them.
  private val maxCachedCharacters = 256 * 1024

  /** The latest parsed sources. Parsing happens on the caller's thread; results enter the cache as known outputs. */
  private object recent extends AsyncDataCache[(SourceLanguage[?], String), ParsedSource](ConsoleLogger("SourceParsing"),
      capacity = Some(32)) {
    override protected def executeLoading(key: (SourceLanguage[?], String))(ec: ExecutionContext): Future[ParsedSource] =
      Future.successful(key._1.create(key._2))
    override protected def formatInputForLogging(key: (SourceLanguage[?], String)): String = s"${key._1} source of ${key._2.length} characters"
    override protected def formatOutputForLogging(source: ParsedSource): String = source.getClass.getSimpleName
  }

  def parse[S <: ParsedSource](source: String, language: SourceLanguage[S]): S =
    if source.length > maxCachedCharacters then language.create(source)
    else {
      val key = (language, source)
      recent.getSyncIfInCache(key, loadIfNotPresent = false).getOrElse {
        val created = language.create(source)
        recent.informAboutResult(key, created)
        created
      }.asInstanceOf[S]
    }
}
