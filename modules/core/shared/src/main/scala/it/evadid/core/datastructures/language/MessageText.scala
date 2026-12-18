package it.evadid.core.datastructures.language

import upickle.default.ReadWriter
import upickle.implicits.key

/** A text to show, not yet in words. Core names texts this way where they arise; only the client puts them into words,
  * with the current language's texts ([[in]], [messages](../../../../../../../../../../docs/messages.md#translations)).
  * [[technical]] is a language-free form for logs and exception messages.
  */
enum MessageText derives ReadWriter {
  /** The language-map entry `id` with its placeholders' `args` (`{name}` in the entry is `args("name")`). */
  @key("entry") case Entry(id: LanguageMapContentId, args: Map[String, MessageArg] = Map.empty)
  /** A text no language map holds, shown as given: an exception's message, never a text core writes itself. */
  @key("untranslated") case Untranslated(text: String)

  /** The entry and its arguments, e.g. `interactioneditor/message-unsupported(name=class Dog, reason=…)`; an
    * untranslated text as given.
    */

  /** The text in words: an entry's text, found by `text` (the texts of one language), with each placeholder `{name}`
    * filled by its argument, nested texts in the same language; a placeholder without argument stays as written.
    */
  def in(text: LanguageMapContentId => String): String = this match {
    case Untranslated(stated) => stated
    case Entry(id, args) =>
      MessageText.placeholder.replaceAllIn(text(id), found => scala.util.matching.Regex.quoteReplacement(
        args.get(found.group(1)).fold(found.matched)(_.in(text))))
  }

  def technical: String = this match {
    case Entry(id, args) if args.isEmpty => id.fullId
    case Entry(id, args) => args.toSeq.sortBy(_._1).map((name, arg) => s"$name=${arg.technical}").mkString(s"${id.fullId}(", ", ", ")")
    case Untranslated(text) => text
  }
}

object MessageText {
  private val placeholder = "\\{(\\w+)\\}".r
}

/** A placeholder's value in a [[MessageText.Entry]]. */
enum MessageArg derives ReadWriter {
  /** Shown as given: code as written, a name. */
  @key("code") case Code(text: String)
  /** A number, e.g. a line or a count. */
  @key("number") case Number(value: Int)
  /** Another text, in the same language, e.g. the reason of an unsupported statement. */
  @key("text") case Text(text: MessageText)
  /** Other texts, in the same language, joined by `separator`. */
  @key("texts") case Texts(texts: Vector[MessageText], separator: String)

  /** The value in words, nested texts in the language whose texts `text` finds ([[MessageText.in]]). */
  def in(text: LanguageMapContentId => String): String = this match {
    case Code(written) => written
    case Number(value) => value.toString
    case Text(nested) => nested.in(text)
    case Texts(nested, separator) => nested.map(_.in(text)).mkString(separator)
  }

  def technical: String = this match {
    case Code(text) => text
    case Number(value) => value.toString
    case Text(text) => text.technical
    case Texts(texts, separator) => texts.map(_.technical).mkString(separator)
  }
}
