package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.text

import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.text.*
import it.evadid.workbook.interactions.text.UnicodeText
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel

case object UnicodeComparisonRenderer extends LineBasedRenderingFactory[UnicodeComparisonInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: UnicodeComparisonInteraction): AtomarLineRendering = {
    // Each text is a draft of its part of the answer; the tables and the comparison follow what is typed.
    def draftOf(first: Boolean): TextDraft[Unit] = TextDraft.ofAnswer(fullInfo.interactions, e, a => if first then a.first else a.second,
      (a, typed) => if first then a.copy(first = typed) else a.copy(second = typed))
    val drafts = Map(true -> draftOf(true), false -> draftOf(false))
    val typed: Signal[UnicodeComparisonAnswer] = drafts(true).text.combineWith(drafts(false).text).map(UnicodeComparisonAnswer(_, _))

    def inputField(first: Boolean): Element = label(
      span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(if first then "unicodeFirst" else "unicodeSecond"))),
      drafts(first).withUncommittedMark(textArea(maxLength := UnicodeComparisonInteraction.maxTextLength, drafts(first).binders),
        fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))

    def codeTable(first: Boolean): Element = table(
      caption(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(if first then "unicodeFirst" else "unicodeSecond"))),
      thead(tr(List("unicodePosition", "unicodeGlyph", "unicodeHex", "unicodeDecimal", "unicodeValidity").map(key => th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key)))))),
      tbody(children <-- typed.map { answer =>
        UnicodeText.characters(if first then answer.first else answer.second).map { character =>
          tr(td(character.position.toString), td(code(character.glyph)), td(code(character.hexadecimal)), td(character.codePoint.toString),
            td(text <-- fullInfo.signals.textSignal(DigitalWorkbooks(if character.wellFormed then "unicodeScalar" else "unicodeUnpaired"))),
            cls("unicode-invalid") := !character.wellFormed)
        }
      }))

    val dom = fieldSet(cls := "unicode-comparison",
      legend(text <-- fullInfo.signals.textSignal(e.title)),
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("unicodeExplanation"))),
      div(cls := "unicode-controls", inputField(true), inputField(false),
        AnswerReset.of(fullInfo.interactions, e).button(fullInfo.signals.textSignal(DigitalWorkbooks("unicodeReset")))),
      p(cls := "unicode-status", role := "status", aria.live := "polite",
        text <-- LabelSelection(typed, Seq("unicodeEqual", "unicodeDifferent"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(a =>
          Some(if a.first == a.second then "unicodeEqual" else "unicodeDifferent"))),
      div(cls := "unicode-tables", codeTable(true), codeTable(false)))
    AtomarLineRendering.basicLine(fullInfo, e, dom)
  }
}
