package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.workbook.abstractions.InteractionEditorLabel
import com.raquo.laminar.keys.HtmlAttr
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{BinaryPixelInteractionFormat, State}
import it.evadid.workbook.interactions.pixel.BinaryPixelInteraction
import it.evadid.workbook.interactions.pixel.*

case object BinaryPixelRenderer extends AnswerView.Factory[BinaryPixelInteractionFormat.type, BinaryPixelInteraction] {
  private val headerScope = new HtmlAttr[String]("scope", StringAsIsCodec)

  override def answerView(fullInfo: FullInfo, e: BinaryPixelInteraction, answer: AnswerBinding[State[BinaryPixelInteractionFormat.type]]): AnswerView = {
    val state = answer.answer

    def grid(image: Signal[BinaryPixelImage], editable: Boolean): Element = div(cls := "pixel-grid-scroll", table(
      cls := "pixel-grid", caption(text <-- fullInfo.signals.textSignal(if editable then InteractionEditorLabel.PixelEditor("Canvas") else InteractionEditorLabel.PixelEditor("Target"))),
      thead(tr(th(), (0 until e.initial.columns).map(c => th(headerScope := "col", (c + 1).toString)))),
      tbody((0 until e.initial.rows).map(r => tr(th(headerScope := "row", (r + 1).toString),
        (0 until e.initial.columns).map { c =>
          val position = PixelPosition(r, c)
          val active = image.map(_.at(position))
          val label = fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("Coordinate"), Seq((r + 1).toString, (c + 1).toString))
          td(if editable then button(typ := "button", cls := "pixel-cell", cls("pixel-cell--on") <-- active,
            aria.label <-- label, aria.pressed <-- active.map(_.toString),
            text <-- active.map(b => if b then "1" else "0"), onClick --> (_ => state.update(e.toggle(_, position))))
          else span(cls := "pixel-cell", cls("pixel-cell--on") <-- active, text <-- active.map(b => if b then "1" else "0")))
        }
      )))
    ))

    val dom = fieldSet(cls := "pixel-interaction",
      legend(text <-- fullInfo.signals.textSignal(e.title)),
      p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("Help"))),
      div(cls := "pixel-canvases", grid(state.signal, true), e.expected.toList.map(target => grid(Val(target), false))),
      div(cls := "pixel-actions",
        answer.reset.button(fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("Reset"))),
        e.presets.map(preset => button(typ := "button",
          text <-- fullInfo.signals.textSignal(preset.label), onClick --> (_ => state.set(preset.image))))),
      e.probes.map(probe => p(cls := "pixel-probe", role := "status", aria.live := "polite",
        span(text <-- fullInfo.signals.textSignal(probe.label)), ": ",
        span(text <-- state.signal.map(image => (probe.activeCount(image), probe.activates(image)))
          .combineWith(fullInfo.signals.textSignal(InteractionEditorLabel.PixelEditor("ProbeResult"))).map { (count, output, template) =>
            template.filledIn(Seq(count.toString, probe.threshold.toString, if output then "1" else "0"))
          }))),
      p(cls := "pixel-feedback", role := "status", aria.live := "polite",
        text <-- LabelSelection.formatted(state.signal, Seq(InteractionEditorLabel.PixelEditor("Progress"), InteractionEditorLabel.PixelEditor("Ungraded")), fullInfo.signals.textSignal(_))(image => Some(e.matchingPixels(image) match {
          case Some(count) => InteractionEditorLabel.PixelEditor("Progress") -> Seq(count.toString, image.pixels.size.toString)
          case None => InteractionEditorLabel.PixelEditor("Ungraded") -> Nil
        })))
    )
    AnswerView.Inline(dom)
  }
}
