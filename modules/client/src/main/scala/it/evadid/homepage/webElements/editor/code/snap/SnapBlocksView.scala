package it.evadid.homepage.webElements.editor.code.snap

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.FileDescription
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.PreviewTurns
import it.evadid.vm.blocks.snap.{SnapBlockImage, SnapBlockRegion}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Choosing a numbered block ([[it.evadid.vm.state.snap.SnapBlockMarks]]) by pointer: the one under the pointer is
  * marked, a click chooses its number. `chosen` is the chosen block's number. Without `choose` the chosen block is only
  * shown.
  */
final case class BlockPicking(chosen: Signal[Option[Int]], choose: Option[Int => Unit])

/** A Snap project, given as its XML, drawn as an image of its scripts and definitions ([[ProgramForms.blockImage]]), which
  * takes its turn among the page's previews ([[PreviewTurns]]); a draft without one says so. An image stays until the next
  * one is made. Until the first one is, the view keeps `reservedHeight`, the height of what it replaces (e.g. the code of
  * another language tab), so that the page does not shrink, and scroll, meanwhile.
  *
  * With `picking` its blocks are chosen by clicking them: the hovered block is marked by a background over it, the chosen
  * one by a band across the image and an arrow at its right edge; neither moves anything.
  */
final case class SnapBlocksView(projectXml: Signal[Option[String]], humanLanguage: Signal[HumanLanguage], forms: ProgramForms,
    reservedHeight: Option[Double] = None, picking: Option[BlockPicking] = None) extends HtmlAppElement {
  /** The latest image, or none for a draft without blocks. */
  private val shown = Var[Loadable[Option[SnapBlockImage]]](Loadable.Pending)
  /** The block under the pointer, while it is over the image. */
  private val hovered = Var(Option.empty[SnapBlockRegion])

  /** The images of the latest project as they arrive; `view`'s turn comes before each, so a superseded project is never drawn. */
  private def images(view: MountContext[HtmlElement]): Signal[Loadable[Option[SnapBlockImage]]] =
    projectXml.combineWith(humanLanguage).distinct.flatMapSwitch {
      case (None, _) => Val(Loadable.Ready(None))
      case (Some(xml), language) =>
        Signal.fromFuture(PreviewTurns.turnFor(view.thisNode.ref, view.owner)).flatMapSwitch {
          case None => Val(Loadable.Pending)
          case Some(_) => LoadableSignals.fromFuture(forms.blockImage(xml, language).map(Some(_)))
        }
    }

  private def regionAt(image: SnapBlockImage, event: dom.MouseEvent): Option[SnapBlockRegion] = {
    val bounds = event.currentTarget.asInstanceOf[dom.Element].getBoundingClientRect()
    Option.when(bounds.width > 0 && bounds.height > 0)(SnapBlockRegion.innermostAt(image.regions,
      (event.clientX - bounds.left) / bounds.width, (event.clientY - bounds.top) / bounds.height)).flatten
  }

  /** The hovered block's own box; the chosen block's rows across the whole image (`fullWidth`). */
  private def mark(region: SnapBlockRegion, kind: String, fullWidth: Boolean = false): Element = div(
    cls := s"snap-block-picker__mark ${SnapBlocksView.markClass(kind)}", aria.hidden := true,
    styleAttr := (if fullWidth then "left: 0; width: 100%; " else f"left: ${region.left * 100}%.3f%%; width: ${region.width * 100}%.3f%%; ") +
      f"top: ${region.top * 100}%.3f%%; height: ${region.height * 100}%.3f%%")

  /** The arrow at the right edge, level with the middle of `region`'s first row (its middle for a one-row block). */
  private def pointer(region: SnapBlockRegion): Element = div(cls := "snap-block-picker__pointer", aria.hidden := true,
    styleAttr := f"top: calc(${region.top * 100}%.3f%% + min(${region.height * 50}%.3f%%, 1.4rem))")

  /** `blocks` at its size, which it takes before the browser has decoded it. */
  private def image(blocks: SnapBlockImage): Element = img(cls := "be-program-snap-renderer__image", aria.label := "Block program preview",
    draggable := false, widthAttr := blocks.width, heightAttr := blocks.height, src := FileDescription.svgDataUrl(blocks.svg))

  private def surface(blocks: SnapBlockImage, picking: BlockPicking): Element = div(cls := "snap-block-picker__surface",
    picking.choose.toSeq.flatMap(choose => Seq[Modifier[HtmlElement]](cls := "snap-block-picker__surface--picking",
      onMouseMove --> (event => hovered.set(regionAt(blocks, event))),
      onMouseLeave --> (_ => hovered.set(None)),
      onClick --> (event => regionAt(blocks, event).foreach(region => choose(region.number))))),
    image(blocks),
    children <-- picking.chosen.combineWith(hovered.signal).map { (chosen, pointed) =>
      pointed.map(mark(_, "hovered")).toSeq ++
        chosen.flatMap(number => blocks.regions.find(_.number == number)).toSeq.flatMap(region => Seq(mark(region, "chosen", fullWidth = true), pointer(region)))
    })

  private lazy val view: HtmlElement = div(
    cls := "be-program-snap-renderer",
    aria.busy <-- shown.signal.map(_ == Loadable.Pending),
    minHeight <-- shown.signal.map(state => reservedHeight.filter(_ => state == Loadable.Pending).fold("")(height => s"${height}px")),
    onMountBind(mounted => images(mounted) --> { next =>
      if next != Loadable.Pending then Var.set(shown -> next, hovered -> None)
    }),
    child.maybe <-- shown.signal.map {
      case Loadable.Pending => None
      case failed: Loadable.Failed => Some(p(role := "alert", s"Block preview unavailable: ${failed.message}"))
      case Loadable.Ready(None) => Some(div("Preview unavailable for this draft."))
      case Loadable.Ready(Some(blocks)) => Some(picking.fold(image(blocks))(surface(blocks, _)))
    })

  override def getDomElement(): Element = view
}

object SnapBlocksView {
  /** The class of a mark of `kind` (`hovered`, `chosen`) over a block. */
  def markClass(kind: String): String = s"snap-block-picker__mark--$kind"
}
