package it.evadid.core.datastructures.language

import upickle.default.ReadWriter
import upickle.implicits.key

/** A text to show, not yet in words. Core names texts this way where they arise; only the client puts them into words,
  * with the current language's texts ([[in]], [messages](../../../../../../../../../../docs/architecture/messages.md#translations)).
  * [[technical]] is a language-free form for logs and exception messages.
  */
enum MessageText derives ReadWriter {
  /** The language-map entry `id` with the values of its places: a template's runs of underscores take `args` in order
    * ([[LanguageMapContent.Text.filledIn]]).
    */
  @key("entry") case Entry(id: LanguageMapContentId, args: Vector[MessageArg] = Vector.empty)
  /** A text no language map holds, shown as given: an exception's message, or code as it is written (`move()`), never
    * words core writes itself.
    */
  @key("untranslated") case Untranslated(text: String)

  /** The text in words: an entry's content, found by `content` (the contents of one language), with its places filled
    * by the arguments in order, nested texts in the same language.
    */
  def in(content: LanguageMapContentId => LanguageMapContent): String = this match {
    case Untranslated(stated) => stated
    case Entry(id, args) => content(id) match {
      case text: LanguageMapContent.Text => text.filledIn(args.map(_.in(content)))
      case other => other.asString
    }
  }

  /** The entry and its arguments, e.g. `interactioneditor/message-unsupported(class Dog, …)`; an untranslated text as
    * given.
    */
  def technical: String = this match {
    case Entry(id, args) if args.isEmpty => id.fullId
    case Entry(id, args) => args.map(_.technical).mkString(s"${id.fullId}(", ", ", ")")
    case Untranslated(text) => text
  }
}

object MessageText {
  /** The language map holding the texts core names, as entries `Message-<key>` beside the interaction editors' labels
    * ([[it.evadid.workbook.abstractions.InteractionEditorLabel]]).
    */
  val languageMapId = "interactionEditor"

  /** The entry `Message-<key>`. */
  def entryId(key: String): LanguageMapContentId = LanguageMapContentId(languageMapId, s"Message-$key")
}

/** The value of a place in a [[MessageText.Entry]]. */
enum MessageArg derives ReadWriter {
  /** Shown as given: code as written, a name. */
  @key("code") case Code(text: String)
  /** A number, e.g. a line or a count. */
  @key("number") case Number(value: Int)
  /** Another text, in the same language, e.g. the reason of an unsupported statement. */
  @key("text") case Text(text: MessageText)
  /** Other texts, in the same language, joined by `separator`. */
  @key("texts") case Texts(texts: Vector[MessageText], separator: String)

  /** The value in words, nested texts in the language whose contents `content` finds ([[MessageText.in]]). */
  def in(content: LanguageMapContentId => LanguageMapContent): String = this match {
    case Code(written) => written
    case Number(value) => value.toString
    case Text(nested) => nested.in(content)
    case Texts(nested, separator) => nested.map(_.in(content)).mkString(separator)
  }

  def technical: String = this match {
    case Code(text) => text
    case Number(value) => value.toString
    case Text(text) => text.technical
    case Texts(texts, separator) => texts.map(_.technical).mkString(separator)
  }
}
