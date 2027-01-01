package it.evadid.homepage.workbook.htmlRenderer.structureRenderer

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.{HtmlRenderFactory, HtmlWorkbookElement}
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.structure.ExerciseContainer
import scala.util.control.NonFatal

object HtmlExerciseContainerRenderer extends HtmlRenderFactory[ExerciseContainer] {

  private def level = 1 // todo: calculate correctly 

  private def isMainContainer = true // todo: fix 

  private val normalizedLevel: Int = math.max(1, math.min(6, level))

  private val clsStringContainer = if (isMainContainer) s"container-exercise style-vbox container-level-$normalizedLevel" else s"container-sub container-level-$normalizedLevel"


  /** How a box shows its rendered children: as they are, or framed by the workbook editor (selectable, with "add"
    * fields between them).
    */
  type ChildFrame = Seq[(WorkbookElement, Element)] => Seq[Element]

  val unframed: ChildFrame = _.map(_._2)

  private def renderAllChildren(fullInfo: FullInfo, container: ExerciseContainer, frame: ChildFrame): Seq[Element] = try {
    val title = AtomarLineRendering.taskTitleLine(fullInfo, container, container.containerTitle).render
    val rest = frame(container.childrenOfThisElement.map(child => child -> HtmlRenderFactory.render(fullInfo, child).getDomElement()))
    List(title) ++ rest
  } catch case NonFatal(err) => {
    fullInfo.loggerSystemInfo.workbookElementLogger.logExceptionWarn(s"Could not draw the exercise container ${container.elementId}", err)
    List(div("err"))
  }


  protected def createDomElement(fullInfo: FullInfo, workbookElement: ExerciseContainer, frame: ChildFrame = unframed): Element = div(
    //L.cls := "container-exercise style-vbox",
    // L.cls := s"container-level-$normalizedLevel",
    cls := clsStringContainer,
    // A container without interactions is reading matter: no number, no point in the section menu, a quieter title.
    cls("container-exercise--reading") := workbookElement.allInteractionsInThisInstance.isEmpty,
    dataAttr("element-id") := workbookElement.elementId.text,
    children <-- Var(renderAllChildren(fullInfo, workbookElement, frame)).signal,
    TaskSurveyView(fullInfo, workbookElement)
  )


  /* stolen from sub
  override def getDomElement(): L.Element = L.div(
    L.cls := "workbook-element container-sub style-vbox",
    L.cls := s"container-level-$normalizedLevel",
    L.children <-- children.map(_.map(_.getDomElement()))
  )*/

  /** The box with its children shown through `frame`, for the workbook editor's preview. */
  def renderFramed(fullInfo: FullInfo, workbookElement: ExerciseContainer, frame: ChildFrame): Element =
    createDomElement(fullInfo, workbookElement, frame)

  override def renderAppElement(fullInfo: FullInfo, workbookElement: ExerciseContainer): HtmlWorkbookElement[ExerciseContainer, HtmlAppElement] = {

    val appElement = HtmlAppElement(createDomElement(fullInfo, workbookElement))
    HtmlWorkbookElement[ExerciseContainer, HtmlAppElement](workbookElement, appElement)

  }
}
