package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.slideshow

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.player.PlayerMove
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.StepPlayer
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView, HtmlRenderFactory}
import it.evadid.workbook.abstractions.InteractionFormat.{SlideshowFormat, State}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.slideshow.*

/** The answer is the shown slide; which slides were seen is read from its history by the shared slideshow grader.
  * Showing the first slide counts as seeing it ([[AnswerBinding.recordShown]]).
  */
object HtmlSlideshowEditor extends AnswerView.Factory[SlideshowFormat.type, Slideshow] {

  /** The shown slide with localized navigation buttons; navigating makes the newly shown slide the answer. It has
    * no bar to jump or play: a slide counts as seen once it was the answer. */
  override def answerView(fullInfo: FullInfo, slideshow: Slideshow, answer: AnswerBinding[State[SlideshowFormat.type]]): AnswerView = {
    val currentIndex: Signal[Int] = answer.answer.signal.map(state => slideshow.indexOf(state.shownPanel).getOrElse(0)).distinct

    val player = StepPlayer(currentIndex, Val(slideshow.panelSize - 1), Observer(index => slideshow.showing(index).foreach(answer.answer.set)))

    def navigation(): Element =
      div(
        cls := "slide-deck-navigation",
        button(
          child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("plantWorkshop/slideshowBack")),
          disabled <-- player.atStart,
          onClick.mapTo(PlayerMove.Previous) --> player.move
        ),
        span(
          cls := "slide-deck-counter",
          child.text <-- player.position.map(counter(slideshow, _))
        ),
        button(
          child.text <-- fullInfo.signals.textSignal(LanguageMapContentId("plantWorkshop/slideshowNext")),
          disabled <-- player.atEnd,
          onClick.mapTo(PlayerMove.Next) --> player.move
        )
      )

    AnswerView.Inline(div(
      cls := "slide-deck-container",
      onMountCallback(_ => answer.recordShown()),
      player.binder,
      div(
        cls := "slide-deck-content",
        child <-- player.position.map(createSlideshowPanelDom(fullInfo, slideshow, _))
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
