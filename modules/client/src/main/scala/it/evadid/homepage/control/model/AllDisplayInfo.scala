package it.evadid.homepage.control.model

import it.evadid.homepage.webElements.HtmlAppElement

/** What the page shows beside the workbook: whether the reader closed the section graph, and the element shown in
  * full screen.
  */
case class AllDisplayInfo(sectionGraphHidden: Boolean, fullscreenElement: Option[HtmlAppElement])
