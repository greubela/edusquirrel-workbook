package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, NumberSpinner, Playback, UiIcon}
import it.evadid.homepage.webElements.editor.{AnswerHistory, AnswerReset}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.controls.{EditorModes, SideTabControls}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.LanguageSelectionLine
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.content.ClusterLabMode
import it.evadid.workbook.interactions.clustering.*

import scala.concurrent.duration.DurationInt
import scala.util.Random

/** The cluster lab on `answer` ([[ClusteringAnswer]]): the data set and the clustering drawn on the left, in three
  * modes as tabs above it ([[ClusterLabMode]]; `mode` shows only one): Data changes the points, Cluster changes the
  * centres by hand or by steps of k-means, Analyze shows the clustering without changing it. Every change, a step too,
  * is a change of the answer, so the answer's history steps back and forth through a run. How a step computes and
  * whether the regions show are the tool's settings, kept while the editor is open.
  */
final case class ClusterLabEditor(fullInfo: FullInfo, answer: Var[ClusteringAnswer], reset: AnswerReset,
    mode: Option[ClusterLabMode]) extends Editor[ClusteringAnswer] {

  private def t(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  private val modes: EditorModes[ClusterLabMode] = {
    val (first, others) = mode.fold((ClusterLabMode.Data, Seq(ClusterLabMode.Cluster, ClusterLabMode.Analyze)))(only => (only, Nil))
    EditorModes("cluster-lab", first, others, _.name, {
      case ClusterLabMode.Data => UiIcon.Edit
      case ClusterLabMode.Cluster => UiIcon.Run
      case ClusterLabMode.Analyze => UiIcon.SectionGraph
    }, {
      case ClusterLabMode.Data => t(InteractionEditorLabel.ClusterLab("ModeData"))
      case ClusterLabMode.Cluster => t(InteractionEditorLabel.ClusterLab("ModeCluster"))
      case ClusterLabMode.Analyze => t(InteractionEditorLabel.ClusterLab("ModeAnalyze"))
    }, t(InteractionEditorLabel.ClusterLab("Modes")))
  }

  private val rules = Var(StepRules())
  private val start = Var(CenterStart.DataPoints)
  private val k = Var(answer.now().centers.size.max(1).min(KMeans.maxK))
  private val regions = Var(true)
  private val groups = Var(3)
  private val elbowUpTo = Var(8)
  private val csvText = Var("")
  private val csvError = Var(false)

  /** The answer's points; none while an example loads. */
  private val data: Signal[Option[ClusterData]] = answer.signal.map(_.dataset).distinct.flatMapSwitch(ClusterExamples.data)

  private val loadedData: Signal[ClusterData] = data.map(_.getOrElse(ClusterData.empty))

  /** The points as they are now, for the transitions; empty while an example loads. */
  private val dataNow = Var(ClusterData.empty)

  private def change(f: ClusteringAnswer => ClusteringAnswer): Unit = answer.update(f)

  private def stepNow(): Boolean = {
    val current = answer.now()
    val next = KMeans.step(dataNow.now().points, current.centers, current.distance, rules.now())
    if next != current.centers then change(_.copy(centers = next))
    next != current.centers && current.centers.nonEmpty
  }

  private val playback = Playback[Unit](Val(()), Val(500.millis), _ => stepNow())

  private val settled: Signal[Boolean] = answer.signal.combineWith(loadedData, rules.signal).map((a, d, r) => KMeans.settled(d.points, a.centers, a.distance, r))

  private def plot(colored: Boolean, clicked: Option[(Point[Double], Double) => Unit]): Element =
    div(cls := "cluster-lab__area",
      child <-- data.map(_.isEmpty).distinct.map(loading => if loading then p(role := "status", text <-- t(InteractionEditorLabel.ClusterLab("Loading")))
        else ClusterPlot(loadedData, answer.signal.map(_.centers), answer.signal.map(_.distance), colored, regions.signal, clicked)))

  /** A click on the points: removes the point hit, else adds one there. */
  private def togglePoint(at: Point[Double], perPixel: Double): Unit = {
    val current = dataNow.now()
    val hit = current.points.find(_.distanceTo(at) <= 6 * perPixel)
    val changed = hit.fold(current.withPoint(at))(current.withoutPoint)
    if ClusterData.isValid(changed) then change(_.withData(changed))
  }

  /** A click among the centres: removes the centre hit, else adds one there while there are fewer than the most. */
  private def toggleCenter(at: Point[Double], perPixel: Double): Unit = {
    val centers = answer.now().centers
    centers.find(_.distanceTo(at) <= 12 * perPixel) match {
      case Some(hit) => change(a => a.copy(centers = a.centers.filterNot(_ == hit)))
      case None if centers.size < KMeans.maxK => change(a => a.copy(centers = a.centers :+ at))
      case None => ()
    }
  }

  override def getDomElement(): Element = div(cls := "editor-drawing-area cluster-lab",
    data --> (loaded => loaded.foreach(dataNow.set)),
    playback.binder,
    modes.area {
      case ClusterLabMode.Data => plot(colored = false, Some(togglePoint))
      case ClusterLabMode.Cluster => plot(colored = true, Some(toggleCenter))
      case ClusterLabMode.Analyze => plot(colored = true, None)
    })

  private def number(current: Var[Int], min: Int, max: Int): HtmlElement = {
    def set(text: String): Unit = NumberMode.Integer.read(text).map(_.value.toInt.max(min).min(max)).foreach(current.set)
    val field = input(typ := "text", inputMode := "numeric", value <-- current.signal.map(_.toString), onChange.mapToValue --> set)
    NumberSpinner(field, NumberMode.Integer, () => field.ref.value, set)
  }

  private def choices[A](options: Seq[A], label: A => LanguageMapContentId, chosen: Signal[A], choose: A => Unit): SideTabControls.Choices =
    SideTabControls.Choices(options.map(option => LanguageSelectionLine.choice(t(label(option)), chosen.map(_ == option).distinct,
      () => choose(option), text <-- t(label(option)))))

  private def regionsField: (Signal[String], HtmlElement) = t(InteractionEditorLabel.ClusterLab("Regions")) ->
    input(typ := "checkbox", checked <-- regions.signal, onChange.mapToChecked --> regions.writer)

  /** The Data tab: examples, generated data sets, normalising and the data set as text. */
  private def dataTab: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardExamples"),
      p(text <-- t(InteractionEditorLabel.ClusterLab("DataHint"))),
      SideTabControls.fields(t(InteractionEditorLabel.ClusterLab("Example")) -> select(
        option(value := "", text <-- t(InteractionEditorLabel.ClusterLab("ChooseExample"))),
        ClusterExample.values.toSeq.map(example => option(value := example.toString, text <-- t(example.label),
          selected <-- answer.signal.map(_.dataset == ClusterDataset.Example(example)))),
        onChange.mapToValue --> (name => ClusterExample.values.find(_.toString == name)
          .foreach(example => change(_ => ClusteringAnswer(ClusterDataset.Example(example), Nil, answer.now().distance)))))),
      p(role := "status", text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("PointCount"),
        loadedData.map(data => Seq(data.points.size.toString)))),
      SideTabControls.tools(reset.button(t(InteractionEditorLabel.ClusterLab("Reset")), before = () => playback.pause()))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardGenerate"),
      SideTabControls.fields(t(InteractionEditorLabel.ClusterLab("Groups")) -> number(groups, 1, KMeans.maxK)),
      SideTabControls.tools(
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateGroups")),
          onClick --> (_ => change(a => ClusteringAnswer(ClusterDataset.Own(ClusterData.separatedGroups(groups.now(), Random())), Nil, a.distance)))),
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("GenerateScattered")),
          onClick --> (_ => change(a => ClusteringAnswer(ClusterDataset.Own(ClusterData.scattered(groups.now() * 40, Random())), Nil, a.distance)))),
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Clear")),
          onClick --> (_ => change(a => ClusteringAnswer(ClusterDataset.Own(ClusterData.empty), Nil, a.distance)))))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardNormalize"),
      p(text <-- t(InteractionEditorLabel.ClusterLab("NormalizeHint"))),
      SideTabControls.tools(
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("NormalizeX")),
          onClick --> (_ => change(_.normalized(dataNow.now(), ClusteringAnswer.Axis.X)))),
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("NormalizeY")),
          onClick --> (_ => change(_.normalized(dataNow.now(), ClusteringAnswer.Axis.Y)))))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardText"),
      loadedData.map(_.csv) --> (text => {
        csvText.set(text)
        csvError.set(false)
      }),
      textArea(rows := 8, controlled(value <-- csvText.signal, onInput.mapToValue --> csvText.writer), aria.label <-- t(InteractionEditorLabel.ClusterLab("CardText"))),
      p(role := "alert", cls := "cluster-lab__error", text <-- csvError.signal.flatMapSwitch(error =>
        if error then t(InteractionEditorLabel.ClusterLab("TextInvalid")) else Val(""))),
      SideTabControls.tools(button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("Import")),
        onClick --> (_ => ClusterData.fromCsv(csvText.now()) match {
          case Right(read) => change(a => ClusteringAnswer(ClusterDataset.Own(read), Nil, a.distance))
          case Left(_) => csvError.set(true)
        })))))

  /** The Cluster tab: the centres, running k-means, its rules and the result. */
  private def clusterTab: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardCenters"),
      p(text <-- t(InteractionEditorLabel.ClusterLab("CenterHint"))),
      SideTabControls.fields(
        t(InteractionEditorLabel.ClusterLab("K")) -> number(k, 1, KMeans.maxK),
        t(InteractionEditorLabel.ClusterLab("Start")) -> choices(CenterStart.values.toSeq, _.label, start.signal, start.set)),
      SideTabControls.tools(
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("ChooseCenters")),
          onClick --> (_ => change(_.copy(centers = KMeans.start(dataNow.now(), k.now(), start.now(), Random()))))),
        button(typ := "button", text <-- t(InteractionEditorLabel.ClusterLab("RemoveCenters")),
          disabled <-- answer.signal.map(_.centers.isEmpty), onClick --> (_ => change(_.copy(centers = Nil)))))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardRun"),
      AnswerHistory.group(t(InteractionEditorLabel.ClusterLab("CardRun")),
        AnswerHistory.button(UiIcon.StepNext, t(InteractionEditorLabel.ClusterLab("Step")),
          disabled <-- settled, onClick --> (_ => stepNow())),
        AnswerHistory.button(UiIcon.Run, t(InteractionEditorLabel.ClusterLab("Play")),
          disabled <-- playback.playing.combineWith(settled).map(_ || _), onClick --> (_ => playback.play())),
        AnswerHistory.button(UiIcon.Pause, t(InteractionEditorLabel.ClusterLab("Pause")),
          disabled <-- playback.playing.map(!_), onClick --> (_ => playback.pause())),
        AnswerHistory.button(UiIcon.StepLast, t(InteractionEditorLabel.ClusterLab("ToEnd")), disabled <-- settled, onClick --> (_ => {
          val current = answer.now()
          change(_.copy(centers = KMeans.converged(dataNow.now().points, current.centers, current.distance, rules.now())))
        }))),
      p(role := "status", text <-- answer.signal.map(_.centers.isEmpty).combineWith(settled).flatMapSwitch((none, done) =>
        if none then t(InteractionEditorLabel.ClusterLab("NoCenters"))
        else if done then t(InteractionEditorLabel.ClusterLab("Settled")) else t(InteractionEditorLabel.ClusterLab("NotSettled"))))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardRules"),
      SideTabControls.fields(
        t(InteractionEditorLabel.ClusterLab("Distance")) -> choices(DistanceRule.values.toSeq, _.label, answer.signal.map(_.distance),
          rule => change(_.copy(distance = rule))),
        t(InteractionEditorLabel.ClusterLab("Center")) -> choices(CenterRule.values.toSeq, _.label, rules.signal.map(_.center),
          rule => rules.update(_.copy(center = rule))),
        t(InteractionEditorLabel.ClusterLab("Update")) -> choices(UpdateRule.values.toSeq, _.label, rules.signal.map(_.update),
          rule => rules.update(_.copy(update = rule))),
        regionsField)),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardResult"), clusterTable))

  /** Each cluster with its colour, its number of points and its centre, and the WCSS. */
  private def clusterTable: Element = div(children <-- answer.signal.combineWith(loadedData).map((a, d) => {
    val clusters = KMeans.assign(d.points, a.centers, a.distance)
    Seq(table(cls := "cluster-lab__table",
      thead(tr(th(text <-- t(InteractionEditorLabel.ClusterLab("Cluster"))), th(text <-- t(InteractionEditorLabel.ClusterLab("Points"))),
        th(text <-- t(InteractionEditorLabel.ClusterLab("CenterColumn"))))),
      tbody(a.centers.zipWithIndex.map((c, i) => tr(
        td(span(cls := s"cluster-lab__swatch cluster-color-$i"), (i + 1).toString),
        td(clusters.count(_.contains(i)).toString),
        td(s"(${ClusterLabEditor.format(c.x)}; ${ClusterLabEditor.format(c.y)})"))))),
      p(text <-- t(InteractionEditorLabel.ClusterLab("Wcss")).map(_ + " " + ClusterLabEditor.format(KMeans.wcss(d.points, a.centers, a.distance)))))
  }))

  /** The Analyze tab: the elbow curve and what the other distance rule would change, without changing the answer. */
  private def analyzeTab: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardResult"), clusterTable, SideTabControls.fields(regionsField)),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardElbow"),
      p(text <-- t(InteractionEditorLabel.ClusterLab("ElbowHint"))),
      SideTabControls.fields(t(InteractionEditorLabel.ClusterLab("ElbowUpTo")) -> number(elbowUpTo, 2, KMeans.maxK)),
      child <-- loadedData.combineWith(answer.signal.map(_.distance), rules.signal, elbowUpTo.signal).map((d, distance, r, upTo) =>
        ElbowPlot(KMeans.elbow(d, 1 to upTo, distance, r), answer.now().centers.size))),
    SideTabControls.card(fullInfo, InteractionEditorLabel.ClusterLab("CardDistances"),
      p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ClusterLab("OtherDistance"), answer.signal.combineWith(loadedData).map((a, d) => {
        val other = DistanceRule.values.find(_ != a.distance).getOrElse(a.distance)
        Seq(KMeans.assign(d.points, a.centers, a.distance).zip(KMeans.assign(d.points, a.centers, other)).count(_ != _).toString)
      })))))

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = modes.sideTabs(
    ClusterLabMode.Data -> HtmlTabElement.of("cluster-lab-data", UiIcon.Edit, t(InteractionEditorLabel.ClusterLab("ModeData")), () => dataTab),
    ClusterLabMode.Cluster -> HtmlTabElement.of("cluster-lab-cluster", UiIcon.Run, t(InteractionEditorLabel.ClusterLab("ModeCluster")), () => clusterTab),
    ClusterLabMode.Analyze -> HtmlTabElement.of("cluster-lab-analyze", UiIcon.SectionGraph, t(InteractionEditorLabel.ClusterLab("ModeAnalyze")), () => analyzeTab))

  override def dismissOnOutsideClick: Boolean = false
}

object ClusterLabEditor {
  /** A coordinate or a sum shown with at most four significant digits. */
  def format(value: Double): String = BigDecimal(value).round(new java.math.MathContext(4)).bigDecimal.stripTrailingZeros.toPlainString
}
