package it.evadid.homepage.webElements.editor.evacuation.grid

import it.evadid.homepage.webElements.editor.evacuation.grid.control.EvacuationGridControl
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes._
import it.evadid.homepage.webElements.editor.evacuation.grid.io.ServerResourceReader
import it.evadid.core.datastructures.state.State
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors
import it.evadid.homepage.webElements.editor.evacuation.grid.model.ProgramState
import it.evadid.homepage.webElements.editor.evacuation.html.EvaHtmlFactory
import org.scalajs.dom
import org.scalajs.dom.{document, window}

import java.util.Date
import scala.concurrent.{ExecutionContext, ExecutionContextExecutor}
import scala.scalajs.js.annotation.JSExportTopLevel

object EvacuationGridMainApp {

  val version = "2022-10-28"

  def main2(args: Array[String]): Unit = {


    window.addEventListener("drop", (e: dom.DragEvent) => {
      e.preventDefault()
    }, true)

    // println("Created evacuationGrid page at: " + new Date() + ", compiled at: " + version)
    setupTabs()

    document.addEventListener("DOMContentLoaded", { (e: dom.Event) =>
      setupEva()
      window.setInterval(() => {
        ProgramState.instance.graphicConfig.vwWidth.set(window.innerWidth.toInt)
        ProgramState.instance.graphicConfig.vwHeight.set(window.innerHeight.toInt)
        ProgramState.instance.graphicConfig.updateCSSVariables()

        ProgramState.instance.graphicConfig.animationCounter.update(_ + 1)
        if (ProgramState.instance.config.showAnimations.value) EvacuationGridControl.requestRedrawTiles()

      }, 250)
    })

    println("finished main of evacuationGrid version <" + version + ">")
    // appendPar(document.body, "Version: <" + version + ">, finished building page at " + new Date())
  }

  private val resourceReader: ServerResourceReader.type = ServerResourceReader
  private implicit val context: ExecutionContextExecutor = ExecutionContext.global

  def setupTabs(): Unit = {

    val container = document.createElement("div")
    container.setAttribute("id", "mainbutton-container")
    container.setAttribute("class", "grid-item")

    container.appendChild(EvaHtmlFactory.createControlTabElement("Scenario Editor", _ => EvacuationGridControl.setNewControlMode(ScenarioEditorMode())))
    container.appendChild(EvaHtmlFactory.createControlTabElement("Scenario Manager", _ => EvacuationGridControl.setNewControlMode(ScenarioManagerMode())))
    container.appendChild(EvaHtmlFactory.createControlTabElement("Configuration", _ => EvacuationGridControl.setNewControlMode(ChangeConfigurationMode())))
    container.appendChild(EvaHtmlFactory.createControlTabElement("Simulation Player", _ => EvacuationGridControl.setNewControlMode(ScenarioPlayerMode())))
    //container.appendChild(HTMLFactory.createControlTabElement("Material and More", _ => ()))
    container.appendChild(EvaHtmlFactory.createControlTabElement("About the Project", _ => ()))
    /*container.appendChild(HTMLFactory.createControlTabElement("Adjust Tile Size", _ => {
      EvaControl.adjustSpriteSize()
      EvaControl.reload()
    }))*/

    document.getElementById("centered_container").appendChild(container)
  }


  def setupEva(): Unit = {
    ProgramState.instance.setScenario(DefaultFloors.default)

    registerAllListener()
  }

  def registerAllListener(): Unit = {
    val state = ProgramState.instance
    // Redraw on changed floor; a new size needs a full reload.
    val shownDimension = State(state.floorMap.now().floorMatrix.dim)
    state.floorMap.observable.addChangeObserver(newVal => {
      if (shownDimension.now() == newVal.floorMatrix.dim) EvacuationGridControl.redrawMainArea()
      else {
        shownDimension.set(newVal.floorMatrix.dim)
        EvacuationGridControl.reload()
      }
    })
    state.spriteMap.observable.addChangeObserver(_ => EvacuationGridControl.reload())
    state.config.showMovementOption.state.observable.addChangeObserver(_ => EvacuationGridControl.requestRedrawTiles())
    state.graphicConfig.spriteMapProperty.state.observable.addChangeObserver(selected => state.changeSpriteMap(selected.value))
  }


  def setupTest(): Unit = {
    val button = document.createElement("button")

    button.textContent = "Click me!"
    button.addEventListener("click", {
      (e: dom.MouseEvent) =>
        addClickedMessage()
    })
    document.body.appendChild(button)

  }

  def appendPar(targetNode: dom.Node, text: String): Unit = {
    val parNode = document.createElement("p")
    parNode.textContent = text
    targetNode.appendChild(parNode)
  }

  def addClickedMessage(): Unit = {
    appendPar(document.body, "You clicked the button!")
    println("You totally clicked the button!")

    val asdfButton = document.getElementById("asdf")
    asdfButton.textContent = "Clicked at: " + new Date()
  }

  @JSExportTopLevel("addClickedMessage")
  def addClickedMessage(str: String): Unit = {
    println("Hai, you clicked and said: " + str)
  }

}
