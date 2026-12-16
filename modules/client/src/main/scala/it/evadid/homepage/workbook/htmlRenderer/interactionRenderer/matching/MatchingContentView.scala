package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.matching.MatchingContent
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{TurtleDrawingGrading, TurtleJsxGraphRenderer}
import org.scalajs.dom

/** Non-editable content inside a matching or sorting item; the surrounding item owns selection and dragging.
  *
  * Drawings and programs show a preview of at most a fixed size. The whole content appears over the preview while its
  * item is hovered, and in a large dialog opened by the enlarge button beside the item. A program gets both only when
  * its preview cuts it off.
  */
private[interactionRenderer] object MatchingContentView {

  /** The item's `content` and, for content that can be enlarged, the enlarge button that lies beside the item: a click
    * on the item itself selects it for matching, and a button inside the item's button would not be allowed.
    */
  final case class View(content: Element, enlarge: Option[Element]) {
    /** The `item` holding `content`; with an enlarge button, both share a cell and the button lies over the item's corner. */
    def withEnlarge(item: Element): Element = enlarge.fold(item)(button => div(cls := "matching-cell", item, button))
  }

  def apply(fullInfo: FullInfo, content: MatchingContent): View = content match {
    case MatchingContent.Text(label) => View(InlineMarkdown.element(fullInfo.signals.textSignal(label)), None)
    case MatchingContent.Program(label, state) =>
      val name = fullInfo.signals.textSignal(label).distinct
      def program(): Element = CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage,
        fullInfo.homepage.programmingLanguage.signal.map(language => Seq(language)),
        fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage)
      // Whether the preview cuts the program off, read from the laid-out preview.
      val clipped = Var(false)
      View(
        div(cls := "matching-content matching-content--program",
          span(cls := "matching-content__label", child.text <-- name),
          div(cls := "matching-preview-frame",
            div(cls := "matching-program", cls("matching-program--clipped") <-- clipped.signal,
              onMountCallback(context => observeClipping(context.thisNode.ref, clipped, context.owner)), program()),
            child.maybe <-- clipped.signal.map(Option.when(_)(
              div(cls := "matching-zoom matching-program-zoom", aria.hidden := true, program()))))),
        Some(enlarge(fullInfo, name, clipped.signal, () => div(cls := "matching-enlarged__program", program()))))
    case drawing @ MatchingContent.Drawing(label, _) =>
      val name = fullInfo.signals.textSignal(label).distinct
      // A resized board would keep its zoomed-out bounding box, so the zoom is a second board at full size.
      View(
        div(cls := "matching-content matching-content--drawing",
          span(cls := "matching-content__label", child.text <-- name),
          div(cls := "matching-preview-frame", board(drawing, name, "matching-drawing"),
            board(drawing, name, "matching-zoom matching-drawing-zoom").amend(aria.hidden := true))),
        Some(enlarge(fullInfo, name, Val(true), () => board(drawing, name, "matching-enlarged__drawing"))))
  }

  /** Sets `clipped` whenever the preview or its content changes size; the content arrives after mounting. */
  private def observeClipping(preview: dom.html.Element, clipped: Var[Boolean], owner: com.raquo.airstream.ownership.Owner): Unit = {
    def update(): Unit = clipped.set(preview.scrollHeight > preview.clientHeight + 1 || preview.scrollWidth > preview.clientWidth + 1)
    val observer = new dom.ResizeObserver((_, _) => update())
    observer.observe(preview)
    Option(preview.firstElementChild).foreach(observer.observe)
    new Subscription(owner, () => observer.disconnect())
  }

  /** A button, shown while `available`, that opens `enlarged` in a large dialog. The dialog closes with its close
    * button, Escape or a click beside it.
    */
  private def enlarge(fullInfo: FullInfo, name: Signal[String], available: Signal[Boolean], enlarged: () => Element): Element = {
    val open = Var(false)
    val enlargeText = fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("Enlarge"))
    val closeText = fullInfo.signals.textSignal(InteractionEditorLabel.MatchingEditor("CloseEnlarged"))
    div(cls := "matching-enlarge",
      child.maybe <-- available.map(Option.when(_)(
        button(typ := "button", cls := "matching-enlarge__button", aria.label <-- enlargeText, title <-- enlargeText,
          UiIcon.Zoom.element, onClick --> (_ => open.set(true))))),
      child.maybe <-- open.signal.map(Option.when(_)(dialogTag(cls := "matching-enlarged", aria.label <-- name,
        ModalDialog.whileMounted(() => open.set(false)),
        // A click on the backdrop lands on the dialog element itself.
        onClick.filter(event => event.target == event.currentTarget) --> (_ => open.set(false)),
        div(cls := "matching-enlarged__header",
          span(cls := "matching-enlarged__title", child.text <-- name),
          button(typ := "button", cls := "matching-enlarged__close", aria.label <-- closeText, title <-- closeText,
            "×", onClick --> (_ => open.set(false)))),
        enlarged()))))
  }

  /** A drawing's board in a container of class `css`, redrawn when its title changes. */
  private def board(drawing: MatchingContent.Drawing, name: Signal[String], css: String): Element =
    div(cls := css,
      child <-- name.map(text => TurtleJsxGraphRenderer.render(TurtleDrawingGrading.targetScene(drawing.graphic), text)))
}
