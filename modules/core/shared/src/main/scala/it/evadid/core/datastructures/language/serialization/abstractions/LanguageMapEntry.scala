package it.evadid.core.datastructures.language.serialization.abstractions

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.*

/** One authored translation: the content of `contentId` for `language`. */
final case class LanguageMapEntry(contentId: LanguageMapContentId, language: LanguageScope[HumanLanguage], content: LanguageMapContent) {

  /** The programming language this entry is written for; text applies to every programming language. */
  lazy val programmingLanguage: LanguageScope[ProgrammingLanguage] = content match {
    case code: LanguageMapContent.Code => LanguageScope.Only(code.programmingLanguage)
    case _: (LanguageMapContent.Text | LanguageMapContent.Image) => LanguageScope.AllLanguages
  }

  /** Entries with the same key replace each other. */
  lazy val overrideKey: (LanguageMapContentId, LanguageScope[HumanLanguage], LanguageScope[ProgrammingLanguage]) =
    (contentId, language, programmingLanguage)

  def asMapEntry: LanguageMap.Entry[HumanAndProgrammingLanguage] =
    LanguageMap.Entry[HumanAndProgrammingLanguage](CombinedLanguage(language, programmingLanguage), content)
}
