package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.slideshow

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.{child, *}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.sync.UpdateImportance.MAJOR

/** The answer is the shown slide; which slides were seen is read from its history by the shared slideshow grader. */
object HtmlSlideshowEditor extends LineBasedRenderingFactory[Slideshow] {

  /**
    * Creates the slideshow DOM with localized navigation buttons and a reactive current-panel view.
    * Navigating records the newly shown slide as the answer.
    */
  override protected def createRendering(fullInfo: FullInfo, workbookElement: Slideshow): AtomarLineRendering = {
    val stateVar = fullInfo.interactions.boundVar(workbookElement, MAJOR)
    val totalSlides = workbookElement.panelSize

    val currentIndex: Signal[Int] = stateVar.signal.map(state => workbookElement.indexOf(state.shownPanel).getOrElse(0)).distinct

    def navigateBy(offset: Int): Unit = {
      val oldIndex = workbookElement.indexOf(stateVar.now().shownPanel).getOrElse(0)
      workbookElement.showing((oldIndex + offset).max(0).min(totalSlides - 1)).foreach(stateVar.set)
    }

    def navigation(): Element =
      div(
        cls := "slide-deck-navigation",
        button(
          child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("plantWorkshop/slideshowBack")),
          disabled <-- currentIndex.map(_ == 0),
          onClick.mapTo(-1) --> navigateBy
        ),
        span(
          cls := "slide-deck-counter",
          child.text <-- currentIndex.map(i => s"${i + 1}/$totalSlides")
        ),
        button(
          child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("plantWorkshop/slideshowNext")),
          disabled <-- currentIndex.map(_ >= totalSlides - 1),
          onClick.mapTo(1) --> navigateBy
        )
      )

    val dom = div(
      cls := "slide-deck-container",
      // The first slide shown counts as seen: the default answer is recorded as the learner's.
      onMountCallback { _ =>
        if !fullInfo.interactions.currentHistory(workbookElement).interacted then
          fullInfo.interactions.setStateFromUserInteraction(workbookElement, stateVar.now(), MAJOR)
      },
      div(
        cls := "slide-deck-content slide-deck-image",
        child <-- currentIndex.map(curIndex => createSlideshowPanelDom(fullInfo, workbookElement, curIndex))
      ),
      navigation()
    )

    AtomarLineRendering.basicLine(fullInfo, workbookElement, dom, "slide-deck")

  }


  /**
    * Converts a core slideshow panel into the corresponding slide-deck DOM subtree.
    * Navigation is placed directly under the slide image. Unsupported panel implementations
    * receive an explicit fallback element so newly added panel types fail visibly instead of silently disappearing.
    */
  def createSlideshowPanelDom(fullInfo: FullInfo, workbookElement: Slideshow, index: Int): Element = {

    val panelOp: Option[AtomarLineRendering] = workbookElement.getPanel(index).map(HtmlRenderFactory.renderWorkbookElement(fullInfo, _)).map(_.rendering)
    val place = placeholder(fullInfo, workbookElement, "no content for slideshow available!")

    div(
      cls := "slide-deck-container",
      children <-- panelOp.getOrElse(place).elementsWithoutContainer.allElementsSignal
    )

  }

}
