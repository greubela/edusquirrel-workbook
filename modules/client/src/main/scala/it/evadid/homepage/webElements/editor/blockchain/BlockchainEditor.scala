package it.evadid.homepage.webElements.editor.blockchain

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.WorkbookContentLabel.BlockchainWorkbook
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.blockchain.*
import org.scalajs.dom

case class BlockchainEditor(fullInfo: FullInfo, answer: Var[TeachingChain], reset: AnswerReset, zeros: Int)
  extends Editor[TeachingChain] {
  /** Each block's nonce as typed; mining writes the answer, which the drafts follow. */
  private val nonces = answer.now().blocks.indices.map(index => TextDraft.ofValue[TeachingChain, Int](answer,
    _.blocks(index).nonce, (chain, nonce) => chain.update(index, chain.blocks(index).copy(nonce = nonce)), _.toString, TeachingChain.parseNonce))
  private val mining = new BlockchainMiningController(answer, zeros, callback => {
    val timer = dom.window.setTimeout(() => callback(), 0)
    () => dom.window.clearTimeout(timer)
  })


  private def blockCard(index: Int): Element = articleTag(
    cls := "blockchain-block",
    cls <-- answer.signal.map(chain => if chain.validPrefixLength(zeros) > index then "blockchain-block--valid" else "blockchain-block--invalid"),
    h3(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockNumber"), Seq(index.toString))),
    label(span(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockData"))), textArea(maxLength := TeachingChain.maxDataLength,
      controlled(value <-- answer.signal.map(_.blocks(index).data),
        onInput.mapToValue --> (value => {
          mining.cancel()
          answer.update(chain => chain.update(index, chain.blocks(index).copy(data = value)))
        })))),
    label(span(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockNonce"))), nonces(index).withUncommittedMark(input(typ := "text", maxLength := 10,
      onInput --> (_ => mining.cancel()), nonces(index).binders), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted")))),
    p(cls := "blockchain-error", role := "alert",
      text <-- LabelSelection(nonces(index).invalid, Seq("blockNonceInvalid"), (key => fullInfo.signals.textSignal(BlockchainWorkbook(key))))(Option.when(_)("blockNonceInvalid"))),
    dl(dt(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockPrevious"))), dd(code(cls := "blockchain-previous", text <-- answer.signal.map(_.previousHash(index)))),
      dt(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockHash"))), dd(code(cls := "blockchain-hash", text <-- answer.signal.map(_.hashes(index))))),
    p(cls := "blockchain-block-status", role := "status", text <-- LabelSelection(answer.signal, Seq("blockValid", "blockBlocked", "blockInvalid"),
      (key => fullInfo.signals.textSignal(BlockchainWorkbook(key))))(chain => Some(if chain.validPrefixLength(zeros) > index then "blockValid"
    else if chain.proofs(zeros)(index) then "blockBlocked" else "blockInvalid"))),
    button(typ := "button", text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockMine")),
      disabled <-- mining.running.signal.combineWith(nonces(index).invalid).map(_ || _),
      onClick --> (_ => mining.start(index))))

  override def getDomElement(): Element = div(cls := "blockchain-editor",
    onUnmountCallback(_ => mining.cancel()),
    h2(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockEditorTitle"))),
    p(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockEditorExplanation"), Seq(zeros.toString))),
    div(cls := "blockchain-actions",
      reset.button(fullInfo.signals.textSignal(BlockchainWorkbook("blockReset")), before = () => mining.cancel()),
      button(typ := "button", text <-- fullInfo.signals.textSignal(BlockchainWorkbook("blockStop")), disabled <-- mining.running.signal.map(!_),
        onClick --> (_ => mining.cancel()))),
    p(cls := "blockchain-mining-status", role := "status", aria.live := "polite",
      text <-- LabelSelection.formatted(mining.message.signal.combineWith(mining.attempts.signal), BlockchainMiningController.messages, (key => fullInfo.signals.textSignal(BlockchainWorkbook(key))))(
        (message, attempts) => Some(message -> Seq(attempts.toString)))),
    div(cls := "blockchain-blocks", answer.now().blocks.indices.toList.map(blockCard)))

  override def dismissOnOutsideClick: Boolean = false
}
