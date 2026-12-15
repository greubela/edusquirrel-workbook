package it.evadid.core.datastructures.language

import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.SerializedException
import upickle.default.*

/** Which languages of one dimension a language-map entry applies to. */
enum LanguageScope[+L <: AppLanguage] {
  /** Content written for exactly this language. */
  case Only(language: L)

  /** Content that does not depend on this dimension, such as code without comments or a file name. */
  case AllLanguages extends LanguageScope[Nothing]

  def covers(language: AppLanguage): Boolean = this match {
    case Only(own) => own == language
    case AllLanguages => true
  }

  def isSpecific: Boolean = this != AllLanguages
}

object LanguageScope {

  /** Saved as the language's name, or as the literal [[allLanguagesName]]. */
  val allLanguagesName = "AllLanguages"

  given [L <: AppLanguage](using language: ReadWriter[L]): ReadWriter[LanguageScope[L]] =
    readwriter[ujson.Value].bimap[LanguageScope[L]](
      {
        case Only(value) => writeJs(value)
        case AllLanguages => ujson.Str(allLanguagesName)
      },
      {
        case ujson.Str(`allLanguagesName`) => AllLanguages
        case value: ujson.Str => Only(JsonText.read[L](value))
        case other => throw SerializedException(s"A language scope is a language name or '$allLanguagesName', not $other")
      })
}
