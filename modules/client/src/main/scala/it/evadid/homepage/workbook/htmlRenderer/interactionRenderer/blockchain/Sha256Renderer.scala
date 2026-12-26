package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain

import it.evadid.workbook.abstractions.WorkbookContentLabel.BlockchainWorkbook
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.core.util.crypto.Sha256
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel

case object Sha256Renderer extends LineBasedRenderingFactory[Sha256Interaction] {
  override protected def createRendering(fullInfo: FullInfo, e: Sha256Interaction): AtomarLineRendering = {
    // Each text is a draft of its part of the answer; the hashes and their difference follow what is typed.
    def draftOf(first: Boolean): TextDraft[Unit] = TextDraft.ofAnswer(fullInfo.interactions, e, a => if first then a.first else a.second,
      (a, typed) => if first then a.copy(first = typed) else a.copy(second = typed))
    val drafts = Map(true -> draftOf(true), false -> draftOf(false))
    val typed: Signal[Sha256Answer] = drafts(true).text.combineWith(drafts(false).text).map(Sha256Answer(_, _))

    def textField(first: Boolean): Element = label(
      span(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(if first then "firstInput" else "secondInput"))),
      drafts(first).withUncommittedMark(textArea(maxLength := Sha256Interaction.maxTextLength, drafts(first).binders),
        fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))

    val compare = e.task == CompareSha256()
    val zeros = e.task match {
      case FindSha256Prefix(n) => n;
      case _ => 0
    }
    val dom = fieldSet(cls := "sha256-interaction",
      legend(text <-- fullInfo.signals.textSignal(e.title)),
      p(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(if compare then "shaCompareTask" else "shaPrefixTask"), Seq(zeros.toString))),
      div(cls := "hash-controls", textField(true), Option.when(compare)(textField(false)),
        AnswerReset.of(fullInfo.interactions, e).button(fullInfo.signals.textSignal(BlockchainWorkbook("reset")))),
      div(cls := "hash-results sha256-results", table(
        caption(text <-- fullInfo.signals.textSignal(BlockchainWorkbook("shaResults"))),
        tbody(children <-- typed.map(answer => e.hashes(answer).zipWithIndex.map { (hash, i) =>
          tr(th(text <-- fullInfo.signals.textSignal(BlockchainWorkbook(if i == 0 then "firstInput" else "secondInput"))), td(code(hash)))
        })))),
      Option.when(compare)(p(cls := "sha256-difference", role := "status", aria.live := "polite",
        text <-- typed.map(a => Sha256.differingBits(a.first, a.second)).combineWith(fullInfo.signals.textSignal(BlockchainWorkbook("shaDifference")))
          .map((count, template) => template.filledIn(Seq(count.toString))))),
      // The prefix task's verdict is its grader's, shown in the shared feedback panel below.
      Option.when(compare)(p(cls := "hash-feedback", role := "status", aria.live := "polite", text <-- fullInfo.signals.textSignal(BlockchainWorkbook("shaComparisonSaved"))))
    )
    AtomarLineRendering.basicLine(fullInfo, e, dom)
  }
}
