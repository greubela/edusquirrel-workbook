package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage, Python}

/** The languages a viewer currently reads: one value per language dimension. */
final case class LanguageSelection(human: HumanLanguage, programming: ProgrammingLanguage) {
  def withHuman(language: HumanLanguage): LanguageSelection = copy(human = language)

  def withProgramming(language: ProgrammingLanguage): LanguageSelection = copy(programming = language)
}

object LanguageSelection {
  val defaultHuman: HumanLanguage = English
  val defaultProgramming: ProgrammingLanguage = Python
  val default: LanguageSelection = LanguageSelection(defaultHuman, defaultProgramming)
}
