package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.browser.BrowserFiles
import it.evadid.core.util.logging.derived.ConsoleLogger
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
import scala.util.{Failure, Random, Success}

/** The cluster lab's side tabs ([[ClusterLabEditor]]): one for each of its modes, and what its drawing shows. */
final class ClusterLabTabs(fullInfo: FullInfo, answer: Var[ClusterExperiment], found: ClusterLabRun, shown: Var[ClusterPlot.Display]) {
  private val groups = Var(3)

  private def t(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  /** A choice that is chosen where `is` holds and else makes it hold by `change`; chosen again it changes nothing, so
    * that what is configured further stays.
    */
  private def choice(label: LanguageMapContentId, is: ClusterExperiment => Boolean, change: ClusterExperiment => ClusterExperiment): HtmlElement =
    LanguageSelectionLine.choice(t(label), answer.signal.map(is).distinct,
      () => answer.update(current => if is(current) then current else change(current)), text <-- t(label))

  private def switch(on: Signal[Boolean], set: Boolean => Unit): HtmlElement = input(typ := "checkbox", checked <-- on, onChange.mapToChecked --> set)

  private def name(subject: String): String = InfoUtil.downloadName(s"cluster-lab-$subject")

  /** `drawing` with a button to download it as an image named after `subject`. */
  def figure(subject: String, drawing: SvgElement): HtmlElement = div(cls := "cluster-lab__figure", drawing,
    button(typ := "button", cls := "cluster-lab__download", title <-- t(InteractionEditorLabel.ClusterLab("DownloadImage")),
      aria.label <-- t(InteractionEditorLabel.ClusterLab("DownloadImage")), UiIcon.Download.element,
      onClick --> (_ => SvgImage.png(drawing.ref.asInstanceOf[dom.svg.SVG]).onComplete {
        case Success(png) => fullInfo.contentControl.downloadToDisc.downloadFile(name(subject) + ".png", png, "image/png")
        case Failure(error) => ClusterLabTabs.logger.logExceptionWarn(s"The image $subject could not be made", error)
      })))

  private def use(dataset: ClusterDataset): Unit = answer.update(_.on(dataset = dataset))

  /** The Data tab: examples, generated data sets, the axes' names and the data set as a file or text. */
  def data: Element = {
    val csvText = Var("")
    val csvProblem = Var(Option.empty[ClusterDataProblem])

    def read(text: String): Unit = ClusterData.fromCsv(text) match {
      case Right(data) =>
        csvProblem.set(None)
        use(ClusterDataset.Own(data))
      case Left(problem) => csvProblem.set(Some(problem))
    }

    val file = FileChoice(".csv,.txt,text/csv,text/plain", multiple = false,
      _.headOption.foreach(chosen => BrowserFiles.bytes(chosen).foreach(bytes => read(String(bytes, UTF_8)))), hidden = true)
    val current = found.data.map(_.toOption.getOrElse(ClusterData.empty))

    /** An axis name's field, which shows the name accepted. */
    def axisName(name: ClusterData => String, changed: (ClusterData, String) => ClusterData): HtmlElement = {
      val field = input(typ := "text", value <-- current.map(name))
      field.amend(onChange.mapToValue.compose(_.withCurrentValueOf(current)) --> { (typed, data) =>
        val renamed = changed(data, typed)
        field.ref.value = name(renamed)
        if renamed != data then answer.update(_.copy(dataset = ClusterDataset.Own(renamed)))
      })
    }

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardExamples"),
        p(text <-- t(InteractionEditorLabel.ClusterLab("DataHint"))),
        SideTabControls.choiceGroup(t(InteractionEditorLabel.ClusterLab("Example")), SideTabControls.Choices(
          ClusterExample.values.toSeq.map(example => choice(example.label, _.dataset == ClusterDataset.Example(example),
            _.on(dataset = ClusterDataset.Example(example)))), SideTabControls.stacked)),
        SideTabControls.fields(
          t(InteractionEditorLabel.ClusterLab("XName")) -> axisName(_.xLabel, (data, typed) => data.withNames(x = typed)),
          t(InteractionEditorLabel.ClusterLab("YName")) -> axisName(_.yLabel, (data, typed) => data.withNames(y = typed))),
        p(role := "status", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("PointCount"), current.map(data => Seq(data.points.size.toString))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardGenerate"),
        SideTabControls.fields(t(InteractionEditorLabel.ClusterLab("Groups")) -> NumberSpinner.whole(groups.signal, 1, ClusterAlgorithm.maxK, groups.set)),
        SideTabControls.tools(
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateGroups")),
            onClick --> (_ => use(ClusterDataset.Own(ClusterData.separatedGroups(groups.now(), Random()))))),
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateScattered")),
            onClick --> (_ => use(ClusterDataset.Own(ClusterData.scattered(groups.now() * 40, Random()))))),
          button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Clear")), onClick --> (_ => use(ClusterDataset.Own(ClusterData.empty)))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardText"),
        current.map(_.csv) --> (text => {
          csvText.set(text)
          csvProblem.set(None)
        }),
        SideTabControls.tools(file.input,
          SideTabControls.iconButton(UiIcon.Upload, t(InteractionEditorLabel.ClusterLab("Upload")), onClick --> (_ => file.open())),
          SideTabControls.iconButton(UiIcon.Download, t(InteractionEditorLabel.ClusterLab("Download")),
            onClick.compose(_.sample(current)) --> (data => fullInfo.contentControl.downloadToDisc.downloadFile(name("data") + ".csv", data.csv)))),
        textArea(rows := 8, controlled(value <-- csvText.signal, onInput.mapToValue --> csvText.writer), aria.label <-- t(InteractionEditorLabel.ClusterLab("CardText"))),
        p(role := "alert", cls := "side-tab-error", text <-- csvProblem.signal.flatMapSwitch(
          _.fold(Val(""))(problem => fullInfo.signals.messageSignal(problem.text)))),
        SideTabControls.tools(button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Import")), onClick --> (_ => read(csvText.now()))))))
  }

  private val algorithm: Signal[ClusterAlgorithm] = answer.signal.map(_.algorithm).distinct

  private def configure(change: ClusterAlgorithm => ClusterAlgorithm): Unit = answer.update(_.configured(change))

  private def kMeans(change: ClusterAlgorithm.KMeans => ClusterAlgorithm.KMeans): Unit = configure {
    case current: ClusterAlgorithm.KMeans => change(current)
    case other => other
  }

  /** The Cluster tab: normalising, the algorithm with its configuration, and the result. */
  def cluster: Element = {
    def newStart(algorithm: ClusterAlgorithm): RandomStart = RandomStart(algorithm.k.max(1), Random.nextLong())

    def startChoice(label: LanguageMapContentId, is: CenterStart => Boolean, start: ClusterAlgorithm => CenterStart): HtmlElement =
      choice(label, _.algorithm match {
        case kMeans: ClusterAlgorithm.KMeans => is(kMeans.start)
        case _: ClusterAlgorithm.Hierarchical => false
      }, _.configured {
        case kMeans: ClusterAlgorithm.KMeans => kMeans.copy(start = start(kMeans))
        case other => other
      })

    def drawAgain: Element = SideTabControls.tools(button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("DrawAgain")),
      onClick --> (_ => configure {
        case current @ ClusterAlgorithm.KMeans(CenterStart.RandomPoints(_), _, _, _) => current.copy(start = CenterStart.RandomPoints(newStart(current)))
        case current: ClusterAlgorithm.KMeans => current.copy(start = CenterStart.DataPoints(newStart(current)))
        case current: ClusterAlgorithm.Hierarchical => current
      })))

    def kMeansFields(current: Signal[ClusterAlgorithm.KMeans]): HtmlElement = div(cls := "side-tab-card",
      p(text <-- t(InteractionEditorLabel.ClusterLab("CenterHint"))),
      SideTabControls.fields(
        t(InteractionEditorLabel.ClusterLab("Start")) -> SideTabControls.Choices(Seq(
          startChoice(InteractionEditorLabel.ClusterLab("StartDataPoints"), _.isInstanceOf[CenterStart.DataPoints], old => CenterStart.DataPoints(newStart(old))),
          startChoice(InteractionEditorLabel.ClusterLab("StartRandomPoints"), _.isInstanceOf[CenterStart.RandomPoints], old => CenterStart.RandomPoints(newStart(old))),
          startChoice(InteractionEditorLabel.ClusterLab("StartChosen"), _.isInstanceOf[CenterStart.Chosen], _ => CenterStart.Chosen(Nil)))),
        t(InteractionEditorLabel.ClusterLab("Center")) -> SideTabControls.Choices.named(CenterRule.values.toSeq, option => t(option.label), current.map(_.center),
          rule => kMeans(_.copy(center = rule))),
        t(InteractionEditorLabel.ClusterLab("Update")) -> SideTabControls.Choices.named(UpdateRule.values.toSeq, option => t(option.label), current.map(_.update),
          rule => kMeans(_.copy(update = rule)))),
      drawAgain)

    def hierarchicalFields(current: Signal[ClusterAlgorithm.Hierarchical]): Element = SideTabControls.fields(
      t(InteractionEditorLabel.ClusterLab("Linkage")) -> SideTabControls.Choices.named(Linkage.values.toSeq, option => t(option.label), current.map(_.linkage),
          linkage => configure {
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
            choice(InteractionEditorLabel.ClusterLab("KMeans"), _.algorithm.isInstanceOf[ClusterAlgorithm.KMeans],
              _.configured(old => ClusterAlgorithm.KMeans(CenterStart.DataPoints(newStart(old)), old.distance))),
            choice(InteractionEditorLabel.ClusterLab("Hierarchical"), _.algorithm.isInstanceOf[ClusterAlgorithm.Hierarchical],
              _.configured(old => ClusterAlgorithm.Hierarchical(old.k.max(1), old.distance))))),
          t(InteractionEditorLabel.ClusterLab("K")) -> NumberSpinner.whole(algorithm.map(_.k), 1, ClusterAlgorithm.maxK, k => configure(_.withK(k))),
          t(InteractionEditorLabel.ClusterLab("Distance")) -> SideTabControls.Choices.named(DistanceRule.values.toSeq, option => t(option.label), algorithm.map(_.distance),
          rule => configure(_.withDistance(rule)))),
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
    p(role := "status", text <-- found.run.map(_.toOption.filter(!_.algorithm.isInstanceOf[ClusterAlgorithm.Hierarchical]).map(_.steps.size - 1)).distinct.flatMapSwitch {
      case Some(steps) if steps >= CenterClustering.maxSteps => fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("Stopped"), Seq(steps.toString))
      case Some(steps) => fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("Settled"), Seq(steps.toString))
      case None => Val("")
    }),
    child.maybe <-- found.run.map(_.toOption.map(run => table(cls := "cluster-lab__table",
      thead(tr(th(text <-- t(InteractionEditorLabel.ClusterLab("Cluster"))), th(text <-- t(InteractionEditorLabel.ClusterLab("Points"))),
        th(text <-- t(InteractionEditorLabel.ClusterLab("CenterColumn"))))),
      tbody(run.result.centers.zip(run.result.members(run.data.points)).zipWithIndex.map { case ((center, members), i) => tr(
        td(span(cls := s"cluster-lab__swatch ${PointFigure.colorClass(i)}"), (i + 1).toString),
        td(members.size.toString),
        td(s"(${ClusterPlot.number(center.x)}; ${ClusterPlot.number(center.y)})"))
      })))))

  /** The Analyze tab: the figures over k, the merges of a hierarchical clustering or the distances of k-means compared, and
    * the result. */
  def analyze: Element = {
    val k = algorithm.map(_.k)

    def curve(title: LanguageMapContentId, hint: LanguageMapContentId, subject: String, values: ClusterComparison => Seq[(Int, Double)]): Element =
      SideTabControls.card(fullInfo, title, p(text <-- t(hint)),
        child.maybe <-- found.comparison.map(_.toOption.map(comparison => figure(subject, CurvePlot(values(comparison), k)))))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardK"),
        p(text <-- t(InteractionEditorLabel.ClusterLab("KHint"))),
        SideTabControls.fields(k.map(value => s"k = $value") -> input(typ := "range", minAttr := "1", maxAttr := ClusterAlgorithm.maxK.toString,
          value <-- k.map(_.toString), onInput.mapToValue --> (typed => typed.toIntOption.foreach(chosen => configure(_.withK(chosen))))))),
      curve(InteractionEditorLabel.ClusterLab("CardElbow"), InteractionEditorLabel.ClusterLab("ElbowHint"), "elbow", _.squares),
      curve(InteractionEditorLabel.ClusterLab("CardSilhouette"), InteractionEditorLabel.ClusterLab("SilhouetteHint"), "silhouette", _.silhouettes),
      child.maybe <-- found.run.map(_.toOption.map(run => run.dendrogram match {
        case Some(dendrogram) => SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardDendrogram"),
          p(text <-- t(InteractionEditorLabel.ClusterLab("DendrogramHint"))),
          figure("dendrogram", DendrogramPlot(dendrogram, run.result)))
        case None => distancesCard(run)
      })),
      resultCard)
  }

  /** How many points would belong to another of the found centres by the other distance. */
  private def distancesCard(run: ClusterRun): Element = {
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

object ClusterLabTabs {
  private val logger = ConsoleLogger("Cluster lab")
}
