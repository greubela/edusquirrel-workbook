package it.evadid.homepage.control.change

import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.homepage.webElements.HtmlAppElement

case class DisplayControl(fullInfo: FullInfo) {

  def closeFullscreen(): Unit = updateDisplay(_.copy(fullscreenElement = None))

  def setFullscreen(element: HtmlAppElement): Unit =
    updateDisplay(_.copy(fullscreenElement = Some(element)))

  /** Opens or closes the user's settings page ([[AllDisplayInfo.settingsShown]]). */
  def showSettings(shown: Boolean): Unit = updateDisplay(_.copy(settingsShown = shown))

  def updateDisplay(func: AllDisplayInfo => AllDisplayInfo): Unit =
    fullInfo.homepage.updateDisplay(func)

  def changeHumanLanguage(language: HumanLanguage): Unit =
    fullInfo.homepage.updateLanguageSelection(_.withHuman(language))
}
