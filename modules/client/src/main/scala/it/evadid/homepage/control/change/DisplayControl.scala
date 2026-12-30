package it.evadid.homepage.control.change

import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.homepage.webElements.HtmlAppElement

case class DisplayControl(fullInfo: FullInfo) {

  /** Closes the topmost fullscreen element ([[AllDisplayInfo.fullscreenElements]]). */
  def closeFullscreen(): Unit = updateDisplay(display => display.copy(fullscreenElements = display.fullscreenElements.dropRight(1)))

  /** Shows `element` in full screen, above any fullscreen element already shown. */
  def setFullscreen(element: HtmlAppElement): Unit =
    updateDisplay(display => display.copy(fullscreenElements = display.fullscreenElements :+ element))

  /** Opens or closes the user's settings page ([[AllDisplayInfo.settingsShown]]). */
  def showSettings(shown: Boolean): Unit = updateDisplay(_.copy(settingsShown = shown))

  /** Opens or closes the user's account page ([[AllDisplayInfo.accountShown]]). */
  def showAccount(shown: Boolean): Unit = updateDisplay(_.copy(accountShown = shown))

  def updateDisplay(func: AllDisplayInfo => AllDisplayInfo): Unit =
    fullInfo.homepage.updateDisplay(func)

  def changeHumanLanguage(language: HumanLanguage): Unit =
    fullInfo.homepage.updateLanguageSelection(_.withHuman(language))
}
