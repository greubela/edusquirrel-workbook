package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import com.raquo.laminar.keys.SvgAttr
import com.raquo.laminar.nodes.ReactiveSvgElement
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.blocks.*
import it.evadid.core.datastructures.vectorShapes.renderer.SvgLaminarRenderer
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import org.scalajs.dom.SVGSVGElement

/** Laid-out block drawings and their SVG images. Program blocks carry their [[BlockRole]] as a class and a
  * `data-block-role` attribute for styling and tests; hit testing uses the laid-out roles, not the DOM.
  */
object BlockDrawing {
  /** The CSS class of the program drawing, which [[BlockWorkspace]] locates to convert pointer positions. */
  val programClass = "block-editor__drawing"

  def program(current: BeProgram, view: BlockView, config: BlockRenderingConfig,
              highlight: BlockHighlight = BlockHighlight()): AppElementRendered[Double] =
    BlockElements.layout(BeExpressionBlocks.program(current, view, config, highlight))

  def template(statement: BeExpression, label: Option[LanguageMap[HumanLanguage]], config: BlockRenderingConfig): AppElementRendered[Double] =
    BlockElements.layout(BeExpressionBlocks.template(statement, label, config))

  def image(logger: Logger, rendered: AppElementRendered[Double]): ReactiveSvgElement[SVGSVGElement] = SvgLaminarRenderer.renderSvgImage(logger, rendered)

  def programImage(logger: Logger, rendered: AppElementRendered[Double]): ReactiveSvgElement[SVGSVGElement] =
    SvgLaminarRenderer.renderSvgImage(logger, rendered, decorate).amend(svg.cls := programClass)

  private val roleAttr = SvgAttr("data-block-role", StringAsIsCodec, None)

  private val decorate: SvgLaminarRenderer.Decoration = rendered => rendered.elementConfig match {
    case BlockElementConfig(_, _, _, Some(role)) => role match {
      case BlockRole.Statement(_) => Seq(svg.cls := "block-editor__statement", roleAttr := "statement")
      case BlockRole.Value(_) => Seq(svg.cls := "block-editor__value", roleAttr := "value")
      case BlockRole.Slot(_) => Seq(svg.cls := "block-editor__slot", roleAttr := "slot")
    }
    case _ => Nil
  }
}
