package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.slideshow

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView, HtmlRenderFactory}
import it.evadid.workbook.abstractions.InteractionFormat.{SlideshowFormat, State}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.slideshow.*

/** The answer is the shown slide; which slides were seen is read from its history by the shared slideshow grader.
  * Showing the first slide counts as seeing it ([[AnswerBinding.recordShown]]).
  */
object HtmlSlideshowEditor extends AnswerView.Factory[SlideshowFormat.type, Slideshow] {

  /** The shown slide with localized navigation buttons; navigating makes the newly shown slide the answer. */
  override def answerView(fullInfo: FullInfo, slideshow: Slideshow, answer: AnswerBinding[State[SlideshowFormat.type]]): AnswerView = {
    val totalSlides = slideshow.panelSize
    val currentIndex: Signal[Int] = answer.answer.signal.map(state => slideshow.indexOf(state.shownPanel).getOrElse(0)).distinct

    def navigateBy(offset: Int): Unit = {
      val oldIndex = slideshow.indexOf(answer.answer.now().shownPanel).getOrElse(0)
      slideshow.showing((oldIndex + offset).max(0).min(totalSlides - 1)).foreach(answer.answer.set)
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
          child.text <-- currentIndex.map(counter(slideshow, _))
        ),
        button(
          child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("plantWorkshop/slideshowNext")),
          disabled <-- currentIndex.map(_ >= totalSlides - 1),
          onClick.mapTo(1) --> navigateBy
        )
      )

    AnswerView.Inline(div(
      cls := "slide-deck-container",
      onMountCallback(_ => answer.recordShown()),
      div(
        cls := "slide-deck-content",
        child <-- currentIndex.map(createSlideshowPanelDom(fullInfo, slideshow, _))
      ),
      navigation()
    ), "slide-deck")
  }

  /** Slide `index` of `slideshow` as its counter names it: its number of all. */
  private def counter(slideshow: Slideshow, index: Int): String = s"${index + 1}/${slideshow.panelSize}"

  /** How far the person got: the furthest slide they reached ([[Slideshow.furthestShown]]), small, with its number. */
  override def overview(fullInfo: FullInfo, slideshow: Slideshow, history: InteractionHistory[SlideshowFormat.type]): Option[Element] =
    slideshow.furthestShown(history).map(index => div(cls := "slide-deck-overview",
      span(cls := "slide-deck-counter", counter(slideshow, index)),
      div(cls := "slide-deck-overview__slide", aria.hidden := true, createSlideshowPanelDom(fullInfo, slideshow, index))))

  /**
    * Converts a core slideshow panel into the corresponding slide-deck DOM subtree.
    * Navigation is placed directly under the slide image. Unsupported panel implementations
    * receive an explicit fallback element so newly added panel types fail visibly instead of silently disappearing.
    */
  def createSlideshowPanelDom(fullInfo: FullInfo, slideshow: Slideshow, index: Int): Element = {
    val panelOp = slideshow.getPanel(index).map(HtmlRenderFactory.renderWorkbookElement(fullInfo, _)).map(_.rendering)
    val place = placeholder(fullInfo, slideshow, "no content for slideshow available!")

    div(
      cls := "slide-deck-container",
      children <-- panelOp.getOrElse(place).elementsWithoutContainer.allElementsSignal
    )
  }
}
