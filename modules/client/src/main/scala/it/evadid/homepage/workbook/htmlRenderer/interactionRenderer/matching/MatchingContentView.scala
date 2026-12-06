package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.interactions.matching.MatchingContent
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic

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
        drawing(graphic))
  }

  /** Geometry comes from TurtleGraphic itself; a static SVG needs no board, zoom controls or pointer listeners. */
  private def drawing(graphic: TurtleGraphic): SvgElement = {
    val points = graphic.renderLines.flatMap(line => Seq(line.start, line.end))
    val xs = points.map(_.x) :+ 0.0
    val ys = points.map(_.y) :+ 0.0
    val size = math.max(1.0, math.max(xs.max - xs.min, ys.max - ys.min))
    val padding = size * 0.06
    svg.svg(svg.cls := "matching-drawing", aria.hidden := true,
      svg.viewBox := s"${xs.min - padding} ${ys.min - padding} ${math.max(xs.max - xs.min, 1.0) + 2 * padding} ${math.max(ys.max - ys.min, 1.0) + 2 * padding}",
      graphic.renderLines.map(line => svg.line(
        svg.x1 := line.start.x.toString, svg.y1 := line.start.y.toString,
        svg.x2 := line.end.x.toString, svg.y2 := line.end.y.toString,
        svg.stroke := "currentColor", svg.strokeWidth := (size / 160).toString)),
      svg.circle(svg.cx := "0", svg.cy := "0", svg.r := (size / 100).toString, svg.fill := "currentColor"))
  }
}
