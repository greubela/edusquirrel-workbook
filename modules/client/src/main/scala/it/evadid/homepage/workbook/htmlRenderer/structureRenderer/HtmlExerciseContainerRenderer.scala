package it.evadid.homepage.workbook.htmlRenderer.structureRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.{HtmlRenderFactory, HtmlWorkbookElement}
import it.evadid.workbook.elements.structure.ExerciseContainer
import scala.util.control.NonFatal

object HtmlExerciseContainerRenderer extends HtmlRenderFactory[ExerciseContainer] {

  private def level = 1 // todo: calculate correctly 

  private def isMainContainer = true // todo: fix 

  private val normalizedLevel: Int = math.max(1, math.min(6, level))

  private val clsStringContainer = if (isMainContainer) s"container-exercise style-vbox container-level-$normalizedLevel" else s"container-sub container-level-$normalizedLevel"


  private def renderAllChildren(fullInfo: FullInfo, container: ExerciseContainer): Seq[Element] = try {
    val title = AtomarLineRendering.exerciseContainerTitleLine(fullInfo, container).render
    val rest = container.childrenOfThisElement.map(HtmlRenderFactory.render(fullInfo, _)).map(_.getDomElement())
    List(title) ++ rest
  } catch case NonFatal(err) => {
    fullInfo.loggerSystemInfo.workbookElementLogger.logExceptionWarn(s"Could not draw the exercise container ${container.elementId}", err)
    List(div("err"))
  }


  protected def createDomElement(fullInfo: FullInfo, workbookElement: ExerciseContainer): Element = div(
    //L.cls := "container-exercise style-vbox",
    // L.cls := s"container-level-$normalizedLevel",
    cls := clsStringContainer,
    // A container without interactions is reading matter: no number, no point in the progress path, a quieter title.
    cls("container-exercise--reading") := workbookElement.allInteractionsInThisInstance.isEmpty,
    dataAttr("element-id") := workbookElement.elementId,
    children <-- Var(renderAllChildren(fullInfo, workbookElement)).signal
  )


  /* stolen from sub
  override def getDomElement(): L.Element = L.div(
    L.cls := "workbook-element container-sub style-vbox",
    L.cls := s"container-level-$normalizedLevel",
    L.children <-- children.map(_.map(_.getDomElement()))
  )*/

  override def renderAppElement(fullInfo: FullInfo, workbookElement: ExerciseContainer): HtmlWorkbookElement[ExerciseContainer, HtmlAppElement] = {

    val appElement = HtmlAppElement(createDomElement(fullInfo, workbookElement))
    HtmlWorkbookElement[ExerciseContainer, HtmlAppElement](workbookElement, appElement)

  }
}
