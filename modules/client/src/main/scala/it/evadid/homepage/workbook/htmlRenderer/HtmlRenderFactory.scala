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
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.reorderExercise.HtmlReorderInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching.HtmlAssignmentRenderer
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.findLine.HtmlFindLineRenderer
import it.evadid.homepage.workbook.htmlRenderer.structureRenderer.*
import it.evadid.workbook.interactions.mailbox.MailboxInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.mailbox.HtmlMailboxRenderer
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.qr.CreateQrCodeInteractionRenderer
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.display.*
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, NumberInteraction, TextInteraction}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{HtmlMailPreviewRenderer, HtmlMailSortingSolutionRenderer, HtmlSketchDownloadRenderer}
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.predictRun.HtmlPredictRunRenderer
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, ExerciseSelection, LevelVariants}
import org.scalajs.dom.HTMLDivElement
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice.WorkbookContentChoiceInteractionRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.neuron.ThresholdNeuronRenderer
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.flowChain.FlowChainInteraction
import it.evadid.workbook.interactions.clustering.PointGroupsInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering.PointGroupsRenderer
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.imageMarks.ImageMarksRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.flowChain.FlowChainRenderer
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.plot.CoordinatePlotRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.table.AnswerTableRenderer
import it.evadid.workbook.interactions.sketch.LineSketchInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sketch.LineSketchRenderer
import it.evadid.workbook.interactions.pixel.{BinaryPixelInteraction, PixelGuessingInteraction}
import it.evadid.workbook.interactions.network.NetworkTrainingInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.network.NetworkTrainingRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel.{BinaryPixelRenderer, PixelGuessingRenderer}
import it.evadid.workbook.interactions.blockchain.SquareMiddleHashInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.SquareMiddleHashRenderer
import it.evadid.workbook.interactions.blockchain.Sha256Interaction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.Sha256Renderer
import it.evadid.workbook.interactions.blockchain.BlockchainInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.blockchain.BlockchainRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.slideshow.HtmlSlideshowEditor
import it.evadid.workbook.interactions.text.UnicodeComparisonInteraction
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.text.UnicodeComparisonRenderer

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
    case v: LevelVariants => Some(fullInfo => HtmlLevelVariantsRenderer.render(fullInfo, v))
    case other => lineRenderingOf(other).map(_.andThen(_.asInstanceOf[HtmlWorkbookElement[WorkbookElement, HtmlAppElement]]))
  }

  private def lineRenderingOf(element: WorkbookElement): Option[FullInfo => HtmlWorkbookElement[WorkbookElement, AtomarLineRendering]] =
    // The factory was chosen by the element's class, so it takes the element.
    lineFactoryOf(element).map(factory => fullInfo => factory.asInstanceOf[LineBasedRenderingFactory[WorkbookElement]].renderWorkbookElement(fullInfo, element))

  /** The renderer of `interaction` where it builds its view on an answer ([[AnswerView.Factory]]). */
  def answerViewFactoryOf[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): Option[AnswerView.Factory[F, WorkbookInteractionElement[F]]] =
    lineFactoryOf(interaction).collect { case factory: AnswerView.Factory[?, ?] =>
      // The factory was chosen by the interaction's class, so it takes the interaction and its answers.
      factory.asInstanceOf[AnswerView.Factory[F, WorkbookInteractionElement[F]]]
    }

  /** The renderer of `element` as a line; none for a type without one. */
  private def lineFactoryOf(element: WorkbookElement): Option[LineBasedRenderingFactory[?]] =
    element match {
      case p: ColumnPanel => Some(HtmlColumnPanelRenderer)
      case g: ExerciseGroup => Some(HtmlExerciseGroupRenderer)
      case c: ContentDisplay => Some(HtmlContentDisplayRenderer)
      case b: LabeledWorkbookElement[?] => Some(HtmlLabeledWorkbookElementRenderer(b))
      case c: CollapsibleInstructionElement => Some(HtmlCollapsibleInstructionRenderer)
      case s: WorkbookSubmissionElement => Some(HtmlWorkbookSubmissionRenderer)
      case d: SketchDownload => Some(HtmlSketchDownloadRenderer)
      case m: MailPreview => Some(HtmlMailPreviewRenderer)
      case m: MailSortingSolution => Some(HtmlMailSortingSolutionRenderer)
      case u: UnreadableElement => Some(HtmlUnreadableElementRenderer)
      // interactions
      case e: CompressionExperimentInteraction => Some(CompressionExperimentRenderer)
      case h: SquareMiddleHashInteraction => Some(SquareMiddleHashRenderer)
      case h: Sha256Interaction => Some(Sha256Renderer)
      case h: BlockchainInteraction => Some(BlockchainRenderer)
      case e: EvacuationSimulationInteraction => Some(EvacuationSimulationRenderer)
      case e: EvacuationConstructFloorInteraction => Some(EvacuationConstructFloorRenderer)
      case e: EvacuationFlowInteraction => Some(EvacuationFlowRenderer)
      case h: UnicodeComparisonInteraction => Some(UnicodeComparisonRenderer)
      case p: BinaryPixelInteraction => Some(BinaryPixelRenderer)
      case g: PixelGuessingInteraction => Some(PixelGuessingRenderer)
      case s: LineSketchInteraction => Some(LineSketchRenderer)
      case e: NetworkTrainingInteraction => Some(NetworkTrainingRenderer)
      case t: AnswerTableInteraction => Some(AnswerTableRenderer)
      case c: FlowChainInteraction => Some(FlowChainRenderer)
      case m: ImageMarksInteraction => Some(ImageMarksRenderer)
      case g: PointGroupsInteraction => Some(PointGroupsRenderer)
      case p: CoordinatePlotInteraction => Some(CoordinatePlotRenderer)
      case c: WorkbookContentChoiceInteraction => Some(WorkbookContentChoiceInteractionRenderer)
      case n: ThresholdNeuronInteraction => Some(ThresholdNeuronRenderer)
      case m: MailboxInteraction => Some(HtmlMailboxRenderer)
      case q: CreateQrCodeInteraction => Some(CreateQrCodeInteractionRenderer)
      case i: TextInteraction => Some(HtmlSimpleTextInteractionRenderer)
      case i: LabeledCheckboxInteraction => Some(HtmlBasicCheckboxRenderer)
      case i: NumberInteraction => Some(HtmlNumberInteractionRenderer)
      case r: ReorderInteraction => Some(HtmlReorderInteractionRenderer)
      case i: AssignmentInteraction => Some(HtmlAssignmentRenderer)
      // plugins -- turtle
      // plugins -- gpt
      // plugins -- slideshow & reorder
      case s: Slideshow => Some(HtmlSlideshowEditor)
      case s: SqlCommandExercise => Some(HtmlSqlCommandExerciseRenderer)
      case r: PredictRunInteraction => Some(HtmlPredictRunRenderer)
      case p: ProgrammingExercise => Some(HtmlProgrammingExerciseRenderer)
      case s: ProgrammingExerciseStage => Some(HtmlProgrammingExerciseRenderer.Stage)
      case f: FindLineProgrammingExercise => Some(HtmlFindLineRenderer)
      case _ => None
    }

  private def missingRenderer(fullInfo: FullInfo, element: WorkbookElement): HtmlWorkbookElement[WorkbookElement, AtomarLineRendering] =
    createPlaceholderElement(fullInfo, element, "HtmlRenderFactory cannot yet render objects of type '" + element.getClass.getName + "'!")

}
