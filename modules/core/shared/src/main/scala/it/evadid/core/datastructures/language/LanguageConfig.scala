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

  /** The selection the workbook opens with: its default, else the global default if offered, else its first language. */
  lazy val initialSelection: LanguageSelection = LanguageSelection(
    LanguageConfig.preferred(defaultHumanLanguage, availableHumanLanguages, LanguageSelection.defaultHuman),
    LanguageConfig.preferred(defaultProgrammingLanguage, availableProgrammingLanguages, LanguageSelection.defaultProgramming))
}

object LanguageConfig {
  private def preferred[L](default: Option[L], available: Seq[L], global: L): L =
    default.orElse(Option.when(available.isEmpty || available.contains(global))(global)).getOrElse(available.head)
}
