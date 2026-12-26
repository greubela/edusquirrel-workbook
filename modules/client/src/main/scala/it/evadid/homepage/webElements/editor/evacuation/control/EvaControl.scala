package it.evadid.homepage.webElements.editor.evacuation.control

import it.evadid.homepage.webElements.editor.evacuation.html.HtmlHelper
import org.scalajs.dom.{Element, document}
import scala.concurrent.ExecutionContext

trait EvaControl[T <: EvaControlMode] {


  protected implicit val context: ExecutionContext = ExecutionContext.global

  protected var controlMode: T = getNoopMode()

  def reloadMainArea(): Unit

  def redrawMainArea(): Unit

  def reload(): Unit = {
    reloadMainArea()
    reloadControl()
  }

  def reloadControl(): Unit = {
    HtmlHelper.clearChildrenFromId("eva-control")
    val mainControl: Element = document.getElementById("eva-control")
    mainControl.appendChild(controlMode.getControlElement)
  }

  def setNewControlMode(newControlMode: T): Unit = {
    if (newControlMode == null) {
      setNewControlMode(getNoopMode())
    } else {
      controlMode.onLeavingMode()
      controlMode = newControlMode
      controlMode.onEnteringMode()
      reload()
    }
  }

  def getNoopMode(): T

}
