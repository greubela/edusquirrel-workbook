package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.abstractions.InteractionEditorLabel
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
    case drawing @ MatchingContent.Drawing(label, _) =>
      val name = fullInfo.signals.textSignal(label).distinct
      // The drawing shrinks with the window; the zoom, a second board at full size, appears over it while its item
      // is hovered. A resized board would keep its zoomed-out bounding box, so the board is not enlarged itself.
      div(cls := "matching-content matching-content--drawing",
        span(cls := "matching-content__label", child.text <-- name),
        div(cls := "matching-drawing-frame", board(drawing, name, "matching-drawing"),
          board(drawing, name, "matching-drawing-zoom").amend(aria.hidden := true)))
  }

  /** For a drawing, a button beside its item that shows the drawing in a large dialog; a click on the item itself
    * selects it for matching. The dialog closes with its close button, Escape or a click beside it.
    */
  def enlarge(fullInfo: FullInfo, content: MatchingContent): Option[Element] = content match {
    case drawing @ MatchingContent.Drawing(label, _) =>
      val open = Var(false)
      val name = fullInfo.signals.textSignal(label).distinct
      val enlargeText = fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("Enlarge"))
      val closeText = fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("CloseEnlarged"))
      Some(div(cls := "matching-enlarge",
        button(typ := "button", cls := "matching-enlarge__button", aria.label <-- enlargeText, title <-- enlargeText,
          UiIcon.Zoom.element, onClick --> (_ => open.set(true))),
        child.maybe <-- open.signal.map(Option.when(_)(dialogTag(cls := "matching-enlarged", aria.label <-- name,
          ModalDialog.whileMounted(() => open.set(false)),
          // A click on the backdrop lands on the dialog element itself.
          onClick.filter(event => event.target == event.currentTarget) --> (_ => open.set(false)),
          div(cls := "matching-enlarged__header",
            span(cls := "matching-enlarged__title", child.text <-- name),
            button(typ := "button", cls := "matching-enlarged__close", aria.label <-- closeText, title <-- closeText,
              "×", onClick --> (_ => open.set(false)))),
          board(drawing, name, "matching-enlarged__drawing"))))))
    case _ => None
  }

  /** A drawing's board in a container of class `css`, redrawn when its title changes. */
  private def board(drawing: MatchingContent.Drawing, name: Signal[String], css: String): Element =
    div(cls := css,
      child <-- name.map(text => TurtleJsxGraphRenderer.render(TurtleDrawingGrading.targetScene(drawing.graphic), text)))
}
