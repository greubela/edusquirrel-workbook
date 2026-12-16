package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import upickle.default.ReadWriter

/** A key over two language dimensions; the second dimension is the stronger preference (see [[LanguageKey]]). */
final case class CombinedLanguage[A, B](first: A, second: B)

object CombinedLanguage {
  given [A: ReadWriter, B: ReadWriter]: ReadWriter[CombinedLanguage[A, B]] =
    upickle.default.readwriter[(A, B)].bimap[CombinedLanguage[A, B]](key => (key.first, key.second), CombinedLanguage(_, _))
}

/** The key of authored language maps: text for every programming language, code for one. */
type HumanAndProgrammingLanguage = CombinedLanguage[HumanLanguage, ProgrammingLanguage]
