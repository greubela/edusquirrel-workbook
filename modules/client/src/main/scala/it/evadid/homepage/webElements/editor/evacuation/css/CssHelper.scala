package it.evadid.homepage.webElements.editor.evacuation.css

import it.evadid.core.datastructures.state.State
import org.scalajs.dom.document

object CssHelper {


  def initCssUpdateRoutine(variables: Map[String, State[?]]): Unit = {
    def updateVarsToCSS(): Unit = {
      document.body.style = variables.toList.map(tup => "--" + tup._1 + ": " + tup._2.now() + ";").mkString("\n")
    }

    variables.values.foreach(curVar => curVar.observable.addChangeObserver(_ => updateVarsToCSS()))
  }

}
