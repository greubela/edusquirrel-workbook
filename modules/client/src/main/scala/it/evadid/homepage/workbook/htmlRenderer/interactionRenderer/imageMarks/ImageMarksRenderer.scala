package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.imageMarks

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{DrawingPointer, PointerDrag, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView, InlineMarkdown}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{ContentFrame, HtmlImageElement}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{ImageMarksInteractionFormat, State}
import it.evadid.workbook.interactions.imageMarks.{ImageMark, ImageMarksInteraction}
import org.scalajs.dom

/** The picture with the learner's numbered pins on it, each pointing at its place, and below it a line of text per mark
  * where the task asks a question ([docs/lookandfeel/image-marks.md]). A click on the picture sets a mark, dragging or
  * the arrow keys move it, its × or Delete removes it; the button sets one in the middle, for use without a mouse.
  */
case object ImageMarksRenderer extends AnswerView.Factory[ImageMarksInteractionFormat.type, ImageMarksInteraction] {
  /** How far an arrow key moves a mark, in fractions of the picture. */
  private val KeyStep = 0.01

  private val arrows: Map[String, Point[Double]] = Map("ArrowLeft" -> Point(-KeyStep, 0.0), "ArrowRight" -> Point(KeyStep, 0.0),
    "ArrowUp" -> Point(0.0, -KeyStep), "ArrowDown" -> Point(0.0, KeyStep))

  override def answerView(fullInfo: FullInfo, e: ImageMarksInteraction, answer: AnswerBinding[State[ImageMarksInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val marks = state.signal.map(_.marks)
    val drag = PointerDrag[Int]()
    // Where the pressed mark was taken, from its place in pixels, so that it is dropped where it is seen.
    val grip = Var(Point(0.0, 0.0))

    def markName(index: Int): Signal[String] = fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Mark"), Seq((index + 1).toString))

    lazy val addButton: HtmlElement = button(typ := "button", cls := "image-marks__add", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Add")), onClick --> { _ =>
      state.update(_.mark(Point(0.5, 0.5)))
      shownMark(state.now().marks.size - 1).foreach(_.focus())
    })

    def shownMark(index: Int): Option[dom.html.Element] = Option(view.ref.querySelector(s".image-marks__mark[data-index='$index']")).collect {
      case shown: dom.html.Element => shown
    }

    /** Removes a mark and focuses the one that takes its number, else the last, else the button, without scrolling. */
    def remove(index: Int): Unit = {
      state.update(_.remove(index))
      shownMark(index.min(state.now().marks.size - 1)).getOrElse(addButton.ref).focus(new dom.FocusOptions {
        preventScroll = true
      })
    }

    def pin(index: Int, mark: Signal[ImageMark]): HtmlElement = {
      div(cls := "image-marks__mark", dataAttr("index") := index.toString, role := "group", tabIndex := 0,
        aria.label <-- markName(index).combineWith(mark.map(_.text)).map((name, text) => if text.isEmpty then name else s"$name: $text"),
        cls("image-marks__mark--wrong") <-- answer.wrongParts.map(_.contains(index)),
        styleProp("left") <-- mark.map(current => s"${current.place.x * 100}%"),
        styleProp("top") <-- mark.map(current => s"${current.place.y * 100}%"),
        inContext(thisNode => onPointerDown --> { event =>
          val place = thisNode.ref.getBoundingClientRect()
          grip.set(Point(event.clientX - place.left, event.clientY - place.top))
        }),
        drag.source(index),
        // A click on a mark, also the one that ends its drag, sets no further mark below it.
        onClick.stopPropagation --> (_ => ()),
        onKeyDown --> { event =>
          arrows.get(event.key).foreach { step =>
            event.preventDefault()
            state.update(current => current.marks.lift(index).fold(current)(mark => current.move(index, mark.place + step)))
          }
          if event.key == "Delete" then remove(index)
        },
        span(cls := "image-marks__pin", span((index + 1).toString)),
        button(typ := "button", cls := "image-marks__remove", tabIndex := -1, aria.label <-- fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Remove")), title <-- fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Remove")),
          UiIcon.Close.element,
          // Stopped here too: removing the mark drops its own stop before the click reaches it.
          onClick.stopPropagation --> (_ => remove(index))))
    }

    def pins: Element = div(cls := "image-marks__marks",
      children <-- marks.map(_.zipWithIndex).split(_._2)((index, _, entry) => pin(index, entry.map(_._1))))

    // The button lies in the frame, so that the enlarged picture can be marked without a mouse too.
    lazy val picture: Element = ContentFrame(fullInfo, Val(""), List(
      HtmlImageElement(fullInfo, fullInfo.signals.contentSignal(e.image).map(LanguageMapContent.Image.of),
        Some(HtmlImageElement.Overlay(() => pins, place => state.update(_.mark(place))))).getDomElement(),
      div(cls := "image-marks__controls", addButton, span(cls := "image-marks__hint", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Hint"))))))

    def texts(question: Signal[String]): Element = div(cls := "answer-table image-marks__texts", div(cls := "answer-table__scroll", table(
      thead(tr(th(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ImageMarks("Number"))), th(InlineMarkdown.element(question)))),
      tbody(children <-- marks.map(_.zipWithIndex).split(_._2) { (index, _, entry) =>
        tr(th((index + 1).toString), td(cls("answer-part--wrong") <-- answer.wrongParts.map(_.contains(index)),
          input(typ := "text", aria.label <-- markName(index).combineWith(question).map((mark, asked) => s"$mark · $asked"),
            controlled(value <-- entry.map(_._1.text), onInput.mapToValue --> (written => state.update(_.describe(index, written)))))))
      }))))

    lazy val view: HtmlElement = div(cls := "workbook-interaction image-marks",
      drag.documentBindings((index, event) =>
        Option(view.ref.querySelector(".image-marks__marks")).foreach { shown =>
          val tip = Point(event.clientX - grip.now().x, event.clientY - grip.now().y)
          state.update(_.move(index, DrawingPointer.of(tip, shown, 1, 1).at))
        }),
      picture,
      e.question.map(asked => child.maybe <-- marks.map(_.nonEmpty).distinct.map(Option.when(_)(texts(fullInfo.signals.textSignal(asked))))))
    AnswerView.Inline(view)
  }
}
