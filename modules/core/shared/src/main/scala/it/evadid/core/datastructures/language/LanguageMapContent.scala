package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.util.error.SerializedException
import upickle.default.*

/** What one language-map entry holds; it knows how it is displayed. */
sealed trait LanguageMapContent {
  /** The content as plain text, for prompts, tooltips and other text-only uses. */
  def asString: String
}

object LanguageMapContent {

  enum TextFormat {
    case Plain
    /** Plain text whose underscores are filled in with values the caller supplies. */
    case Template
    case Markdown
    case Html
  }

  final case class Text(text: String, format: TextFormat) extends LanguageMapContent {
    def asString: String = text

    /** The text with each place, a run of underscores, replaced by the next of `values` (`[?]` once they run out):
      * the one way language-map texts take values ([language-map texts](../../../../../../../../../../docs/architecture/language-map-texts.md)).
      */
    def filledIn(values: Seq[String]): String = if format == TextFormat.Template then text.filledIn(values) else text
  }

  final case class Code(programmingLanguage: ProgrammingLanguage, code: String) extends LanguageMapContent {
    def asString: String = code
  }

  /** An image: an absolute URL, or a path relative to the workbook resources, with its caption (shown below it and as
    * its alternative text) and its copyright, which every image names ([[CopyrightInfo.unknownCopyrightInfo]] where
    * it is not known) and whose known parts are shown as its credit ([[CopyrightInfo.credit]]).
    */
  final case class Image(source: String, caption: Option[Text], copyright: CopyrightInfo) extends LanguageMapContent {
    def asString: String = source
  }

  object Image {
    /** Whether `source` names its scheme (`https:`, `data:`, …) rather than a workbook resource. */
    def isAbsolute(source: String): Boolean = source.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*")

    /** An image of `source` without caption, of unknown copyright. */
    def untitled(source: String): Image = Image(source, None, CopyrightInfo.unknownCopyrightInfo)

    /** `content` read as an image: other content as the source of an [[untitled]] one. */
    def of(content: LanguageMapContent): Image = content match {
      case image: Image => image
      case other => untitled(other.asString)
    }
  }

  def plain(text: String): Text = Text(text, TextFormat.Plain)

  /** A place for a value in a template ([[Text.filledIn]]) or a block keyword. */
  private val place = "_+".r

  /** How many places for values `template` has. */
  def places(template: String): Int = place.findAllIn(template).size

  extension (template: String) {
    /** A template already in words with its places filled by `values` in order, as [[Text.filledIn]] fills it. */
    def filledIn(values: Seq[String]): String = {
      val parts = template.split("_+", -1).toSeq
      parts.head + parts.tail.zipWithIndex.map((part, index) => values.lift(index).getOrElse("[?]") + part).mkString
    }
  }

  /** Authored names: a string is plain text, an object names its kind with its only key. */
  private val formatKeys: Seq[(String, TextFormat)] =
    Seq("template" -> TextFormat.Template, "markdown" -> TextFormat.Markdown, "html" -> TextFormat.Html)
  private val codeKey = "code"
  private val imageKey = "image"
  private val captionKey = "caption"
  private val copyrightKey = "copyright"

  private def programmingLanguage(name: String): ProgrammingLanguage =
    AppLanguage.programmingLanguages.find(_.name.equalsIgnoreCase(name.trim))
      .getOrElse(throw SerializedException(s"Unknown programming language '$name' (known: ${AppLanguage.programmingLanguages.map(_.name).mkString(", ")})"))

  /** Code is one string or an array of lines. */
  private def codeText(value: ujson.Value): String = value match {
    case ujson.Str(code) => code
    case ujson.Arr(lines) if lines.forall(_.strOpt.nonEmpty) => lines.map(_.str).mkString("\n")
    case other => throw SerializedException(s"Code is a string or an array of lines, not $other")
  }

  /** Text per programming language: `{"byProgrammingLanguage": {"Snap": value, "other": value}}`. */
  private val byProgrammingLanguageKey = "byProgrammingLanguage"
  /** The variant of a [[byProgrammingLanguageKey]] value for every programming language it does not name. */
  private val otherLanguagesKey = "other"

  /** The contents of one authored value: `"text"`, `{"markdown": "…"}`, `{"html": "…"}`, `{"template": "…"}`,
    * `{"image": "…", "caption": text, "copyright": {"licence": …, "author": …}}` (the caption optional, see
    * [[CopyrightInfo.readAuthored]]), `{"code": {"Python": "…", "Java": ["line", …]}}` (one content per programming
    * language) or `{"byProgrammingLanguage": {"Snap": value, "other": value}}` (a text or image value per programming
    * language, `other` for the languages it does not name).
    */
  def readAuthored(value: ujson.Value): Seq[LanguageMap.Entry[ProgrammingLanguage]] = value match {
    case ujson.Obj(fields) if fields.size == 1 && fields.head._1.equalsIgnoreCase(byProgrammingLanguageKey) => fields.head._2 match {
      case ujson.Obj(variants) if variants.nonEmpty => variants.toSeq.map { (language, inner) =>
        val scope = if language.equalsIgnoreCase(otherLanguagesKey) then LanguageScope.AllLanguages else LanguageScope.Only(programmingLanguage(language))
        readAuthored(inner) match {
          case Seq(LanguageMap.Entry(LanguageScope.AllLanguages, content: (Text | Image))) => LanguageMap.Entry[ProgrammingLanguage](scope, content)
          case _ => throw SerializedException(s"A variant of '$byProgrammingLanguageKey' is a text or an image, not $inner")
        }
      }
      case other => throw SerializedException(s"'$byProgrammingLanguageKey' needs an object from programming language (or '$otherLanguagesKey') to a value, not $other")
    }
    case _ => readSingle(value)
  }

  /** One value without variants per programming language: code has one content per language, others are for all. */
  private def readSingle(value: ujson.Value): Seq[LanguageMap.Entry[ProgrammingLanguage]] = value match {
    case ujson.Str(text) => Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.AllLanguages, plain(text)))
    case ujson.Obj(fields) if fields.keys.exists(_.equalsIgnoreCase(imageKey)) => Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.AllLanguages, image(fields.toMap)))
    case ujson.Obj(fields) if fields.size == 1 =>
      val (key, inner) = fields.head
      if key.equalsIgnoreCase(codeKey) then inner match {
        case ujson.Obj(variants) if variants.nonEmpty =>
          variants.toSeq.map { (language, code) =>
            val parsed = programmingLanguage(language)
            LanguageMap.Entry[ProgrammingLanguage](LanguageScope.Only(parsed), Code(parsed, codeText(code)))
          }
        case other => throw SerializedException(s"'$codeKey' needs an object from programming language to code, not $other")
      } else formatKeys.find(_._1.equalsIgnoreCase(key)) match {
        case Some((_, format)) => Seq(LanguageMap.Entry[ProgrammingLanguage](LanguageScope.AllLanguages,
          Text(inner.strOpt.getOrElse(throw SerializedException(s"'$key' needs a string")), format)))
        case None => throw SerializedException(s"Unknown content kind '$key' (use ${(formatKeys.map(_._1) :+ imageKey :+ codeKey :+ byProgrammingLanguageKey).mkString(", ")})")
      }
    case other => throw SerializedException(s"A language-map value is a string or an object with one key, not $other")
  }

  /** An authored image: its source, optional caption (any text) and copyright. */
  private def image(fields: Map[String, ujson.Value]): Image = {
    def field(name: String): Option[ujson.Value] = fields.collectFirst { case (key, value) if key.equalsIgnoreCase(name) => value }
    fields.keys.find(key => !Seq(imageKey, captionKey, copyrightKey).exists(_.equalsIgnoreCase(key))).foreach(key =>
      throw SerializedException(s"An image has '$imageKey', '$captionKey' and '$copyrightKey', not '$key'"))
    val source = field(imageKey).flatMap(_.strOpt).filter(_.trim.nonEmpty)
      .getOrElse(throw SerializedException(s"'$imageKey' needs a URL or path"))
    val caption = field(captionKey).map(value => readSingle(value) match {
      case Seq(LanguageMap.Entry(_, text: Text)) => text
      case _ => throw SerializedException(s"'$captionKey' needs a text, not $value")
    })
    val copyright = field(copyrightKey).map(CopyrightInfo.readAuthored)
      .getOrElse(throw SerializedException(s"'$imageKey' needs '$copyrightKey' (${CopyrightInfo.authoredForm})"))
    Image(source, caption, copyright)
  }

  /** One content in the authored vocabulary of [[readAuthored]]. */
  def writeAuthored(content: LanguageMapContent): ujson.Value = content match {
    case Text(text, TextFormat.Plain) => ujson.Str(text)
    case Text(text, format) => ujson.Obj(formatKeys.find(_._2 == format).get._1 -> ujson.Str(text))
    case Code(language, code) => ujson.Obj(codeKey -> ujson.Obj(language.name -> ujson.Str(code)))
    case Image(source, caption, copyright) => ujson.Obj.from(Seq(imageKey -> ujson.Str(source)) ++
      caption.map(text => captionKey -> writeAuthored(text)) :+ (copyrightKey -> CopyrightInfo.writeAuthored(copyright)))
  }

  /** The variants of one key in one human language as one authored value, as [[readAuthored]] reads it back: code
    * together under `code`, a text for every programming language as itself, other texts under `byProgrammingLanguage`.
    */
  def writeAuthored(variants: Seq[LanguageMap.Entry[ProgrammingLanguage]]): ujson.Value = {
    val codes = variants.collect { case LanguageMap.Entry(_, Code(language, code)) => language.name -> ujson.Str(code) }
    if codes.nonEmpty then ujson.Obj(codeKey -> ujson.Obj.from(codes.sortBy(_._1)))
    else variants match {
      case Seq(LanguageMap.Entry(LanguageScope.AllLanguages, content)) => writeAuthored(content)
      case _ => ujson.Obj(byProgrammingLanguageKey -> ujson.Obj.from(variants.map(variant => variant.scope match {
        case LanguageScope.Only(language) => language.name -> writeAuthored(variant.content)
        case LanguageScope.AllLanguages => otherLanguagesKey -> writeAuthored(variant.content)
      }).sortBy((name, _) => (name == otherLanguagesKey, name))))
    }
  }

  given ReadWriter[LanguageMapContent] = readwriter[ujson.Value].bimap[LanguageMapContent](writeAuthored, value =>
    readSingle(value).map(_.content) match {
      case Seq(content) => content
      case contents => throw SerializedException(s"One language-map content expected, found ${contents.size}")
    })
}
