package it.evadid.homepage.webElements.editor.code.snap

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom
import scala.util.{Failure, Success}

/** Choosing a block of a Snap project by pointer: the blocks whose comments' last line `numberIn` names
  * ([[SnapPreviewRenderer.numberedImage]]); the block under the pointer is marked, a click chooses its number. `chosen`
  * is the chosen block's number. Without `choose` the chosen block is only shown.
  */
final case class BlockPicking(numberIn: String => Option[Int], withoutNumber: String => String, chosen: Signal[Option[Int]],
    choose: Option[Int => Unit])

/** The project `xml` as an image of its scripts and custom block definitions whose blocks are chosen by clicking them
  * (`picking`); the hovered block is marked by a background over it, the chosen one by a band across the image and an arrow at
  * its right edge; neither moves anything. Until
  * the first image is drawn it keeps `reservedHeight`, as [[SnapPreviewEditor]] does.
  */
final case class SnapBlockPicker(xml: Signal[String], picking: BlockPicking, config: SnapCodeEditorConfig,
    humanLanguage: Signal[HumanLanguage] = Val(English), reservedHeight: Option[Double] = None) extends HtmlAppElement {
  private val session = SnapMorphicSession()
  /** Whether an image (or its error) has been drawn, which ends the reservation. */
  private val drawn = Var(false)
  private val regions = Var(Vector.empty[SnapBlockRegion])
  private val renderingError = Var(Option.empty[String])
  /** The block under the pointer, while it is over the image. */
  private val hovered = Var(Option.empty[SnapBlockRegion])

  private def regionAt(event: dom.MouseEvent): Option[SnapBlockRegion] = {
    val bounds = event.currentTarget.asInstanceOf[dom.Element].getBoundingClientRect()
    Option.when(bounds.width > 0 && bounds.height > 0)(SnapBlockRegion.innermostAt(regions.now(),
      (event.clientX - bounds.left) / bounds.width, (event.clientY - bounds.top) / bounds.height)).flatten
  }

  /** The hovered block's own box; the chosen block's rows across the whole image (`fullWidth`). */
  private def mark(region: SnapBlockRegion, kind: String, fullWidth: Boolean = false): Element = div(
    cls := s"snap-block-picker__mark ${SnapBlockPicker.markClass(kind)}", aria.hidden := true,
    styleAttr := (if fullWidth then "left: 0; width: 100%; " else f"left: ${region.left * 100}%.3f%%; width: ${region.width * 100}%.3f%%; ") +
      f"top: ${region.top * 100}%.3f%%; height: ${region.height * 100}%.3f%%")

  /** The arrow at the right edge, level with the middle of `region`'s first row (its middle for a one-row block). */
  private def pointer(region: SnapBlockRegion): Element = div(cls := "snap-block-picker__pointer", aria.hidden := true,
    styleAttr := f"top: calc(${region.top * 100}%.3f%% + min(${region.height * 50}%.3f%%, 1.4rem))")

  private def image(project: String, language: HumanLanguage): Element = img(
    SnapPreviewEditor.imageLook,
    onMountCallback { ctx =>
      regions.set(Vector.empty)
      SnapCodeEditorImpl.whileMounted(session.readyToPreview(language, ctx.thisNode.ref, ctx.owner), ctx.owner) {
        case Success(_) =>
          renderingError.set(None)
          session.changeLanguage(language)
          val image = session.numberedImage(project, config, picking.numberIn, picking.withoutNumber)
          image.foreach(_.showIn(ctx.thisNode.ref))
          Var.set(regions -> image.fold(Vector.empty)(_.regions), drawn -> true)
        case Failure(error) => Var.set(renderingError -> Some(s"Block preview unavailable: ${error.getMessage}"), drawn -> true)
      }
    })

  override def getDomElement(): Element = div(
    cls := "be-program-snap-renderer snap-block-picker",
    SnapPreviewEditor.reserving(reservedHeight, drawn.signal),
    child.maybe <-- renderingError.signal.map(_.map(message => p(role := "alert", message))),
    div(cls := "snap-block-picker__surface",
      picking.choose.toSeq.flatMap(choose => Seq[Modifier[HtmlElement]](cls := "snap-block-picker__surface--picking",
        onMouseMove --> (event => hovered.set(regionAt(event))),
        onMouseLeave --> (_ => hovered.set(None)),
        onClick --> (event => regionAt(event).foreach(region => choose(region.number))))),
      child <-- xml.combineWith(humanLanguage).distinct.map(image),
      children <-- regions.signal.combineWith(picking.chosen, hovered.signal).map { (all, chosen, pointed) =>
        pointed.map(mark(_, "hovered")).toSeq ++
          chosen.flatMap(number => all.find(_.number == number)).toSeq.flatMap(region => Seq(mark(region, "chosen", fullWidth = true), pointer(region)))
      })
  )
}

object SnapBlockPicker {
  /** The class of a mark of `kind` (`hovered`, `chosen`) over a block. */
  def markClass(kind: String): String = s"snap-block-picker__mark--$kind"
}
