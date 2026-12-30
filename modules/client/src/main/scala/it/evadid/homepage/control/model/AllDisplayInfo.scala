package it.evadid.homepage.control.model

import it.evadid.homepage.webElements.HtmlAppElement

/** What the page shows beside the workbook: whether the reader closed the section graph, the elements shown in full
  * screen, each above the one before (a teacher's class overview opens an answer's editor above itself), whether the reader collapsed the header's section path, and whether the user's settings or account page is open
  * (above everything else, also above a fullscreen element).
  */
case class AllDisplayInfo(sectionGraphHidden: Boolean, fullscreenElements: Seq[HtmlAppElement], sectionPathCollapsed: Boolean = false,
    settingsShown: Boolean = false, accountShown: Boolean = false)
