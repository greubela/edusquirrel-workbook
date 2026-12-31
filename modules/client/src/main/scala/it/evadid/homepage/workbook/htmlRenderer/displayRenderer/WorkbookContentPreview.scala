package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.airstream.ownership.Owner
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.ElementSize
import it.evadid.workbook.elements.{ContentView, WorkbookContent}
import org.scalajs.dom

/** [[WorkbookContent]] as a preview inside an item that owns selection and dragging, such as a matching or sorting item.
  *
  * Language-map content is [[WorkbookContentView]]'s inline form. Derived content ([[DerivedContentView]]) lies in a
  * [[ContentFrame]] of at most the preview height; its enlarge button lies beside the item. A program offers it only when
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
    case derived: WorkbookContent.DerivedContent =>
      val name = WorkbookContentView.name(fullInfo, derived.label)
      val view = DerivedContentView(DerivedContentView.Sources(fullInfo), derived.view, name)
      val parts = derived.view match {
        case _: ContentView.Program =>
          val clipped = Var(false)
          ContentFrame.detached(fullInfo, name, programFrame(() => view, clipped, _ => None), clipped.signal)
        case other => ContentFrame.detached(fullInfo, name, div(cls := s"content-preview__${WorkbookContentView.boxOf(other)}", view))
      }
      View(div(cls := "content-preview", span(cls := "content-preview__label", child.text <-- name), parts.frame), Some(parts.button))
    case other => View(WorkbookContentView(fullInfo, other, inline = true), None)
  }

  /** A program's preview named `name`, as an overview card shows the answer: cut off like an item's program, in a
    * [[ContentFrame]] that offers enlarging once it is cut off.
    */
  def program(fullInfo: FullInfo, name: Signal[String], program: () => Element): Element = {
    val preview = unframedProgram(program)
    div(cls := "content-preview content-preview--program", ContentFrame(fullInfo, name, preview.content, preview.clipped))
  }

  /** A program's preview for a card that frames it with more ([[ContentFrame]]), and whether it is cut off: only then
    * the frame offers enlarging.
    */
  final case class ProgramPreview(content: Element, clipped: Signal[Boolean])

  /** A program's preview without a frame. Where the program is cut off, it shows the part around the element `focus`
    * finds in it, such as the chosen statement; else its start.
    */
  def unframedProgram(program: () => Element, focus: dom.Element => Option[dom.Element] = _ => None): ProgramPreview = {
    val clipped = Var(false)
    ProgramPreview(programFrame(program, clipped, focus), clipped.signal)
  }

  /** The program at most a preview's height, around what `focus` finds in it; one it cuts off is `clipped` and fades
    * out where it goes on below.
    */
  private def programFrame(program: () => Element, clipped: Var[Boolean], focus: dom.Element => Option[dom.Element]): Element = {
    val continues = Var(false)
    div(cls := "content-preview__program", cls("content-preview__program--clipped") <-- continues.signal,
      onMountCallback(context => observeClipping(context.thisNode.ref, clipped, continues, focus, context.owner)), program())
  }

  /** Scrolls to the focus and sets `clipped` and `continues` whenever the preview or its content changes size; the
    * content arrives after mounting.
    */
  private def observeClipping(preview: dom.html.Element, clipped: Var[Boolean], continues: Var[Boolean],
      focus: dom.Element => Option[dom.Element], owner: Owner): Unit = {
    def update(): Unit = {
      focus(preview).foreach { shown =>
        val (frame, place) = (preview.getBoundingClientRect(), shown.getBoundingClientRect())
        // In the middle; one higher than the preview from its top.
        preview.scrollTop += place.top - frame.top - math.max(0, (frame.height - place.height) / 2)
      }
      val wider = preview.scrollWidth > preview.clientWidth + 1
      Var.set(clipped -> (wider || preview.scrollHeight > preview.clientHeight + 1),
        continues -> (wider || preview.scrollHeight > preview.scrollTop + preview.clientHeight + 1))
    }

    ElementSize.observe(owner, (preview +: Option(preview.firstElementChild).toSeq)*)(() => update())
  }
}
