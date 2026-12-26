package it.evadid.core.datastructures.language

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

  /** An image: an absolute URL, or a path relative to the workbook resources. */
  final case class Image(source: String) extends LanguageMapContent {
    def asString: String = source

    /** Whether `source` names its scheme (`https:`, `data:`, …) rather than a workbook resource. */
    def isAbsolute: Boolean = source.matches("^[A-Za-z][A-Za-z0-9+.-]*:.*")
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

  private def programmingLanguage(name: String): ProgrammingLanguage =
    AppLanguage.programmingLanguages.find(_.name.equalsIgnoreCase(name.trim))
      .getOrElse(throw SerializedException(s"Unknown programming language '$name' (known: ${AppLanguage.programmingLanguages.map(_.name).mkString(", ")})"))

  /** Code is one string or an array of lines. */
  private def codeText(value: ujson.Value): String = value match {
    case ujson.Str(code) => code
    case ujson.Arr(lines) if lines.forall(_.strOpt.nonEmpty) => lines.map(_.str).mkString("\n")
    case other => throw SerializedException(s"Code is a string or an array of lines, not $other")
  }

  /** The contents of one authored value: `"text"`, `{"markdown": "…"}`, `{"html": "…"}`, `{"template": "…"}`,
    * `{"image": "…"}` or `{"code": {"Python": "…", "Java": ["line", …]}}` (one content per programming language).
    */
  def readAuthored(value: ujson.Value): Seq[LanguageMapContent] = value match {
    case ujson.Str(text) => Seq(plain(text))
    case ujson.Obj(fields) if fields.size == 1 =>
      val (key, inner) = fields.head
      if key.equalsIgnoreCase(codeKey) then inner match {
        case ujson.Obj(variants) if variants.nonEmpty =>
          variants.toSeq.map((language, code) => Code(programmingLanguage(language), codeText(code)))
        case other => throw SerializedException(s"'$codeKey' needs an object from programming language to code, not $other")
      } else if key.equalsIgnoreCase(imageKey) then
        Seq(Image(inner.strOpt.filter(_.trim.nonEmpty).getOrElse(throw SerializedException(s"'$imageKey' needs a URL or path"))))
      else formatKeys.find(_._1.equalsIgnoreCase(key)) match {
        case Some((_, format)) => Seq(Text(inner.strOpt.getOrElse(throw SerializedException(s"'$key' needs a string")), format))
        case None => throw SerializedException(s"Unknown content kind '$key' (use ${(formatKeys.map(_._1) :+ imageKey :+ codeKey).mkString(", ")})")
      }
    case other => throw SerializedException(s"A language-map value is a string or an object with one key, not $other")
  }

  /** One content in the authored vocabulary of [[readAuthored]]. */
  def writeAuthored(content: LanguageMapContent): ujson.Value = content match {
    case Text(text, TextFormat.Plain) => ujson.Str(text)
    case Text(text, format) => ujson.Obj(formatKeys.find(_._2 == format).get._1 -> ujson.Str(text))
    case Code(language, code) => ujson.Obj(codeKey -> ujson.Obj(language.name -> ujson.Str(code)))
    case Image(source) => ujson.Obj(imageKey -> ujson.Str(source))
  }

  given ReadWriter[LanguageMapContent] = readwriter[ujson.Value].bimap[LanguageMapContent](writeAuthored, value =>
    readAuthored(value) match {
      case Seq(content) => content
      case contents => throw SerializedException(s"One language-map content expected, found ${contents.size}")
    })
}
