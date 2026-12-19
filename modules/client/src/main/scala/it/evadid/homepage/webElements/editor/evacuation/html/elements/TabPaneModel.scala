package it.evadid.homepage.webElements.editor.evacuation.html.elements

import it.evadid.core.datastructures.state.State
import it.evadid.homepage.webElements.editor.evacuation.html.elements.TabPaneModel.TabProperty

case class TabPaneModel(tabs: List[TabProperty]) {

  val currentTab: State[TabProperty] = State(tabs.head)

}

object TabPaneModel {

  case class TabProperty(id: String, description: String)

}

