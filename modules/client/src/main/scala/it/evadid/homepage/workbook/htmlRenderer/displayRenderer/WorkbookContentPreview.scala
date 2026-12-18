package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.airstream.ownership.{Owner, Subscription}
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.core.datastructures.language.WorkbookContent
import org.scalajs.dom

/** [[WorkbookContent]] as a preview inside an item that owns selection and dragging, such as a matching or sorting item.
  *
  * Language-map content is [[WorkbookContentView]]'s inline form. Drawings and
  * programs show a preview of at most a fixed size. The whole content appears over the preview while its
  * item is hovered, and in a large dialog opened by the enlarge button beside the item. A program gets both only when
  * its preview cuts it off.
  */
object WorkbookContentPreview {

  /** The item's `content` and, for content that can be enlarged, the enlarge button that lies beside the item: a click
    * on the item itself selects it for matching, and a button inside the item's button would not be allowed.
    */
  final case class View(content: Element, enlarge: Option[Element]) {
    /** The `item` holding `content`; with an enlarge button, both share a cell and the button lies over the item's corner. */
    def withEnlarge(item: Element): Element = enlarge.fold(item)(button => div(cls := "content-preview-cell", item, button))
  }

  def apply(fullInfo: FullInfo, content: WorkbookContent): View = content match {
    case WorkbookContent.ProgramContent(label, state) =>
      val name = WorkbookContentView.name(fullInfo, label)

      def program(): Element = WorkbookContentView.program(fullInfo, state)

      // Whether the preview cuts the program off, read from the laid-out preview.
      val clipped = Var(false)
      View(
        div(cls := "content-preview content-preview--program",
          span(cls := "content-preview__label", child.text <-- name), programFrame(program, clipped)),
        Some(enlarge(fullInfo, name, clipped.signal, () => div(cls := "content-enlarged__program", program()))))
    case drawing@WorkbookContent.DrawingContent(label, _) =>
      val name = WorkbookContentView.name(fullInfo, label)
      // A resized board would keep its zoomed-out bounding box, so the zoom is a second board at full size.
      View(
        div(cls := "content-preview content-preview--drawing",
          span(cls := "content-preview__label", child.text <-- name),
          div(cls := "content-preview__frame", WorkbookContentView.drawing(drawing, name, "content-preview__drawing"),
            WorkbookContentView.drawing(drawing, name, "content-preview__zoom content-preview__drawing-zoom").amend(aria.hidden := true))),
        Some(enlarge(fullInfo, name, Val(true), () => WorkbookContentView.drawing(drawing, name, "content-enlarged__drawing"))))
    case other => View(WorkbookContentView(fullInfo, other, inline = true), None)
  }

  /** A program's preview without a name, as an overview card shows the answer: cut off like an item's program, whole
    * while hovered. The card enlarges it as a whole ([[ElementCard.enlargeable]]).
    */
  def program(program: () => Element): Element =
    div(cls := "content-preview content-preview--program", programFrame(program, Var(false)))

  /** The program at most a preview's size; one it cuts off (then `clipped`) fades out at the end and appears whole above
    * its neighbours while hovered.
    */
  private def programFrame(program: () => Element, clipped: Var[Boolean]): Element =
    div(cls := "content-preview__frame",
      div(cls := "content-preview__program", cls("content-preview__program--clipped") <-- clipped.signal,
        onMountCallback(context => observeClipping(context.thisNode.ref, clipped, context.owner)), program()),
      child.maybe <-- clipped.signal.map(Option.when(_)(
        div(cls := "content-preview__zoom content-preview__program-zoom", aria.hidden := true, program()))))

  /** Sets `clipped` whenever the preview or its content changes size; the content arrives after mounting. */
  private def observeClipping(preview: dom.html.Element, clipped: Var[Boolean], owner: Owner): Unit = {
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
    val enlargeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("Enlarge"))
    val closeText = fullInfo.signals.textSignal(InteractionEditorLabel.Editor("CloseEnlarged"))
    div(cls := "content-enlarge",
      child.maybe <-- available.map(Option.when(_)(
        button(typ := "button", cls := "content-enlarge__button", aria.label <-- enlargeText, title <-- enlargeText,
          UiIcon.Zoom.element, onClick --> (_ => open.set(true))))),
      child.maybe <-- open.signal.map(Option.when(_)(dialogTag(cls := "content-enlarged", aria.label <-- name,
        ModalDialog.whileMounted(() => open.set(false)),
        // A click on the backdrop lands on the dialog element itself.
        onClick.filter(event => event.target == event.currentTarget) --> (_ => open.set(false)),
        div(cls := "content-enlarged__header",
          span(cls := "content-enlarged__title", child.text <-- name),
          button(typ := "button", cls := "content-enlarged__close", aria.label <-- closeText, title <-- closeText,
            "×", onClick --> (_ => open.set(false)))),
        enlarged()))))
  }
}
