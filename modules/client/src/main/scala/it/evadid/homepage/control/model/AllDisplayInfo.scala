package it.evadid.homepage.control.model

import it.evadid.homepage.webElements.HtmlAppElement

/** What the page shows beside the workbook: whether the reader closed the section graph, the element shown in full
  * screen, whether the reader collapsed the header's section path, and whether the user's settings or account page is open
  * (above everything else, also above a fullscreen element).
  */
case class AllDisplayInfo(sectionGraphHidden: Boolean, fullscreenElement: Option[HtmlAppElement], sectionPathCollapsed: Boolean = false,
    settingsShown: Boolean = false, accountShown: Boolean = false)
