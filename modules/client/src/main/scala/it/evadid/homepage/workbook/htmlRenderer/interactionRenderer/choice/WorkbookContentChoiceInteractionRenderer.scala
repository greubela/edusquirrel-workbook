package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.DomApi
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.core.datastructures.language.LanguageMapContent.TextFormat
import it.evadid.core.util.MarkdownToHtml
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.sync.UpdateImportance

case object WorkbookContentChoiceInteractionRenderer extends LineBasedRenderingFactory[WorkbookContentChoiceInteraction] {
  override protected def createRendering(fullInfo: FullInfo, e: WorkbookContentChoiceInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    // Options that a failed check found wrong are marked until the answer changes.
    val wrong = fullInfo.reporters.reportersFor(e).grading.checks.map(_.wrongParts).distinct
    val controls = fieldSet(cls := "choice-interaction",
      legend(InlineMarkdown.element(fullInfo.signals.textSignal(e.config.instruction))),
      e.options.zipWithIndex.map { (option, index) => label(
        cls("answer-part--wrong") <-- wrong.map(_.contains(index)),
        input(typ := (if e.config.allowMultipleSelected.contains(true) then "checkbox" else "radio"), nameAttr := e.elementId,
          checked <-- state.signal.map(_.selectedOptions.contains(option)),
          disabled <-- e.isDisabledState.toAirstreamVar.signal,
          onChange.mapToChecked --> (selected => state.update(e.select(_, index, selected)))),
        optionContent(fullInfo.signals.contentSignal(option.content))) }
    )
    AtomarLineRendering.basicLine(fullInfo, e, controls)
  }

  /** Authored Markdown keeps its blocks, so fenced code (for example program variants) keeps its lines; other texts
   * stay inline Markdown. */
  private def optionContent(content: Signal[LanguageMapContent]): Element =
    div(cls := "choice-option", child <-- content.map {
      case LanguageMapContent.Text(text, TextFormat.Markdown) =>
        foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div class=\"markdown-content\">${MarkdownToHtml.transform(text)}</div>"))
      case other => InlineMarkdown.element(Val(other.asString))
    })
}
