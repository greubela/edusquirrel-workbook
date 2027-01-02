package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.blockchain.BlockchainEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{BlockchainInteractionFormat, State}
import it.evadid.workbook.interactions.blockchain.BlockchainInteraction

case object BlockchainRenderer extends AnswerView.Factory[BlockchainInteractionFormat.type, BlockchainInteraction] {
  override def answerView(fullInfo: FullInfo, e: BlockchainInteraction, answer: AnswerBinding[State[BlockchainInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val summary = p(cls := "blockchain-preview", role := "status",
      text <-- state.signal.map(_.validPrefixLength(e.difficultyZeros))
        .combineWith(fullInfo.signals.textSignal(LanguageMapContentId("blockchainWorkbook/blockProgress")))
        .map((count, template) => template.filledIn(Seq(count.toString, e.initial.blocks.size.toString, e.difficultyZeros.toString))))
    AnswerView.Card(e.title, AnswerView.Preview.Shown(summary),
      () => BlockchainEditor(fullInfo, state, answer.reset, e.difficultyZeros))
  }
}
