package it.evadid.homepage.webElements.editor.evacuation.grid.graphic

import it.evadid.homepage.webElements.editor.evacuation.html.model.WebImageConfig
import org.scalajs.dom.MouseEvent

object ImageConfigFactory {

  def forExtensionButton(resourceRoot: String, id: String, name: String, onClick: MouseEvent => Any): WebImageConfig = {
    WebImageConfig(id, resourceRoot + "img/icons/" + name + ".svg", name, Map("click" -> onClick), Map(), Map("class" -> "map-editor-control-button"), true)
  }

}
