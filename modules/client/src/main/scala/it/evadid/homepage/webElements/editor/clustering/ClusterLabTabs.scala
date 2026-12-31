package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.core.util.browser.BrowserFiles
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{FileChoice, NumberSpinner, UiIcon}
import it.evadid.homepage.webElements.download.SvgImage
import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.clustering.*
import org.scalajs.dom

import java.nio.charset.StandardCharsets.UTF_8
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Random

/** The cluster lab's side tabs ([[ClusterLabEditor]]): one for each of its modes, and what its drawing shows. */
final class ClusterLabTabs(fullInfo: FullInfo, answer: Var[ClusterExperiment], found: ClusterLabRun, shown: Var[ClusterPlot.Display]) {
  private val groups = Var(3)

  private def t(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  private def number(current: Signal[Int], min: Int, max: Int, change: Int => Unit): HtmlElement = {
    def set(text: String): Unit = NumberMode.Integer.read(text).map(_.value.toInt.max(min).min(max)).foreach(change)
    val field = input(typ := "text", inputMode := "numeric", value <-- current.map(_.toString), onChange.mapToValue --> set)
    NumberSpinner(field, NumberMode.Integer, () => field.ref.value, set)
  }

  private def choice(label: LanguageMapContentId, chosen: Signal[Boolean], choose: () => Unit): HtmlElement =
    LanguageSelectionLine.choice(t(label), chosen.distinct, choose, text <-- t(label))

  private def choices[A](options: Seq[A], label: A => LanguageMapContentId, chosen: Signal[A], choose: A => Unit): SideTabControls.Choices =
    SideTabControls.Choices(options.map(option => choice(label(option), chosen.map(_ == option), () => choose(option))))

  private def switch(on: Signal[Boolean], set: Boolean => Unit): HtmlElement = input(typ := "checkbox", checked <-- on, onChange.mapToChecked --> set)

  private def name(subject: String): String = InfoUtil.downloadName(s"cluster-lab-$subject")

  /** `drawing` with a button to download it as an image named after `subject`. */
  def figure(subject: String, drawing: SvgElement): HtmlElement = div(cls := "cluster-lab__figure", drawing,
    button(typ := "button", cls := "cluster-lab__download", title <-- t(InteractionEditorLabel.ClusterLab("DownloadImage")),
      aria.label <-- t(InteractionEditorLabel.ClusterLab("DownloadImage")), UiIcon.Download.element,
      onClick --> (_ => SvgImage.png(drawing.ref.asInstanceOf[dom.svg.SVG]).foreach(
        fullInfo.contentControl.downloadToDisc.downloadFile(name(subject) + ".png", _, "image/png")))))

  private def use(dataset: ClusterDataset): Unit = answer.update(_.on(dataset = dataset))

  /** The Data tab: examples, generated data sets, the axes' names and the data set as a file or text. */
  def data: Element = {
    val csvText = Var("")
    val csvError = Var(false)

    def read(text: String): Unit = ClusterData.fromCsv(text) match {
      case Right(data) => use(ClusterDataset.Own(data))
      case Left(_) => csvError.set(true)
    }

    val file = FileChoice(".csv,.txt,text/csv,text/plain", multiple = false,
      _.headOption.foreach(chosen => BrowserFiles.bytes(chosen).foreach(bytes => read(String(bytes, UTF_8)))), hidden = true)
    val current = found.data.map(_.getOrElse(ClusterData.empty))

    def axisName(name: ClusterData => String, changed: (ClusterData, String) => ClusterData): HtmlElement = input(typ := "text",
      value <-- current.map(name), onChange.mapToValue.compose(_.withCurrentValueOf(current)) --> ((typed, data) =>
        use(ClusterDataset.Own(changed(data, typed.replace(';', ','))))))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardExamples"),
        p(text <-- t(InteractionEditorLabel.ClusterLab("DataHint"))),
        SideTabControls.fields(
          t(InteractionEditorLabel.ClusterLab("Example")) -> select(
            option(value := "", text <-- t(InteractionEditorLabel.ClusterLab("ChooseExample")), selected <-- answer.signal.map(_.dataset match {
              case ClusterDataset.Own(_) => true
              case ClusterDataset.Example(_) => false
            })),
            ClusterExample.values.toSeq.map(example => option(value := example.toString, text <-- t(example.label),
              selected <-- answer.signal.map(_.dataset == ClusterDataset.Example(example)))),
            onChange.mapToValue --> (chosen => ClusterExample.values.find(_.toString == chosen).foreach(example => use(ClusterDataset.Example(example))))),
          t(InteractionEditorLabel.ClusterLab("XName")) -> axisName(_.xLabel, (data, typed) => data.copy(xLabel = typed)),
          t(InteractionEditorLabel.ClusterLab("YName")) -> axisName(_.yLabel, (data, typed) => data.copy(yLabel = typed))),
        p(role := "status", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("PointCount"), current.map(data => Seq(data.points.size.toString))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardGenerate"),
        SideTabControls.fields(t(InteractionEditorLabel.ClusterLab("Groups")) -> number(groups.signal, 1, ClusterAlgorithm.maxK, groups.set)),
        SideTabControls.tools(
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateGroups")),
            onClick --> (_ => use(ClusterDataset.Own(ClusterData.separatedGroups(groups.now(), Random()))))),
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateScattered")),
            onClick --> (_ => use(ClusterDataset.Own(ClusterData.scattered(groups.now() * 40, Random()))))),
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Clear")), onClick --> (_ => use(ClusterDataset.Own(ClusterData.empty)))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardText"),
        current.map(_.csv) --> (text => {
          csvText.set(text)
          csvError.set(false)
        }),
        SideTabControls.tools(file.input,
          SideTabControls.iconButton(UiIcon.Upload, t(InteractionEditorLabel.ClusterLab("Upload")), onClick --> (_ => file.open())),
          SideTabControls.iconButton(UiIcon.Download, t(InteractionEditorLabel.ClusterLab("Download")),
            onClick.compose(_.sample(current)) --> (data => fullInfo.contentControl.downloadToDisc.downloadFile(name("data") + ".csv", data.csv)))),
        textArea(rows := 8, controlled(value <-- csvText.signal, onInput.mapToValue --> csvText.writer), aria.label <-- t(InteractionEditorLabel.ClusterLab("CardText"))),
        p(role := "alert", cls := "cluster-lab__error", text <-- csvError.signal.flatMapSwitch(error =>
          if error then t(InteractionEditorLabel.ClusterLab("TextInvalid")) else Val(""))),
        SideTabControls.tools(button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Import")), onClick --> (_ => read(csvText.now()))))))
  }

  private val algorithm: Signal[ClusterAlgorithm] = answer.signal.map(_.algorithm).distinct

  private def configure(change: ClusterAlgorithm => ClusterAlgorithm): Unit = answer.update(current => current.copy(algorithm = change(current.algorithm)))

  private def kMeans(change: ClusterAlgorithm.KMeans => ClusterAlgorithm.KMeans): Unit = configure {
    case current: ClusterAlgorithm.KMeans => change(current)
    case other => other
  }

  /** The Cluster tab: normalising, the algorithm with its configuration, and the result. */
  def cluster: Element = {
    def newStart(): RandomStart = RandomStart(answer.now().algorithm.k.max(1), Random.nextLong())

    def drawAgain: Element = SideTabControls.tools(button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("DrawAgain")),
      onClick --> (_ => configure {
        case current @ ClusterAlgorithm.KMeans(CenterStart.RandomPoints(_), _, _, _) => current.copy(start = CenterStart.RandomPoints(newStart()))
        case current: ClusterAlgorithm.KMeans => current.copy(start = CenterStart.DataPoints(newStart()))
        case current: ClusterAlgorithm.Hierarchical => current
      })))

    def kMeansFields(current: Signal[ClusterAlgorithm.KMeans]): HtmlElement = div(cls := "side-tab-card",
      p(text <-- t(InteractionEditorLabel.ClusterLab("CenterHint"))),
      SideTabControls.fields(
        t(InteractionEditorLabel.ClusterLab("Start")) -> SideTabControls.Choices(Seq(
          choice(InteractionEditorLabel.ClusterLab("StartDataPoints"), current.map(_.start match {
            case CenterStart.DataPoints(_) => true
            case _ => false
          }), () => kMeans(_.copy(start = CenterStart.DataPoints(newStart())))),
          choice(InteractionEditorLabel.ClusterLab("StartRandomPoints"), current.map(_.start match {
            case CenterStart.RandomPoints(_) => true
            case _ => false
          }), () => kMeans(_.copy(start = CenterStart.RandomPoints(newStart())))),
          choice(InteractionEditorLabel.ClusterLab("StartChosen"), current.map(_.start match {
            case CenterStart.Chosen(_) => true
            case _ => false
          }), () => kMeans(_.copy(start = CenterStart.Chosen(Nil)))))),
        t(InteractionEditorLabel.ClusterLab("Center")) -> choices(CenterRule.values.toSeq, _.label, current.map(_.center), rule => kMeans(_.copy(center = rule))),
        t(InteractionEditorLabel.ClusterLab("Update")) -> choices(UpdateRule.values.toSeq, _.label, current.map(_.update), rule => kMeans(_.copy(update = rule)))),
      drawAgain)

    def hierarchicalFields(current: Signal[ClusterAlgorithm.Hierarchical]): Element = SideTabControls.fields(
      t(InteractionEditorLabel.ClusterLab("Linkage")) -> choices(Linkage.values.toSeq, _.label, current.map(_.linkage), linkage => configure {
        case hierarchical: ClusterAlgorithm.Hierarchical => hierarchical.copy(linkage = linkage)
        case other => other
      }))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardNormalize"),
        p(text <-- t(InteractionEditorLabel.ClusterLab("NormalizeHint"))),
        SideTabControls.fields(
          t(InteractionEditorLabel.ClusterLab("NormalizeX")) -> switch(answer.signal.map(_.normalization.x),
            on => answer.update(current => current.on(normalization = current.normalization.copy(x = on)))),
          t(InteractionEditorLabel.ClusterLab("NormalizeY")) -> switch(answer.signal.map(_.normalization.y),
            on => answer.update(current => current.on(normalization = current.normalization.copy(y = on)))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardAlgorithm"),
        SideTabControls.fields(
          t(InteractionEditorLabel.ClusterLab("Algorithm")) -> SideTabControls.Choices(Seq(
            choice(InteractionEditorLabel.ClusterLab("KMeans"), algorithm.map(_.isInstanceOf[ClusterAlgorithm.KMeans]),
              () => configure(old => ClusterAlgorithm.KMeans(CenterStart.DataPoints(newStart()), old.distance))),
            choice(InteractionEditorLabel.ClusterLab("Hierarchical"), algorithm.map(_.isInstanceOf[ClusterAlgorithm.Hierarchical]),
              () => configure(old => ClusterAlgorithm.Hierarchical(old.k.max(1), old.distance))))),
          t(InteractionEditorLabel.ClusterLab("K")) -> number(algorithm.map(_.k), 1, ClusterAlgorithm.maxK, k => configure(_.withK(k))),
          t(InteractionEditorLabel.ClusterLab("Distance")) -> choices(DistanceRule.values.toSeq, _.label, algorithm.map(_.distance), rule => configure(_.withDistance(rule)))),
        child.maybe <-- algorithm.map {
          case current: ClusterAlgorithm.KMeans => Some(current)
          case _ => None
        }.splitOption((_, current) => kMeansFields(current)),
        child.maybe <-- algorithm.map {
          case current: ClusterAlgorithm.Hierarchical => Some(current)
          case _ => None
        }.splitOption((_, current) => hierarchicalFields(current))),
      resultCard)
  }

  /** Each cluster of the result with its colour, its number of points and its centre, and how the run ended. */
  private def resultCard: Element = SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardResult"),
    p(role := "status", text <-- found.run.map(_.filter(!_.algorithm.isInstanceOf[ClusterAlgorithm.Hierarchical]).map(_.steps.size - 1)).distinct.flatMapSwitch {
      case Some(steps) if steps >= CenterClustering.maxSteps => fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("Stopped"), Seq(steps.toString))
      case Some(steps) => fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("Settled"), Seq(steps.toString))
      case None => Val("")
    }),
    child.maybe <-- found.run.map(_.map(run => table(cls := "cluster-lab__table",
      thead(tr(th(text <-- t(InteractionEditorLabel.ClusterLab("Cluster"))), th(text <-- t(InteractionEditorLabel.ClusterLab("Points"))),
        th(text <-- t(InteractionEditorLabel.ClusterLab("CenterColumn"))))),
      tbody(run.result.centers.zip(run.result.members(run.data.points)).zipWithIndex.map { case ((center, members), i) => tr(
        td(span(cls := s"cluster-lab__swatch cluster-color-$i"), (i + 1).toString),
        td(members.size.toString),
        td(s"(${ClusterPlot.number(center.x)}; ${ClusterPlot.number(center.y)})"))
      })))))

  /** The Analyze tab: the figures over k, the merges of a hierarchical clustering or the distances of k-means compared, and
    * the result. */
  def analyze: Element = {
    val k = algorithm.map(_.k)

    def curve(title: LanguageMapContentId, hint: LanguageMapContentId, subject: String, values: ClusterLabRun.Comparison => Seq[(Int, Double)]): Element =
      SideTabControls.card(fullInfo, title, p(text <-- t(hint)),
        child.maybe <-- found.comparison.map(_.map(comparison => figure(subject, CurvePlot(values(comparison), k)))))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardK"),
        p(text <-- t(InteractionEditorLabel.ClusterLab("KHint"))),
        SideTabControls.fields(k.map(value => s"k = $value") -> input(typ := "range", minAttr := "1", maxAttr := ClusterAlgorithm.maxK.toString,
          value <-- k.map(_.toString), onInput.mapToValue --> (typed => typed.toIntOption.foreach(chosen => configure(_.withK(chosen))))))),
      curve(InteractionEditorLabel.ClusterLab("CardElbow"), InteractionEditorLabel.ClusterLab("ElbowHint"), "elbow", _.squares),
      curve(InteractionEditorLabel.ClusterLab("CardSilhouette"), InteractionEditorLabel.ClusterLab("SilhouetteHint"), "silhouette", _.silhouettes),
      child.maybe <-- found.run.map(_.flatMap(run => run.algorithm match {
        case hierarchical: ClusterAlgorithm.Hierarchical => Some(SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardDendrogram"),
          p(text <-- t(InteractionEditorLabel.ClusterLab("DendrogramHint"))),
          figure("dendrogram", DendrogramPlot(hierarchical.dendrogram(run.data.points), run.result))))
        case _: ClusterAlgorithm.KMeans => Some(distancesCard(run))
      })),
      resultCard)
  }

  /** How many points would belong to another of the found centres by the other distance. */
  private def distancesCard(run: ClusterLabRun.Run): Element = {
    val changed = DistanceRule.values.filter(_ != run.algorithm.distance).map(other =>
      CenterClustering.assign(run.data.points, run.result.centers, other).clusters.zip(run.result.clusters).count(_ != _)).sum
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardDistances"),
      p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("OtherDistance"), Seq(changed.toString))))
  }

  /** What the drawing shows beside the points. */
  def display: Element = {
    def row(label: LanguageMapContentId, on: ClusterPlot.Display => Boolean, set: (ClusterPlot.Display, Boolean) => ClusterPlot.Display) =
      t(label) -> switch(shown.signal.map(on), chosen => shown.update(set(_, chosen)))

    SideTabControls.panel(SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardDisplay"), SideTabControls.fields(
      row(InteractionEditorLabel.ClusterLab("Regions"), _.regions, (d, on) => d.copy(regions = on)),
      row(InteractionEditorLabel.ClusterLab("Hulls"), _.hulls, (d, on) => d.copy(hulls = on)),
      row(InteractionEditorLabel.ClusterLab("Grid"), _.grid, (d, on) => d.copy(grid = on)),
      row(InteractionEditorLabel.ClusterLab("Ticks"), _.ticks, (d, on) => d.copy(ticks = on)),
      row(InteractionEditorLabel.ClusterLab("AxisNames"), _.names, (d, on) => d.copy(names = on)))))
  }
}
