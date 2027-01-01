package it.evadid.homepage.webElements.editor.code.snap


import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.vm.state.*
import scala.util.{Failure, Success, Try}

object SnapPreviewEditor {
  /** A Snap image's minimum height while nothing is `drawn`: `reservedHeight`, the height of what it replaces. Snap
    * draws its images a few browser tasks later; a view near the end of the page would otherwise shrink meanwhile, and
    * the browser would scroll the page up to its new end.
    */
  private[snap] def reserving(reservedHeight: Option[Double], drawn: Signal[Boolean]): Modifier[HtmlElement] =
    minHeight <-- drawn.map(done => reservedHeight.filterNot(_ => done).fold("")(height => s"${height}px"))

  /** The `img` element of a block image, one pixel large until [[SnapBlockImage.showIn]]. */
  private[snap] val imageLook: Modifier[HtmlElement] = Seq(
    cls := "be-program-snap-renderer__image", aria.label := "Block program preview", draggable := false, widthAttr := 1, heightAttr := 1)

  def apply(state: Var[ProgrammingState], config: SnapCodeEditorConfig,
      humanLanguage: Signal[HumanLanguage]): SnapPreviewEditor =
    SnapPreviewEditor(state.signal, config, SnapMorphicSession(), humanLanguage)

  def apply(state: Var[ProgrammingState], config: SnapCodeEditorConfig): SnapPreviewEditor =
    SnapPreviewEditor(state.signal, config, SnapMorphicSession())

  def apply(state: Var[ProgrammingState]): SnapPreviewEditor =
    SnapPreviewEditor(state.signal, SnapCodeEditorConfig.Testing, SnapMorphicSession())
}

/** A Snap project drawn as an image of its scripts. Until the first image is drawn it keeps `reservedHeight`, the height
  * of what it replaces (e.g. the code of another language tab), so the page does not shrink, and scroll, meanwhile.
  */
case class SnapPreviewEditor(
    stateSignal: Signal[ProgrammingState],
    config: SnapCodeEditorConfig,
    impl: SnapCodeEditorImpl,
    humanLanguage: Signal[HumanLanguage] = Val(English),
    reservedHeight: Option[Double] = None
) extends HtmlAppElement {
  private val renderingError = Var(Option.empty[String])
  /** Whether an image (or its error) has been drawn, which ends the reservation. */
  private val drawn = Var(false)

  private def image(xml: String, language: HumanLanguage): Element =
    img(
      SnapPreviewEditor.imageLook,
      onMountCallback { ctx =>
        SnapCodeEditorImpl.whileMounted(impl.readyToPreview(language, ctx.thisNode.ref, ctx.owner), ctx.owner) {
          case Success(_) =>
            renderingError.set(None)
            impl.changeLanguage(language)
            impl.previewImage(xml, config).foreach(_.showIn(ctx.thisNode.ref))
            drawn.set(true)
          case Failure(error) => Var.set(renderingError -> Some(s"Block preview unavailable: ${error.getMessage}"), drawn -> true)
        }
      })

  private lazy val preview: Element = {
    div(
      cls := "be-program-snap-renderer",
      SnapPreviewEditor.reserving(reservedHeight, drawn.signal),
      child.maybe <-- renderingError.signal.map(_.map(message => p(role := "alert", message))),
      child <-- stateSignal.map(state => Try(state.toSnapXml)).combineWith(humanLanguage).distinctByFn { (previous, next) =>
        previous._1.isSuccess && previous == next && renderingError.now().isEmpty
      }.map { (project, language) =>
        project.map(xml => image(xml, language)).getOrElse {
          renderingError.set(None)
          div("Preview unavailable for this draft.")
        }
      },
    )
  }

  override def getDomElement(): Element = preview
}
