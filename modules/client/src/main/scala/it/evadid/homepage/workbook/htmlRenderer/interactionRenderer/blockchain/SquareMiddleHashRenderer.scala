package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain

import it.evadid.workbook.abstractions.WorkbookContentLabel.BlockchainWorkbook
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.blockchain.SquareMiddleHash
import it.evadid.workbook.sync.UpdateImportance

case object SquareMiddleHashRenderer extends LineBasedRenderingFactory[SquareMiddleHashInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: SquareMiddleHashInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    val disabledSignal = e.isDisabledState.toAirstreamVar.signal

    def numberField(first: Boolean): Element = label(
      span(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(if first then "firstInput" else "secondInput"))),
      input(typ := "text", maxLength := SquareMiddleHash.maxInputDigits,
        disabled <-- disabledSignal,
        controlled(value <-- state.signal.map(a => if first then a.first else a.second),
          onInput.mapToValue --> (value => state.update(a => if first then a.copy(first = value) else a.copy(second = value))))))

    val taskKey = e.task match {
      case ExploreSquareMiddleHash() => "exploreTask"
      case FindHashCollision() => "collisionTask"
      case _: FindHashPreimage => "preimageTask"
    }
    val target = e.task match {
      case FindHashPreimage(value) => value;
      case _ => ""
    }
    val dom = fieldSet(cls := "square-middle-hash",
      legend(text <-- fullInfo.signals.textSignal(e.title)),
      p(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(taskKey), Seq(target))),
      div(cls := "hash-controls", numberField(true),
        Option.when(!e.task.isInstanceOf[FindHashPreimage])(numberField(false)),
        button(typ := "button", disabled <-- disabledSignal, text <-- fullInfo.signals.textSignal(BlockchainWorkbook("reset")),
          onClick --> (_ => state.set(e.initial)))),
      div(cls := "hash-results", table(
        caption(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("calculation"))),
        thead(tr(th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("input"))), th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("square"))), th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("hash"))))),
        tbody(children <-- state.signal.map(a => e.results(a).map {
          case Some(result) => tr(td(result.input.toString), td(code(
            result.square.toString.take(result.start), mark(result.hash), result.square.toString.drop(result.start + 2))), td(code(result.hash)))
          case None => tr(td(colSpan := 3, text <-- fullInfo.signals.textSignal(BlockchainWorkbook("invalid"))))
        })))),
      p(cls := "hash-feedback", role := "status", aria.live := "polite",
        text <-- LabelSelection(state.signal, Seq("invalid", "explorationSaved", "correct", "tryAgain"), (key => fullInfo.signals.textSignal(BlockchainWorkbook(key))))(a =>
          Some(if e.results(a).exists(_.isEmpty) then "invalid"
          else e.isCorrect(a) match {
            case None => "explorationSaved"
            case Some(true) => "correct"
            case Some(false) => "tryAgain"
          })))
    )
    AtomarLineRendering.basicLine(fullInfo, e, dom)
  }
}
