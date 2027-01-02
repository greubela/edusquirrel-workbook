package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.Loadable
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{DrawingPointer, HtmlTabElement, StepPlayer, UiIcon}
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
  private val display = Var(ClusterLabDisplay())
  private val tabs = ClusterLabTabs(fullInfo, answer, found, display)

  private val modes: EditorModes[ClusterLabMode] =
    EditorModes("cluster-lab", ClusterLabMode.Data, Seq(ClusterLabMode.Cluster, ClusterLabMode.Analyze), _.name, ClusterLabEditor.icon,
      mode => t(ClusterLabEditor.label(mode)), t(InteractionEditorLabel.ClusterLab("Modes")), mode)

  /** `content` once the data set is there; until then, or where it cannot be read, a line that says so. */
  private def withData[A](of: Signal[Loadable[A]])(content: A => HtmlElement): Element = div(cls := "cluster-lab__area",
    child <-- of.map {
      case Loadable.Ready(found) => content(found)
      case Loadable.Pending => p(role := "status", text <-- t(InteractionEditorLabel.ClusterLab("Loading")))
      case failed: Loadable.Failed =>
        p(role := "alert", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("LoadFailed"), Seq(failed.message)))
    })

  /** A click on `data`: removes the point hit, else adds one there. */
  private def togglePoint(data: ClusterData)(click: DrawingPointer): Unit =
    answer.update(_.on(dataset = ClusterDataset.Own(data.toggled(click.at, 6 * click.perPixel))))

  /** A click among the start `centers`: removes the centre hit, else adds one there; the centres are then chosen ones. */
  private def toggleCenter(kMeans: ClusterAlgorithm.KMeans, centers: Seq[Point[Double]])(click: DrawingPointer): Unit =
    answer.update(_.copy(algorithm = kMeans.withCenterToggled(centers, click.at, 12 * click.perPixel)))

  /** `drawing`, which shows `view`, where a click does what `clicked` says at the time. */
  private def clickable(drawing: Signal[PointDrawing], view: ClusterView, clicked: Signal[Option[DrawingPointer => Unit]]): SvgElement =
    PointPlot(drawing).amend(svg.cls("cluster-lab__plot--clickable") <-- clicked.map(_.nonEmpty),
      onClick.compose(_.withCurrentValueOf(clicked)) --> ((event, click) => click.foreach(_(PointPlot.pointer(event, view)))))

  /** The data set with the part of it that shows, which stays in place while clicks change single points. */
  private def dataPlot: Element = {
    val viewed = found.data.scanLeft(_.map(data => (data, ClusterView.of(data.points))))((before, now) => now.map(data =>
      (data, before.toOption.fold(ClusterView.of(data.points))((old, view) => view.following(old.points, data.points)))))
    withData(viewed)((data, view) => tabs.figure("data",
      clickable(display.signal.map(_.drawing(data, view, None, None)), view, Val(Some(togglePoint(data))))))
  }

  private def plot(run: ClusterRun, shown: Signal[Clustering], clicked: Signal[Option[DrawingPointer => Unit]]): HtmlElement = {
    val centers = run.steps.headOption.toSeq.flatMap(_.centers)
    val view = ClusterView.of(run.data.points ++ centers)
    val centersBy = run.algorithm match {
      case kMeans: ClusterAlgorithm.KMeans => Some(kMeans.distance)
      case _: ClusterAlgorithm.Hierarchical => None
    }
    tabs.figure("clustering", clickable(display.signal.combineWith(shown).map((display, found) => display.drawing(run.data, view, Some(found), centersBy)), view, clicked))
  }

  /** The algorithm step by step from its start, whose centres clicks choose in k-means. */
  private def runPlot: Element = withData(found.run) { run =>
    val player = StepPlayer.keepingPosition(Val(run.steps.size - 1))
    val clicked = player.position.map(step => run.algorithm match {
      case kMeans: ClusterAlgorithm.KMeans if step == 0 => Some(toggleCenter(kMeans, run.steps.headOption.toSeq.flatMap(_.centers)))
      case _ => None
    })
    div(cls := "cluster-lab__run", plot(run, player.position.map(run.steps), clicked), Option.when(run.steps.size > 1)(StepNavigator(player, t).element))
  }

  private def resultPlot: Element = withData(found.run)(run => plot(run, Val(run.result), Val(None)))

  override def getDomElement(): Element = modes.area() {
    case ClusterLabMode.Data => dataPlot
    case ClusterLabMode.Cluster => runPlot
    case ClusterLabMode.Analyze => resultPlot
  }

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
