package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.airstream.ownership.{Owner, Subscription}
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.core.datastructures.language.WorkbookContent
import org.scalajs.dom

/** [[WorkbookContent]] as a preview inside an item that owns selection and dragging, such as a matching or sorting item.
  *
  * Language-map content is [[WorkbookContentView]]'s inline form. Drawings and programs lie in a [[ContentFrame]] of at
  * most the preview height; its enlarge button lies beside the item. A program offers it only when its preview cuts it
  * off.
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
      val clipped = Var(false)
      val parts = ContentFrame.detached(fullInfo, name, programFrame(() => WorkbookContentView.program(fullInfo, state), clipped),
        clipped.signal)
      View(div(cls := "content-preview content-preview--program", span(cls := "content-preview__label", child.text <-- name), parts.frame),
        Some(parts.button))
    case drawing@WorkbookContent.DrawingContent(label, _) =>
      val name = WorkbookContentView.name(fullInfo, label)
      val parts = ContentFrame.detached(fullInfo, name, WorkbookContentView.drawing(drawing, name, "content-preview__drawing"))
      View(div(cls := "content-preview content-preview--drawing", span(cls := "content-preview__label", child.text <-- name), parts.frame),
        Some(parts.button))
    case other => View(WorkbookContentView(fullInfo, other, inline = true), None)
  }

  /** A program's preview named `name`, as an overview card shows the answer: cut off like an item's program, in a
    * [[ContentFrame]] that offers enlarging once it is cut off.
    */
  def program(fullInfo: FullInfo, name: Signal[String], program: () => Element): Element = {
    val clipped = Var(false)
    div(cls := "content-preview content-preview--program", ContentFrame(fullInfo, name, programFrame(program, clipped), clipped.signal))
  }

  /** The program at most a preview's height; one it cuts off (then `clipped`) fades out at the end. */
  private def programFrame(program: () => Element, clipped: Var[Boolean]): Element =
    div(cls := "content-preview__program", cls("content-preview__program--clipped") <-- clipped.signal,
      onMountCallback(context => observeClipping(context.thisNode.ref, clipped, context.owner)), program())

  /** Sets `clipped` whenever the preview or its content changes size; the content arrives after mounting. */
  private def observeClipping(preview: dom.html.Element, clipped: Var[Boolean], owner: Owner): Unit = {
    def update(): Unit = clipped.set(preview.scrollHeight > preview.clientHeight + 1 || preview.scrollWidth > preview.clientWidth + 1)

    val observer = new dom.ResizeObserver((_, _) => update())
    observer.observe(preview)
    Option(preview.firstElementChild).foreach(observer.observe)
    new Subscription(owner, () => observer.disconnect())
  }
}
