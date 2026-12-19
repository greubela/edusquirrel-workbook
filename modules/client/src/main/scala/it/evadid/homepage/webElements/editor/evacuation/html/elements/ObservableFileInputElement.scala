package it.evadid.homepage.webElements.editor.evacuation.html.elements

import it.evadid.evacuation.core.graphic.model.EvaFileInformation
import it.evadid.core.util.browser.BrowserFiles
import org.scalajs.dom
import org.scalajs.dom.html.Input
import org.scalajs.dom.{Event, document}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

case class ObservableFileInputElement(id: String, onFileSelected: EvaFileInformation => Any, attributes: Map[String, String]) {

  def getElement: Input = element

  private val element: Input = {
    val field = document.createElement("input").asInstanceOf[Input]
    attributes.keys.foreach(key => field.setAttribute(key, attributes(key)))

    field.setAttribute("type", "file")
    field.setAttribute("id", id)

    field.addEventListener("change", (e: Event) => handleOnChange(e))
    field
  }

  def handleOnChange(e: Event): Unit = {
    val file = getElement.files(0)
    BrowserFiles.bytes(file).foreach(bytes => onFileSelected(EvaFileInformation(file.name, bytes)))
  }


}

object ObservableFileInputElement {


}
