package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{FileChoice, NumberSpinner, UiIcon}
import it.evadid.core.util.browser.BrowserFiles
import it.evadid.evacuation.evacuationFlow.io.EvaFlowGraphText
import it.evadid.core.datastructures.number.NumberMode
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowBackground, EvacuationFlowInteraction, EvacuationFlowScenario}
import org.scalajs.dom

import scala.concurrent.ExecutionContext

/** Editing a flow scenario `answer`, with the original application's scenario editor and manager, in the parts the
  * flow simulator shows: the drawing area ([[canvas]]), where a click does what the chosen tool does; the Edit tab
  * ([[controls]]: the tools and the selected router or connection, to edit or delete); and the Scenario tab
  * ([[scenario]]: presets, reset, the scenario's area, background image and text form, Load/Store as JSON or Base64).
  * Each change is a valid scenario ([[EvacuationFlowInteraction.isValid]]).
  */
final class EvacuationFlowEditing(fullInfo: FullInfo, answer: Var[EvacuationFlowScenario], reset: AnswerReset) {

  import EvacuationFlowEditing.*

  private val tool = Var(Tool.AddRouter)
  private val chosen = Var(Option.empty[Selection])
  /** The chosen router or connection while the scenario still holds it. */
  private val selection: Signal[Option[Selection]] = answer.signal.combineWith(chosen.signal).map((scenario, current) => current.filter(_.isIn(scenario.graph))).distinct
  /** The scenario text box: what Load reads and Store writes. */
  private val scenarioText = Var("")
  /** Why the last Load or background image was not taken. */
  private val problem = Var(Option.empty[String])
  private val graph: Signal[EvaGraphModel] = answer.signal.map(_.graph)


  /** Applies `update` if it gives a valid scenario; whether it did. */
  private def changeScenario(update: EvacuationFlowScenario => EvacuationFlowScenario): Boolean = {
    val changed = update(answer.now())
    EvacuationFlowInteraction.isValid(changed) && {
      answer.set(changed);
      true
    }
  }

  private def change(update: EvaGraphModel => EvaGraphModel): Unit = changeScenario(scenario => scenario.withGraph(update(scenario.graph)))

  private def currentGraph: EvaGraphModel = answer.now().graph

  private def chosenRouter: Option[Router] = chosen.now().collect { case Selection.OfRouter(router) if currentGraph.nodesList.contains(router) => router }

  private def click(pos: Point[Double]): Unit = {
    val graph = currentGraph
    val hit = graph.closestRouter(pos).filter(_._2 <= hitDistance).map(_._1)
    tool.now() match {
      case Tool.Select => chosen.set(hit.map(Selection.OfRouter(_))
        .orElse(graph.connectionNear(pos, hitDistance / 2).map(edge => Selection.OfConnection(edge.start, edge.dest))))
      case Tool.AddRouter =>
        val router = hit.getOrElse(Router(Point(Math.round(pos.x).toDouble, Math.round(pos.y).toDouble)))
        change(_.addNode(router))
        chosen.set(Option.when(currentGraph.nodesList.contains(router))(Selection.OfRouter(router)))
      case Tool.Connect => hit match {
        case Some(router) =>
          chosenRouter.filter(start => start != router && graph.allEdgesBetween(start, router).isEmpty)
            .foreach(start => change(_.+=(start, router, 1)))
          chosen.set(Some(Selection.OfRouter(router)))
        case None => chosen.set(None)
      }
    }
  }

  /** A whole number from `min` to `max`, typed or stepped by one with the spinner; out of range it is clamped. */
  private def numberInput(current: Signal[Int], min: Int, max: Int, update: Int => Unit): HtmlElement = {
    def set(text: String): Unit = NumberMode.Integer.read(text).map(_.value.toInt.max(min).min(max)).foreach(update)

    val field = input(typ := "text", inputMode := "numeric", value <-- current.map(_.toString), onChange.mapToValue --> set)
    NumberSpinner(field, NumberMode.Integer, () => field.ref.value, set)
  }

  private def routerPanel(router: Router): HtmlElement = div(cls := "side-tab-card",
    p(text <-- t("evacuationFlowRouter")),
    SideTabControls.fields(
      Val("X") -> numberInput(Val(router.pos.x.round.toInt), 0, answer.now().width, x => replace(router, router.changeX(x))),
      Val("Y") -> numberInput(Val(router.pos.y.round.toInt), 0, answer.now().height, y => replace(router, router.changeY(y))),
      t("evacuationFlowPeople") -> numberInput(Val(router.initCapacity), 0, EvacuationFlowInteraction.maxPeoplePerRouter,
        people => replace(router, router.changeInit(people))),
      t("evacuationFlowExit") -> input(typ := "checkbox", checked := router.isExit, onChange.mapToChecked --> (exit => replace(router, router.setExit(exit))))),
    SideTabControls.tools(button(typ := "button", text <-- t("evacuationFlowDelete"), onClick --> (_ => change(_.deleteNodeAndEdges(router))))))

  private def replace(router: Router, changed: Router): Unit = {
    change(_.replaceNode(router, changed))
    if (currentGraph.nodesList.contains(changed)) chosen.set(Some(Selection.OfRouter(changed)))
  }

  private def connectionPanel(a: Router, b: Router): HtmlElement = {
    val info = graph.map(_.allEdgesBetween(a, b).headOption.map(_.content))
    val length = a.distTo(b)

    def update(changed: ConnectionInfo => ConnectionInfo): Unit =
      currentGraph.allEdgesBetween(a, b).headOption.foreach(edge => change(_.withConnection(a, b, changed(edge.content))))

    div(cls := "side-tab-card",
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowConnection"), Seq(a.distTo(b).round.toString))),
      SideTabControls.fields(
        t("evacuationFlowWidth") -> numberInput(info.map(_.fold(1)(_.maxParallelism)), 1, EvacuationFlowInteraction.maxParallelism,
          width => update(_.changeParallelism(width))),
        t("evacuationFlowDelay") -> numberInput(info.map(_.fold(1)(_.delayInMs)), 1, EvacuationFlowInteraction.maxDelayInMs,
          delay => update(_.changeDelay(delay))),
        t("evacuationFlowSpeed") -> numberInput(info.map(_.fold(1)(connection => connection.pxSpeedPerSecond(length).round.toInt.max(1))),
          1, EvacuationFlowEditing.maxSpeed, speed => update(_.changeSpeed(length, speed)))),
      p(text <-- t("evacuationFlowCapacity").combineWith(info).map((template, connection) =>
        template.filledIn(Seq(connection.fold("–")(c => f"${c.capacityPerSecond}%.2f"))))),
      SideTabControls.tools(button(typ := "button", text <-- t("evacuationFlowDelete"), onClick --> (_ => change(_.deleteEdgesBetween(a, b))))))
  }

  private def drawWithSelection(canvas: EvaCanvas[?], value: (EvacuationFlowScenario, Option[Selection])): Unit = {
    val (scenario, selected) = value
    EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)
    canvas.setStrokeColor(canvas.palette.selection)
    selected.foreach {
      case Selection.OfRouter(router) => canvas.drawCircle(router.pos.x, router.pos.y, 2 * hitDistance, 3)
      case Selection.OfConnection(a, b) => canvas.drawCircle(a.pos.between(b.pos, 0.5).x, a.pos.between(b.pos, 0.5).y, 2 * hitDistance, 3)
    }
  }

  /** The scenario with the selection; a click does what the chosen tool does. */
  def canvas: Element = div(cls := "evacuation-flow-main evacuation-flow-editor",
    EvacuationFlowCanvas(answer.signal.combineWith(selection), _._1, drawWithSelection, Some(click)))

  /** The Edit tab: a card with the tools and one with the selected router or connection. */
  def controls: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationFlowTool"), SideTabControls.tools(role := "group",
      aria.label <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowTool")),
      Tool.values.toSeq.map(option => button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuationFlowTool$option")),
        aria.pressed <-- tool.signal.map(current => (current == option).toString), onClick --> (_ => {
          tool.set(option);
          chosen.set(None)
        }))))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardSelection"), div(child <-- selection.map {
      case Some(Selection.OfRouter(router)) => routerPanel(router)
      case Some(Selection.OfConnection(a, b)) => connectionPanel(a, b)
      case None => p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowNothingSelected")))
    })))

  private def t(key: String): Signal[String] = EvacuationTab.textOf(fullInfo, key)

  /** The Scenario tab, in cards: presets, starting over, the area, the background image and the text form. */
  def scenario: Element = SideTabControls.panel(
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardPresets"), SideTabControls.tools(SideTabControls.stacked, EvacuationFlowInteraction.presets.map((key, preset) =>
      button(typ := "button", text <-- t(key), onClick --> (_ => {
        chosen.set(None);
        changeScenario(_ => preset)
      }))))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationCardRestart"), SideTabControls.tools(
      reset.button(t("evacuationFlowReset"), before = () => chosen.set(None)),
      button(typ := "button", text <-- t("evacuationFlowClear"),
        onClick --> (_ => {
          chosen.set(None);
          change(_ => EvaGraphModel.emptyGraph())
        })))),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationFlowArea"), areaFields),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationFlowBackground"), backgroundControls *),
    SideTabControls.card(fullInfo, EvacuationTab.label("evacuationFlowScenarioText"), textControls *),
    p(role := "status", text <-- problem.signal.flatMapSwitch(_.fold(Val(""))(key => t(key)))))

  /** The size of the scenario's area; a size that would leave routers outside is not taken. */
  private def areaFields: Element = SideTabControls.fields(
    t("evacuationFlowAreaWidth") -> numberInput(answer.signal.map(_.width), EvacuationFlowScenario.minSize,
      EvacuationFlowScenario.maxWidth, width => changeScenario(_.copy(width = width))),
    t("evacuationFlowAreaHeight") -> numberInput(answer.signal.map(_.height), EvacuationFlowScenario.minSize,
      EvacuationFlowScenario.maxHeight, height => changeScenario(_.copy(height = height))))

  private def backgroundControls: Seq[Element] = {
    val background = answer.signal.map(_.background)

    def upload(file: dom.File): Unit = BrowserFiles.dataUrl(file)(using ExecutionContext.global).foreach { dataUrl =>
      if (!changeScenario(scenario => scenario.copy(background = Some(EvacuationFlowBackground(dataUrl,
        scenario.background.fold(EvacuationFlowBackground.defaultAlpha)(_.alpha))))))
        problem.set(Some("evacuationFlowBackgroundTooLarge"))
      else problem.set(None)
    }(using ExecutionContext.global)

    val choice = FileChoice("image/*", multiple = false, files => files.headOption.foreach(upload), hidden = true)
    Seq(
      SideTabControls.tools(choice.input,
        SideTabControls.iconButton(UiIcon.Upload, t("evacuationFlowBackgroundUpload"), onClick --> (_ => choice.open())),
        button(typ := "button", text <-- t("evacuationFlowBackgroundDelete"), disabled <-- background.map(_.isEmpty),
          onClick --> (_ => changeScenario(_.copy(background = None))))),
      SideTabControls.fields(t("evacuationFlowBackgroundAlpha") -> input(typ := "range", minAttr := "0", maxAttr := "255",
        disabled <-- background.map(_.isEmpty),
        value <-- background.map(_.fold(EvacuationFlowBackground.defaultAlpha)(_.alpha).toString),
        onInput.mapToValue --> (text => text.toIntOption.foreach(alpha => changeScenario(scenario =>
          scenario.copy(background = scenario.background.map(_.copy(alpha = alpha))))))))
    )
  }

  /** The original application's scenario manager: Load reads the text box, Store writes the scenario into it. */
  private def textControls: Seq[Element] = Seq(
    textArea(rows := 4, aria.label <-- t("evacuationFlowScenarioText"), value <-- scenarioText.signal, onInput.mapToValue --> scenarioText.writer),
    SideTabControls.tools(
      SideTabControls.iconButton(UiIcon.Upload, t("evacuationFlowLoad"), onClick --> (_ =>
        EvacuationFlowInteraction.readGraph(scenarioText.now()) match {
          case Right(loaded) =>
            chosen.set(None)
            problem.set(Option.when(!changeScenario(_.withGraph(loaded)))("evacuationFlowLoadInvalid"))
          case Left(_) => problem.set(Some("evacuationFlowLoadUnreadable"))
        })),
      SideTabControls.iconButton(UiIcon.Download, t("evacuationFlowStoreJson"),
        onClick --> (_ => scenarioText.set(EvaFlowGraphText.json.serialize(currentGraph)))),
      SideTabControls.iconButton(UiIcon.Download, t("evacuationFlowStoreBase64"),
        onClick --> (_ => scenarioText.set(EvaFlowGraphText.base64.serialize(currentGraph))))))
}

object EvacuationFlowEditing {

  /** How close to a router, in canvas pixels, a click selects it. */
  private val hitDistance = 12.0
  /** The fastest a connection can be walked, in canvas pixels per second. */
  private val maxSpeed = 10000

  enum Tool {
    case Select, AddRouter, Connect
  }

  enum Selection {
    case OfRouter(router: Router)
    case OfConnection(a: Router, b: Router)

    def isIn(graph: EvaGraphModel): Boolean = this match {
      case OfRouter(router) => graph.nodesList.contains(router)
      case OfConnection(a, b) => graph.allEdgesBetween(a, b).nonEmpty
    }
  }

}
