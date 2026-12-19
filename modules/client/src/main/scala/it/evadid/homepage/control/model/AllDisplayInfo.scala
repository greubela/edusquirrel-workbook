package it.evadid.homepage.control.model

import it.evadid.homepage.webElements.HtmlAppElement

/** What the page shows beside the workbook: whether the reader closed the section graph, the element shown in full
  * screen, and whether the reader collapsed the header's section path.
  */
case class AllDisplayInfo(sectionGraphHidden: Boolean, fullscreenElement: Option[HtmlAppElement], sectionPathCollapsed: Boolean = false)
