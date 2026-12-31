package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.controls.EditorModes
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.ClusterLabMode
import it.evadid.workbook.interactions.clustering.*

/** The cluster lab on `answer` ([[ClusterExperiment]]) in three modes as tabs above its drawing ([[ClusterLabMode]];
  * `mode` shows only one): Data changes the points, Cluster runs the algorithm on them step by step, Analyze shows its
  * result and helps to choose the number of clusters. What the algorithm finds is derived from the experiment; what the
  * drawing shows beside it is kept while the editor is open. The side tabs are [[ClusterLabTabs]].
  */
final case class ClusterLabEditor(fullInfo: FullInfo, answer: Var[ClusterExperiment], mode: Option[ClusterLabMode]) extends Editor[ClusterExperiment] {
  private def t(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  private val found = ClusterLabRun(answer.signal)
  private val display = Var(ClusterPlot.Display())
  private val tabs = ClusterLabTabs(fullInfo, answer, found, display)

  private val modes: EditorModes[ClusterLabMode] = {
    val (first, others) = mode.fold((ClusterLabMode.Data, Seq(ClusterLabMode.Cluster, ClusterLabMode.Analyze)))(only => (only, Nil))
    EditorModes("cluster-lab", first, others, _.name, ClusterLabEditor.icon, mode => t(ClusterLabEditor.label(mode)), t(InteractionEditorLabel.ClusterLab("Modes")))
  }

  /** `content` once the data set is there. */
  private def withData[A](of: Signal[Option[A]])(content: A => HtmlElement): Element = div(cls := "cluster-lab__area",
    child <-- of.map(_.fold(p(role := "status", text <-- t(InteractionEditorLabel.ClusterLab("Loading"))))(content)))

  /** A click on `data`: removes the point hit, else adds one there. */
  private def togglePoint(data: ClusterData): ClusterPlot.Click = (at, perPixel) => {
    val hit = data.points.find(_.distanceTo(at) <= 6 * perPixel)
    val changed = hit.fold(data.withPoint(at))(data.withoutPoint)
    if ClusterData.isValid(changed) then answer.update(_.on(dataset = ClusterDataset.Own(changed)))
  }

  /** A click among the start `centers`: removes the centre hit, else adds one there while there are fewer than the most;
    * the centres are then chosen ones.
    */
  private def toggleCenter(kMeans: ClusterAlgorithm.KMeans, centers: Seq[Point[Double]]): ClusterPlot.Click = (at, perPixel) => {
    val hit = centers.find(_.distanceTo(at) <= 12 * perPixel)
    val changed = hit.fold(centers :+ at)(center => centers.filterNot(_ == center))
    if changed.size <= ClusterAlgorithm.maxK then answer.update(_.copy(algorithm = kMeans.copy(start = CenterStart.Chosen(changed))))
  }

  private def dataPlot: Element = withData(found.data)(data =>
    tabs.figure("data", ClusterPlot(data, ClusterPlot.view(data.points), Val(None), DistanceRule.Euclidean, withCenters = false, display.signal,
      Val(Some(togglePoint(data))))))

  private def plot(run: ClusterLabRun.Run, shown: Signal[Clustering], clicked: Signal[Option[ClusterPlot.Click]]): HtmlElement = {
    val centers = run.steps.headOption.toSeq.flatMap(_.centers)
    tabs.figure("clustering", ClusterPlot(run.data, ClusterPlot.view(run.data.points ++ centers), shown.map(Some(_)), run.algorithm.distance,
      withCenters = !run.algorithm.isInstanceOf[ClusterAlgorithm.Hierarchical], display.signal, clicked))
  }

  /** The algorithm step by step from its start, whose centres clicks choose in k-means. */
  private def runPlot: Element = withData(found.run) { run =>
    val navigator = StepNavigator(Val(run.steps.size - 1), t)
    val clicked = navigator.step.map(step => run.algorithm match {
      case kMeans: ClusterAlgorithm.KMeans if step == 0 => Some(toggleCenter(kMeans, run.steps.headOption.toSeq.flatMap(_.centers)))
      case _ => None
    })
    div(cls := "cluster-lab__run", plot(run, navigator.step.map(run.steps), clicked), Option.when(run.steps.size > 1)(navigator.element))
  }

  private def resultPlot: Element = withData(found.run)(run => plot(run, Val(run.result), Val(None)))

  override def getDomElement(): Element = div(cls := "editor-drawing-area cluster-lab", modes.area {
    case ClusterLabMode.Data => dataPlot
    case ClusterLabMode.Cluster => runPlot
    case ClusterLabMode.Analyze => resultPlot
  })

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = {
    def tab(mode: ClusterLabMode, content: () => Element) =
      mode -> HtmlTabElement.of(s"cluster-lab-${mode.name}", ClusterLabEditor.icon(mode), t(ClusterLabEditor.label(mode)), content)
    val displayTab = HtmlTabElement.of("cluster-lab-display", UiIcon.Image, t(InteractionEditorLabel.ClusterLab("TabDisplay")), () => tabs.display)
    modes.sideTabs(Seq(tab(ClusterLabMode.Data, () => tabs.data), tab(ClusterLabMode.Cluster, () => tabs.cluster), tab(ClusterLabMode.Analyze, () => tabs.analyze)) ++
      ClusterLabMode.values.map(_ -> displayTab)*)
  }

  override def dismissOnOutsideClick: Boolean = false
}

object ClusterLabEditor {
  private def icon(mode: ClusterLabMode): UiIcon = mode match {
    case ClusterLabMode.Data => UiIcon.Edit
    case ClusterLabMode.Cluster => UiIcon.Run
    case ClusterLabMode.Analyze => UiIcon.SectionGraph
  }

  private def label(mode: ClusterLabMode): LanguageMapContentId = mode match {
    case ClusterLabMode.Data => InteractionEditorLabel.ClusterLab("ModeData")
    case ClusterLabMode.Cluster => InteractionEditorLabel.ClusterLab("ModeCluster")
    case ClusterLabMode.Analyze => InteractionEditorLabel.ClusterLab("ModeAnalyze")
  }
}
