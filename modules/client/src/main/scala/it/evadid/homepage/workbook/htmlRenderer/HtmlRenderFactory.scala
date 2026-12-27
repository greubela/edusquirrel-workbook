package it.evadid.homepage.workbook.htmlRenderer

import it.evadid.workbook.interactions.programming.{ProgrammingExercise, ProgrammingExerciseStage}

import scala.util.control.NonFatal
import it.evadid.workbook.interactions.compression.CompressionExperimentInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.compression.CompressionExperimentRenderer
import it.evadid.workbook.interactions.evacuation.EvacuationSimulationInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation.EvacuationSimulationRenderer
import it.evadid.workbook.interactions.evacuation.EvacuationConstructFloorInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation.EvacuationConstructFloorRenderer
import it.evadid.workbook.interactions.evacuation.EvacuationFlowInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.evacuation.EvacuationFlowRenderer
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.homepage.control.model.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sql.HtmlSqlCommandExerciseRenderer
import it.evadid.workbook.interactions.sql.SqlCommandExercise
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlImageElement
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.codeTaskToggle.{HtmlCodeTaskToggleRenderer, HtmlSketchDownloadRenderer}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.reorderExercise.HtmlReorderInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching.{HtmlLikertScaleRenderer, HtmlMatchingInteractionRenderer}
import it.evadid.workbook.interactions.matching.{LikertScaleInteraction, MatchingInteraction}
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine.HtmlFindLineRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingExercise.HtmlSortingInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingReasonExercise.HtmlSortingReasonInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{HtmlTurtleStitchRecreateShapeRendererLegacy}
import it.evadid.homepage.workbook.htmlRenderer.structureRenderer.*
import it.evadid.workbook.interactions.mailbox.MailboxInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.mailbox.HtmlMailboxRenderer
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.qr.CreateQrCodeInteractionRenderer
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.*
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, LabeledNumberInteraction, TextInteraction}
import it.evadid.workbook.interactions.codeTaskToggle.{CodeTaskToggleInteraction, SketchDownloadInteraction}
import it.evadid.workbook.interactions.gpt.GptInteractionElement
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.TextInputWithScaffoldingAndGradingRenderer
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, ExerciseSelection}
import org.scalajs.dom.HTMLDivElement
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice.WorkbookContentChoiceInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.neuron.ThresholdNeuronRenderer
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.plot.CoordinatePlotRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.table.AnswerTableRenderer
import it.evadid.workbook.interactions.pixel.BinaryPixelInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel.BinaryPixelRenderer
import it.evadid.workbook.interactions.blockchain.SquareMiddleHashInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.SquareMiddleHashRenderer
import it.evadid.workbook.interactions.blockchain.Sha256Interaction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.Sha256Renderer
import it.evadid.workbook.interactions.blockchain.BlockchainInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.BlockchainRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.slideshow.HtmlSlideshowEditor
import it.evadid.workbook.interactions.text.UnicodeComparisonInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.text.UnicodeComparisonRenderer
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{SortListExercise}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.HtmlSortListExerciseRenderer
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.workbook.interactions.sorting.sortingExercise.SortingInteraction
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.SortingReasonInteraction

trait HtmlRenderFactory[T <: WorkbookElement] {

  def render(fullInfo: FullInfo, workbookElement: T): HtmlWorkbookElement[WorkbookElement, HtmlAppElement] = renderAppElement(fullInfo, workbookElement).asInstanceOf[HtmlWorkbookElement[WorkbookElement, HtmlAppElement]]

  def renderAppElement(fullInfo: FullInfo, workbookElement: T): HtmlWorkbookElement[T, HtmlAppElement]

  protected def laminarHelper(fullInfo: FullInfo): LaminarRenderHelper = LaminarRenderHelper(fullInfo)

  def placeholder(fullInfo: FullInfo, workbookElement: WorkbookElement, str: String): AtomarLineRendering = {
    val dom: ReactiveHtmlElement[HTMLDivElement] = div(s"${this.getClass.getName}::render cannot yet render an object because with the following information: $str!")
    AtomarLineRendering.basicLine(fullInfo, workbookElement, dom)
  }

}

object HtmlRenderFactory {

  trait LineBasedRenderingFactory[T <: WorkbookElement] extends HtmlRenderFactory[T] {
    override def renderAppElement(fullInfo: FullInfo, workbookElement: T): HtmlWorkbookElement[T, HtmlAppElement] =
      renderWorkbookElement(fullInfo, workbookElement).asInstanceOf[HtmlWorkbookElement[T, HtmlAppElement]]

    def renderWorkbookElement(fullInfo: FullInfo, workbookElement: T): HtmlWorkbookElement[WorkbookElement, AtomarLineRendering] = {
      HtmlWorkbookElement[WorkbookElement, AtomarLineRendering](workbookElement, createRendering(fullInfo, workbookElement))
    }

    protected def createRendering(fullInfo: FullInfo, workbookElement: T): AtomarLineRendering
  }

  private[workbook] def createPlaceholderElement[T <: WorkbookElement](fullInfo: FullInfo, workbookElement: T, msg: String): HtmlWorkbookElement[T, AtomarLineRendering] = {
    val dom: ReactiveHtmlElement[HTMLDivElement] = div(msg)
    val rl: AtomarLineRendering = AtomarLineRendering.basicLine(fullInfo, workbookElement, dom)
    HtmlWorkbookElement[T, AtomarLineRendering](workbookElement, rl)
  }

  /** Renders any element; an element without a renderer or whose renderer fails becomes a visible placeholder instead
    * of breaking the page.
    */
  def render[T <: WorkbookElement](fullInfo: FullInfo, anyElement: T): HtmlWorkbookElement[WorkbookElement, HtmlAppElement] =
    try renderingOf(anyElement).fold(missingRenderer(fullInfo, anyElement).asInstanceOf[HtmlWorkbookElement[WorkbookElement, HtmlAppElement]])(_(fullInfo))
    catch case NonFatal(e) =>
      createPlaceholderElement(fullInfo, anyElement, s"Cannot render Element ${anyElement.getClass.getSimpleName} because of exception: ${e.getMessage}")
        .asInstanceOf[HtmlWorkbookElement[WorkbookElement, HtmlAppElement]]

  def renderWorkbookElement[T <: WorkbookElement](fullInfo: FullInfo, anyElement: T): HtmlWorkbookElement[WorkbookElement, AtomarLineRendering] =
    lineRenderingOf(anyElement).fold(missingRenderer(fullInfo, anyElement))(_(fullInfo))

  /** How `element` renders on a page: exercise containers and selections as app elements of their own, the rest as
    * lines; none for a type without a renderer. Element classes are not sealed, so `HtmlRenderFactorySpec` checks that
    * every registered element type has one.
    */
  def renderingOf(element: WorkbookElement): Option[FullInfo => HtmlWorkbookElement[WorkbookElement, HtmlAppElement]] = element match {
    case c: ExerciseContainer => Some(fullInfo => HtmlExerciseContainerRenderer.render(fullInfo, c))
    case s: ExerciseSelection => Some(fullInfo => HtmlExerciseSelectionRenderer.render(fullInfo, s))
    case other => lineRenderingOf(other).map(_.andThen(_.asInstanceOf[HtmlWorkbookElement[WorkbookElement, HtmlAppElement]]))
  }

  private def lineRenderingOf(element: WorkbookElement): Option[FullInfo => HtmlWorkbookElement[WorkbookElement, AtomarLineRendering]] =
    element match {
      case p: TwoColumnPanel => Some(fullInfo => HtmlTwoColumnPanelRenderer.renderWorkbookElement(fullInfo, p))
      case g: ExerciseGroup => Some(fullInfo => HtmlExerciseGroupRenderer.renderWorkbookElement(fullInfo, g))
      case c: ContentDisplay => Some(fullInfo => HtmlContentDisplayRenderer.renderWorkbookElement(fullInfo, c))
      case b: LabeledWorkbookElement[?] => Some(fullInfo => HtmlLabeledWorkbookElementRenderer(b).renderWorkbookElement(fullInfo, b))
      case c: CollapsibleInstructionElement => Some(fullInfo => HtmlCollapsibleInstructionRenderer.renderWorkbookElement(fullInfo, c))
      case s: WorkbookSubmissionElement => Some(fullInfo => HtmlWorkbookSubmissionRenderer.renderWorkbookElement(fullInfo, s))
      case i: WorkbookImageElement => Some(fullInfo => HtmlProxyAppElementRenderer.renderWorkbookElement(fullInfo, i, HtmlImageElement(fullInfo, i)))
      // interactions
      case e: CompressionExperimentInteraction => Some(fullInfo => CompressionExperimentRenderer.renderWorkbookElement(fullInfo, e))
      case h: SquareMiddleHashInteraction => Some(fullInfo => SquareMiddleHashRenderer.renderWorkbookElement(fullInfo, h))
      case h: Sha256Interaction => Some(fullInfo => Sha256Renderer.renderWorkbookElement(fullInfo, h))
      case h: BlockchainInteraction => Some(fullInfo => BlockchainRenderer.renderWorkbookElement(fullInfo, h))
      case e: EvacuationSimulationInteraction => Some(fullInfo => EvacuationSimulationRenderer.renderWorkbookElement(fullInfo, e))
      case e: EvacuationConstructFloorInteraction => Some(fullInfo => EvacuationConstructFloorRenderer.renderWorkbookElement(fullInfo, e))
      case e: EvacuationFlowInteraction => Some(fullInfo => EvacuationFlowRenderer.renderWorkbookElement(fullInfo, e))
      case h: UnicodeComparisonInteraction => Some(fullInfo => UnicodeComparisonRenderer.renderWorkbookElement(fullInfo, h))
      case p: BinaryPixelInteraction => Some(fullInfo => BinaryPixelRenderer.renderWorkbookElement(fullInfo, p))
      case t: AnswerTableInteraction => Some(fullInfo => AnswerTableRenderer.renderWorkbookElement(fullInfo, t))
      case p: CoordinatePlotInteraction => Some(fullInfo => CoordinatePlotRenderer.renderWorkbookElement(fullInfo, p))
      case c: WorkbookContentChoiceInteraction => Some(fullInfo => WorkbookContentChoiceInteractionRenderer.renderWorkbookElement(fullInfo, c))
      case n: ThresholdNeuronInteraction => Some(fullInfo => ThresholdNeuronRenderer.renderWorkbookElement(fullInfo, n))
      case m: MailboxInteraction => Some(fullInfo => HtmlMailboxRenderer.renderWorkbookElement(fullInfo, m))
      case q: CreateQrCodeInteraction => Some(fullInfo => CreateQrCodeInteractionRenderer.renderWorkbookElement(fullInfo, q))
      case i: TextInteraction => Some(fullInfo => HtmlSimpleTextInteractionRenderer.renderWorkbookElement(fullInfo, i))
      case i: LabeledCheckboxInteraction => Some(fullInfo => HtmlBasicCheckboxRenderer.renderWorkbookElement(fullInfo, i))
      case i: LabeledNumberInteraction => Some(fullInfo => HtmlBasicNumberRenderer.renderWorkbookElement(fullInfo, i))
      case s: SortingInteraction => Some(fullInfo => HtmlSortingInteractionRenderer.renderWorkbookElement(fullInfo, s))
      case s: SortingReasonInteraction => Some(fullInfo => HtmlSortingReasonInteractionRenderer.renderWorkbookElement(fullInfo, s))
      case r: ReorderInteraction.ReorderCodeInteraction => Some(fullInfo => HtmlReorderInteractionRenderer.renderWorkbookElement(fullInfo, r))
      case r: ReorderInteraction.ReorderMapIdInteraction => Some(fullInfo => HtmlReorderInteractionRenderer.renderWorkbookElement(fullInfo, r))
      case c: CodeTaskToggleInteraction => Some(fullInfo => HtmlCodeTaskToggleRenderer.renderWorkbookElement(fullInfo, c))
      case d: SketchDownloadInteraction => Some(fullInfo => HtmlSketchDownloadRenderer.renderWorkbookElement(fullInfo, d))
      case i: MatchingInteraction => Some(fullInfo => HtmlMatchingInteractionRenderer.renderWorkbookElement(fullInfo, i))
      case i: LikertScaleInteraction => Some(fullInfo => HtmlLikertScaleRenderer.renderWorkbookElement(fullInfo, i))
      // plugins -- turtle
      case t: TurtleStitchRecreateShapeInteractionLegacy => Some(fullInfo => HtmlTurtleStitchRecreateShapeRendererLegacy.renderWorkbookElement(fullInfo, t))
      // plugins -- gpt
      case g: GptInteractionElement => Some(fullInfo => HtmlGptTextfieldInteractionRenderer.renderWorkbookElement(fullInfo, g))
      case t: TextInputWithScaffoldingAndGrading => Some(fullInfo => TextInputWithScaffoldingAndGradingRenderer.renderWorkbookElement(fullInfo, t))
      // plugins -- slideshow & reorder
      case s: Slideshow => Some(fullInfo => HtmlSlideshowEditor.renderWorkbookElement(fullInfo, s))
      case s: SqlCommandExercise => Some(fullInfo => HtmlSqlCommandExerciseRenderer.renderWorkbookElement(fullInfo, s))
      case p: ProgrammingExercise => Some(fullInfo => HtmlProgrammingExerciseRenderer.renderWorkbookElement(fullInfo, p))
      case s: ProgrammingExerciseStage => Some(fullInfo => HtmlProgrammingExerciseRenderer.Stage.renderWorkbookElement(fullInfo, s))
      case s: SortListExercise => Some(fullInfo => HtmlSortListExerciseRenderer.renderWorkbookElement(fullInfo, s))
      case f: FindLineProgrammingExercise => Some(fullInfo => HtmlFindLineRenderer.renderWorkbookElement(fullInfo, f))
      case _ => None
    }

  private def missingRenderer(fullInfo: FullInfo, element: WorkbookElement): HtmlWorkbookElement[WorkbookElement, AtomarLineRendering] =
    createPlaceholderElement(fullInfo, element, "HtmlRenderFactory cannot yet render objects of type '" + element.getClass.getName + "'!")

}
