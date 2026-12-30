package it.evadid.core.datastructures.language.serialization.abstractions

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.*
import it.evadid.core.util.error.SerializedException

/** One authored translation: the content of `contentId` for `language` and `programmingLanguage` (code for its own
  * language, text for the programming languages its variant names, else for all).
  */
final case class LanguageMapEntry(contentId: LanguageMapContentId, language: LanguageScope[HumanLanguage],
    programmingLanguage: LanguageScope[ProgrammingLanguage], content: LanguageMapContent) {
  content match {
    case code: LanguageMapContent.Code => require(programmingLanguage == LanguageScope.Only(code.programmingLanguage),
      s"Code for ${code.programmingLanguage} is for its own language, not $programmingLanguage")
    case _ =>
  }

  /** Entries with the same key replace each other. */
  lazy val overrideKey: (LanguageMapContentId, LanguageScope[HumanLanguage], LanguageScope[ProgrammingLanguage]) =
    (contentId, language, programmingLanguage)

  def asMapEntry: LanguageMap.Entry[HumanAndProgrammingLanguage] =
    LanguageMap.Entry[HumanAndProgrammingLanguage](CombinedLanguage(language, programmingLanguage), content)
}

object LanguageMapEntry {

  /** `code` for its programming language. */
  def code(contentId: LanguageMapContentId, language: LanguageScope[HumanLanguage], code: LanguageMapContent.Code): LanguageMapEntry =
    LanguageMapEntry(contentId, language, LanguageScope.Only(code.programmingLanguage), code)

  /** The entries of one authored value ([[LanguageMapContent.readAuthored]]) in the map of `language`. Text per
    * programming language is translated text, so the language-independent map holds none: there it would tie with a
    * human language's text for every programming language.
    */
  def authored(contentId: LanguageMapContentId, language: LanguageScope[HumanLanguage], value: ujson.Value): Seq[LanguageMapEntry] = {
    val variants = LanguageMapContent.readAuthored(value)
    if language == LanguageScope.AllLanguages && variants.exists(variant => variant.scope.isSpecific && !variant.content.isInstanceOf[LanguageMapContent.Code]) then
      throw SerializedException("Text per programming language belongs in each human language's map, not the universal one")
    variants.map(variant => LanguageMapEntry(contentId, language, variant.scope, variant.content))
  }
}
