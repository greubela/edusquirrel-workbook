package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.Offering
import upickle.default.*

/** The languages a workbook offers and opens with; only programming workbooks name programming languages. */
final case class LanguageConfig(
    availableHumanLanguages: Seq[HumanLanguage],
    defaultHumanLanguage: Option[HumanLanguage] = None,
    availableProgrammingLanguages: Seq[ProgrammingLanguage] = Nil,
    defaultProgrammingLanguage: Option[ProgrammingLanguage] = None
) derives ReadWriter {
  // Repeated as WorkbookEdits.setLanguages' refusal NoHumanLanguage, the editor's message to the author; this check
  // guards decoding and every other construction, which have no one to tell.
  require(availableHumanLanguages.nonEmpty, "A workbook offers at least one human language")
  require(defaultHumanLanguage.forall(availableHumanLanguages.contains), s"Default $defaultHumanLanguage is not offered")
  require(defaultProgrammingLanguage.forall(availableProgrammingLanguages.contains), s"Default $defaultProgrammingLanguage is not offered")

  /** The selection the workbook opens with, per dimension ([[Offering.opening]]): the user's preferred language
    * (`UserConfig.preferredHumanLanguage`, `preferredProgrammingLanguage`) if offered, else its default, else `current`
    * if offered, else the global default. Without programming languages, the current one is kept.
    */
  def selectionOpening(current: LanguageSelection, preferredHuman: Option[HumanLanguage] = None,
      preferredProgramming: Option[ProgrammingLanguage] = None): LanguageSelection = LanguageSelection(
    Offering.opening(preferredHuman, defaultHumanLanguage, availableHumanLanguages, current.human, LanguageSelection.defaultHuman),
    Offering.opening(preferredProgramming, defaultProgrammingLanguage, availableProgrammingLanguages, current.programming,
      LanguageSelection.defaultProgramming))
}
