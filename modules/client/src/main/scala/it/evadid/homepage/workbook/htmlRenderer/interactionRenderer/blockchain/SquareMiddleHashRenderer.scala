package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain

import it.evadid.workbook.abstractions.WorkbookContentLabel.BlockchainWorkbook
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.interactions.blockchain.SquareMiddleHash
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel

case object SquareMiddleHashRenderer extends LineBasedRenderingFactory[SquareMiddleHashInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: SquareMiddleHashInteraction): AtomarLineRendering = {
    // Each number is a draft of its part of the answer; the calculation and its verdict follow what is typed.
    def draftOf(first: Boolean): TextDraft[Unit] = TextDraft.ofAnswer(fullInfo.interactions, e, a => if first then a.first else a.second,
      (a, typed) => if first then a.copy(first = typed) else a.copy(second = typed))
    val drafts = Map(true -> draftOf(true), false -> draftOf(false))
    val typed: Signal[SquareMiddleHashAnswer] = drafts(true).text.combineWith(drafts(false).text).map(SquareMiddleHashAnswer(_, _))

    def numberField(first: Boolean): Element = label(
      span(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(if first then "firstInput" else "secondInput"))),
      drafts(first).withUncommittedMark(input(typ := "text", maxLength := SquareMiddleHash.maxInputDigits, drafts(first).binders),
        fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))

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
        AnswerReset.of(fullInfo.interactions, e).button(fullInfo.signals.textSignal(BlockchainWorkbook("reset")))),
      div(cls := "hash-results", table(
        caption(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("calculation"))),
        thead(tr(th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("input"))), th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("square"))), th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("hash"))))),
        tbody(children <-- typed.map(a => e.results(a).map {
          case Some(result) => tr(td(result.input.toString), td(code(
            result.square.toString.take(result.start), mark(result.hash), result.square.toString.drop(result.start + 2))), td(code(result.hash)))
          case None => tr(td(colSpan := 3, text <-- fullInfo.signals.textSignal(BlockchainWorkbook("invalid"))))
        })))),
      // A search task's verdict is its grader's, shown in the shared feedback panel below.
      p(cls := "hash-feedback", role := "status", aria.live := "polite",
        text <-- LabelSelection(typed, Seq("invalid", "explorationSaved"), (key => fullInfo.signals.textSignal(BlockchainWorkbook(key))))(a =>
          if e.results(a).exists(_.isEmpty) then Some("invalid")
          else Option.when(e.task == ExploreSquareMiddleHash())("explorationSaved")))
    )
    AtomarLineRendering.basicLine(fullInfo, e, dom)
  }
}
