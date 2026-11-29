package it.evadid.core.datastructures.language.serialization

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.LanguageMapFileBasedSourceInfo
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.util.logging.Logger

import scala.concurrent.{ExecutionContext, Future}
import scala.util.*
import scala.util.control.NonFatal

/** One language-map file of `associatedLanguageMapName` holding the entries for `language`. */
trait LanguageMapSourceFileBased(
                                  fileDescription: FileDescription,
                                  val associatedLanguageMapName: String,
                                  val language: LanguageScope[HumanLanguage],
                                  val ec: ExecutionContext
                                ) extends LanguageMapInputSource {

  given ExecutionContext = ec

  private lazy val logName = s"LanguageMapSourceFileBased(${fileDescription.filenameWithExtension}: $associatedLanguageMapName/$language)"

  /** The entries of one authored value; a malformed value is reported and skipped. */
  private def entriesOf(logger: Logger, key: String, value: ujson.Value): Seq[LanguageMapEntry] =
    Try(LanguageMapContent.readAuthored(value).map(LanguageMapEntry(LanguageMapContentId(associatedLanguageMapName, key), language, _))) match {
      case Success(entries) => entries
      case Failure(error) =>
        logger.logWarn(s"$logName is ignoring entry '$key': ${error.getMessage}")
        Nil
    }

  private def loadFile(logger: Logger): Future[Option[LoadedFile]] =
    Try(fileDescription.loadData()).fold(Future.failed, identity).map(file => Some(file)).recover {
      case NonFatal(error) =>
        logger.logExceptionInfo(s"Could not fetch $logName because of IO Error: ${error.getMessage}",
          "A language-map source does not need to exist", error)
        None
    }

  private def parseTriples(logger: Logger, file: LoadedFile): ParsedTriples = {
    val values = if file.fileDataAsUtf8String.trim.isEmpty then Nil else parseValues(logger, file)
    val entries = values.flatMap((key, value) => entriesOf(logger, key, value)).toSet
    logger.logInfo(s"Read ${values.size} values from $logName (${entries.size} entries)")
    ParsedTriples(entries)
  }

  def loadAllTriples(logger: Logger): Future[ParsedTriples] = {
    logger.logInfo(s"Started loading triples for $logName")
    loadFile(logger).map {
      case Some(file) => parseTriples(logger, file)
      case None => ParsedTriples.empty
    }.recover {
      case NonFatal(error) =>
        logger.logExceptionWarn(s"Could not parse language-map source $logName", error)
        ParsedTriples.empty
    }
  }

  /** The file's authored values by key. */
  def parseValues(logger: Logger, file: LoadedFile): Seq[(String, ujson.Value)]

}

object LanguageMapSourceFileBased {

  def apply(info: LanguageMapFileBasedSourceInfo, parser: (Logger, LoadedFile) => Seq[(String, ujson.Value)]): LanguageMapSourceFileBased =
    new LanguageMapSourceFileBased(info.fileDescription, info.associatedLanguageMapName, info.language, info.ec) {
      override def parseValues(logger: Logger, loadedFile: LoadedFile): Seq[(String, ujson.Value)] = parser(logger, loadedFile)
    }

  def forEvaFile(info: LanguageMapFileBasedSourceInfo): Option[LanguageMapSourceFileBased] = {
    val extension = info.fileDescription.structure.extensionOrEmpty.toLowerCase
    extension match {
      case "json" => Some(apply(info, (_, file) => parseJson(file.fileDataAsUtf8String)))
      case _ =>
        println(s"Unsupported language-map extension '$extension'; expected JSON")
        None
    }
  }

  /** Snap's translation scripts: a JavaScript object literal of plain strings between a first and a last line. */
  def forSnapFile(info: LanguageMapFileBasedSourceInfo, mapKeys: String => String): Option[LanguageMapSourceFileBased] =
    Some(LanguageMapSourceFileBased(info, (logger, file) => parseSnapJS(logger, file, mapKeys)))

  private def parseSnapJS(logger: Logger, loadedFile: LoadedFile, mapKeys: String => String): Seq[(String, ujson.Value)] = try {
    val linesNonEmpty = loadedFile.fileDataAsUtf8String.split("\n").filter(_.nonEmpty)
    val adjusted = linesNonEmpty.slice(1, linesNonEmpty.size - 1).mkString("{", "\n", "}")
    parseJson(adjusted).collect { case (key, value: ujson.Str) => mapKeys(key) -> value }
  } catch case NonFatal(e) => {
    logger.logExceptionWarn("error while parsing snap js file", e)
    Nil
  }

  private def parseJson(content: String): Seq[(String, ujson.Value)] = ujson.read(content).obj.toSeq

}
