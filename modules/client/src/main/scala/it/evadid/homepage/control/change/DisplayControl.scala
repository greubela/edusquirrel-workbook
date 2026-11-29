package it.evadid.homepage.control.change

import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.homepage.webElements.HtmlAppElement

case class DisplayControl(fullInfo: FullInfo) {

  def closeFullscreen(): Unit = updateDisplay(_.copy(fullscreenElement = None))

  def setFullscreen(element: HtmlAppElement): Unit =
    updateDisplay(_.copy(fullscreenElement = Some(element)))

  def updateDisplay(func: AllDisplayInfo => AllDisplayInfo): Unit =
    fullInfo.homepage.updateDisplay(func)

  def changeHumanLanguage(language: HumanLanguage): Unit =
    fullInfo.homepage.updateLanguageSelection(_.withHuman(language))

  def changeProgrammingLanguage(language: ProgrammingLanguage): Unit =
    fullInfo.homepage.updateLanguageSelection(_.withProgramming(language))
}
