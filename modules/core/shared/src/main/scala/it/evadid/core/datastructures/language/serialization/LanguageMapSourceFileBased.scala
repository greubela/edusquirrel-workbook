package it.evadid.core.datastructures.language.serialization

import it.evadid.core.datastructures.file.{FileDescription, LoadedFile}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.LanguageMapFileBasedSourceInfo
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.util.logging.Logger

import scala.annotation.tailrec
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

  /** Snap's translation scripts (`SnapTranslator.dict.xx = { ...SnapTranslator.dict.xx, "key": "value", ... };`): the
    * string entries of the script's object literal. Its spread, comments and either kind of JavaScript string literal are
    * read, as in the files TurtleStitch extends with its own entries.
    */
  def forSnapFile(info: LanguageMapFileBasedSourceInfo, mapKeys: String => String): Option[LanguageMapSourceFileBased] =
    Some(LanguageMapSourceFileBased(info, (logger, file) => parseSnapJS(logger, file, mapKeys)))

  private def parseSnapJS(logger: Logger, loadedFile: LoadedFile, mapKeys: String => String): Seq[(String, ujson.Value)] = try {
    SnapDictionaryReader.entries(loadedFile.fileDataAsUtf8String).map((key, value) => mapKeys(key) -> ujson.Str(value))
  } catch case NonFatal(e) => {
    logger.logExceptionWarn("error while parsing snap js file", e)
    Nil
  }

  /** Reads the object literal of a Snap translation script; anything but string entries, a spread and comments in it
    * is an error.
    */
  private object SnapDictionaryReader {
    /** The entries by key; as in JavaScript, a key written twice has its later value. */
    def entries(script: String): Seq[(String, String)] = {
      val start = script.indexOf('{')
      require(start >= 0, "a Snap translation script holds an object literal")
      val written = Iterator.unfold(Option(start + 1)) {
        case None => None
        case Some(position) =>
          val at = skipIgnored(script, position)
          require(at < script.length, "the object literal of a Snap translation script is closed")
          script.charAt(at) match {
            case '}' => None
            case ',' => Some(None -> Some(at + 1))
            case '.' if script.startsWith("...", at) =>
              Some(None -> Some(skipWhile(script, at + 3, c => c.isLetterOrDigit || c == '_' || c == '$' || c == '.')))
            case _ =>
              val (key, afterKey) = string(script, at)
              val colon = skipIgnored(script, afterKey)
              require(colon < script.length && script.charAt(colon) == ':', s"a ':' follows the key $key")
              val (value, afterValue) = string(script, skipIgnored(script, colon + 1))
              Some(Some(key -> value) -> Some(afterValue))
          }
      }.flatten.toSeq
      written.groupMapReduce(_._1)(_._2)((_, later) => later).toSeq
    }

    private def skipWhile(text: String, from: Int, keep: Char => Boolean): Int =
      Iterator.iterate(from)(_ + 1).find(at => at >= text.length || !keep(text.charAt(at))).get

    /** The position after whitespace and comments. */
    private def skipIgnored(text: String, from: Int): Int = {
      val at = skipWhile(text, from, _.isWhitespace)
      if text.startsWith("//", at) then skipIgnored(text, skipWhile(text, at, c => c != '\n'))
      else if text.startsWith("/*", at) then
        val end = text.indexOf("*/", at + 2)
        require(end >= 0, "a comment in a Snap translation script is closed")
        skipIgnored(text, end + 2)
      else at
    }

    /** A JavaScript string literal at `from` and the position after it. */
    private def string(text: String, from: Int): (String, Int) = {
      require(from < text.length && (text.charAt(from) == '"' || text.charAt(from) == '\''),
        s"a string literal at offset $from of a Snap translation script")
      val quote = text.charAt(from)
      // `pieces`: the literal's characters as read so far, last first.
      @tailrec
      def read(at: Int, pieces: List[String]): (String, Int) = {
        require(at < text.length, "a string literal of a Snap translation script is closed")
        text.charAt(at) match {
          case `quote` => pieces.reverse.mkString -> (at + 1)
          case '\\' =>
            require(at + 1 < text.length, "an escape of a Snap translation script is complete")
            val (escaped, length) = text.charAt(at + 1) match {
              case 'u' => Integer.parseInt(text.substring(at + 2, at + 6), 16).toChar.toString -> 6
              case 'x' => Integer.parseInt(text.substring(at + 2, at + 4), 16).toChar.toString -> 4
              case 'n' => "\n" -> 2
              case 't' => "\t" -> 2
              case 'r' => "\r" -> 2
              case 'b' => "\b" -> 2
              case 'f' => "\f" -> 2
              case '0' => "\u0000" -> 2
              case '\n' => "" -> 2
              case other => other.toString -> 2
            }
            read(at + length, escaped :: pieces)
          case other => read(at + 1, other.toString :: pieces)
        }
      }
      read(from + 1, Nil)
    }
  }

  private def parseJson(content: String): Seq[(String, ujson.Value)] = ujson.read(content).obj.toSeq

}
