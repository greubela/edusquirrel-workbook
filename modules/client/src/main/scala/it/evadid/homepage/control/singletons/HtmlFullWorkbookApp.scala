package it.evadid.homepage.control.singletons

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.homepage.control.model.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.controlElements.HtmlWorkbookDomElement

/** Composition root of the page: the one place that creates the page's FullInfo and passes it down. */
object HtmlFullWorkbookApp {

  /** The page's state before any user or workbook is chosen. */
  lazy val initialHomepageInfo: HomepageInfo = HomepageInfo(
    languageSelection = LanguageSelection.default,
    workbookInfo = None,
    userInfo = None,
    displayInfo = AllDisplayInfo(
      collapsedNavigation = false,
      fullscreenElement = None
    ),
    languageMapStore = LanguageMapStorage.empty
  )

  lazy final val fullInfo: FullInfo = FullInfo(initialHomepageInfo)

  private lazy val domElement: Element = HtmlWorkbookDomElement(fullInfo).getDomElement()

  def getDomElement(): Element = domElement
}


