package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import upickle.default.*

/** The languages a workbook offers and opens with; only programming workbooks name programming languages. */
final case class LanguageConfig(
                                 availableHumanLanguages: Seq[HumanLanguage],
                                 defaultHumanLanguage: Option[HumanLanguage] = None,
                                 availableProgrammingLanguages: Seq[ProgrammingLanguage] = Nil,
                                 defaultProgrammingLanguage: Option[ProgrammingLanguage] = None
                               ) derives ReadWriter {
  require(availableHumanLanguages.nonEmpty, "A workbook offers at least one human language")
  require(defaultHumanLanguage.forall(availableHumanLanguages.contains), s"Default $defaultHumanLanguage is not offered")
  require(defaultProgrammingLanguage.forall(availableProgrammingLanguages.contains), s"Default $defaultProgrammingLanguage is not offered")

  /** The selection the workbook opens with, per dimension: its default, else `current` if offered, else the global
    * default if offered, else its first language. Without programming languages, the current one is kept.
    */
  def selectionOpening(current: LanguageSelection): LanguageSelection = LanguageSelection(
    LanguageConfig.preferred(defaultHumanLanguage, availableHumanLanguages, current.human, LanguageSelection.defaultHuman),
    LanguageConfig.preferred(defaultProgrammingLanguage, availableProgrammingLanguages, current.programming, LanguageSelection.defaultProgramming))
}

object LanguageConfig {
  private def preferred[L](default: Option[L], available: Seq[L], current: L, global: L): L =
    if available.isEmpty then current
    else default.orElse(Seq(current, global).find(available.contains)).getOrElse(available.head)
}
