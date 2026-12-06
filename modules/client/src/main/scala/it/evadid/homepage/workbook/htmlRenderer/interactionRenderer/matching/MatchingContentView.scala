package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.interactions.matching.MatchingContent
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}

/** Non-editable content inside a matching item; the surrounding button owns selection and dragging. */
private[matching] object MatchingContentView {
  def apply(fullInfo: FullInfo, content: MatchingContent): Element = content match {
    case MatchingContent.Text(label) => InlineMarkdown.element(fullInfo.signals.textSignal(label))
    case MatchingContent.Program(label, state) =>
      div(cls := "matching-content matching-content--program",
        span(cls := "matching-content__label", child.text <-- fullInfo.signals.textSignal(label)),
        CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage,
          fullInfo.homepage.programmingLanguage.signal.map(language => Seq(language)),
          fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage))
    case MatchingContent.Drawing(label, graphic) =>
      div(cls := "matching-content matching-content--drawing",
        span(cls := "matching-content__label", child.text <-- fullInfo.signals.textSignal(label)),
        div(cls := "matching-drawing",
          child <-- fullInfo.signals.textSignal(label).distinct.map(title =>
            TurtleJsxGraphRenderer.render(TurtleDrawingGrading.targetScene(graphic), title))))
  }
}
