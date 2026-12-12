package it.evadid.homepage.webElements.editor.code.SnapEditor


import com.raquo.laminar.api.L.{canvasTag, *}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.programming.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import org.scalajs.dom
import com.raquo.airstream.ownership.Subscription
import org.scalajs.dom.html.Canvas
import scala.util.Try

object SnapPreviewEditor {
  /** A Snap image's minimum height while nothing is `drawn`: `reservedHeight`, the height of what it replaces. Snap
    * draws its images a few browser tasks later; a view near the end of the page would otherwise shrink meanwhile, and
    * the browser would scroll the page up to its new end.
    */
  private[SnapEditor] def reserving(reservedHeight: Option[Double], drawn: Signal[Boolean]): Modifier[HtmlElement] =
    minHeight <-- drawn.map(done => reservedHeight.filterNot(_ => done).fold("")(height => s"${height}px"))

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
  private def createCanvas(xml: String, language: HumanLanguage): Element = {
    canvasTag(
      cls := "be-program-snap-renderer__canvas",
      aria.label := "Block program preview",
      widthAttr := 1,
      heightAttr := 1,
      onMountCallback { ctx =>
        val active = Var(true)
        new Subscription(ctx.owner, () => active.set(false))
        val canvas: Canvas = ctx.thisNode.ref.asInstanceOf[dom.HTMLCanvasElement]
        impl.whenReadyToPreview(language, () => {
          if active.now() then
            renderingError.set(None)
            impl.changeLanguage(language)
            impl.renderPreviewInto(xml, canvas, config)
            drawn.set(true)
        }, error => {
          if active.now() then Var.set(renderingError -> Some(s"Block preview unavailable: ${error.getMessage}"), drawn -> true)
        })
      }
    )
  }
  private lazy val previewCanvas: Element = {
    div(
      cls := "be-program-snap-renderer",
      SnapPreviewEditor.reserving(reservedHeight, drawn.signal),
      child.maybe <-- renderingError.signal.map(_.map(message => p(role := "alert", message))),
      child <-- stateSignal.map(state => Try(state.toSnapXml)).combineWith(humanLanguage).distinctByFn { (previous, next) =>
        previous._1.isSuccess && previous == next && renderingError.now().isEmpty
      }.map { (preview, language) =>
        preview.map(xml => createCanvas(xml, language)).getOrElse {
          renderingError.set(None)
          div("Preview unavailable for this draft.")
        }
      },
    )
  }
  override def getDomElement(): Element = previewCanvas
}
