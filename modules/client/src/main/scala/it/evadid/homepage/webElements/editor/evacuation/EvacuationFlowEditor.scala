package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.evacuation.core.io.instances.eva.evacuationFlow.{EvaFlowGraphBase64Converter, EvaGraphFlowJsonConverter}
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowBackground, EvacuationFlowInteraction, EvacuationFlowScenario}
import org.scalajs.dom

/** The flow scenario editor on the answer, with the original application's scenario editor and manager: a tool decides
  * what a click on the drawing area does, the side panel edits or deletes the selected router or connection, and below
  * it the scenario's area, background image and text form (Load/Store as JSON or Base64) are edited. Each change is a
  * valid scenario ([[EvacuationFlowInteraction.isValid]]).
  */
case class EvacuationFlowEditor(fullInfo: FullInfo, answer: Var[EvacuationFlowScenario], initial: EvacuationFlowScenario, locked: Signal[Boolean])
  extends HtmlAppElement {

  import EvacuationFlowEditor.*

  private val tool = Var(Tool.AddRouter)
  private val chosen = Var(Option.empty[Selection])
  /** The chosen router or connection while the scenario still holds it. */
  private val selection: Signal[Option[Selection]] = answer.signal.combineWith(chosen.signal).map((scenario, current) => current.filter(_.isIn(scenario.graph))).distinct
  private val isLocked = Var(false)
  /** The scenario text box: what Load reads and Store writes. */
  private val scenarioText = Var("")
  /** Why the last Load or background image was not taken. */
  private val problem = Var(Option.empty[String])
  private val graph: Signal[EvaGraphModel] = answer.signal.map(_.graph)


  /** Applies `update` if it gives a valid scenario; whether it did. */
  private def changeScenario(update: EvacuationFlowScenario => EvacuationFlowScenario): Boolean = !isLocked.now() && {
    val changed = update(answer.now())
    EvacuationFlowInteraction.isValid(changed) && {
      answer.set(changed);
      true
    }
  }

  private def change(update: EvaGraphModel => EvaGraphModel): Unit = changeScenario(scenario => scenario.withGraph(update(scenario.graph)))

  private def currentGraph: EvaGraphModel = answer.now().graph

  private def chosenRouter: Option[Router] = chosen.now().collect { case Selection.OfRouter(router) if currentGraph.nodesList.contains(router) => router }

  private def click(pos: Point[Double]): Unit = if (!isLocked.now()) {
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

  private def numberInput(current: Signal[Int], min: Int, max: Int, update: Int => Unit): Input =
    input(typ := "number", minAttr := min.toString, maxAttr := max.toString, disabled <-- locked,
      value <-- current.map(_.toString), onChange.mapToValue --> (text => text.trim.toIntOption.map(_.max(min).min(max)).foreach(update)))

  private def routerPanel(router: Router): HtmlElement = div(cls := "evacuation-flow-selection",
    p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowRouter"))),
    label(span("X"), numberInput(Val(router.pos.x.round.toInt), 0, answer.now().width, x => replace(router, router.changeX(x)))),
    label(span("Y"), numberInput(Val(router.pos.y.round.toInt), 0, answer.now().height, y => replace(router, router.changeY(y)))),
    label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowPeople"))), numberInput(Val(router.initCapacity), 0, EvacuationFlowInteraction.maxPeoplePerRouter,
      people => replace(router, router.changeInit(people)))),
    label(cls := "evacuation-flow-checkbox", input(typ := "checkbox", disabled <-- locked, checked := router.isExit,
      onChange.mapToChecked --> (exit => replace(router, router.setExit(exit)))), span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowExit")))),
    button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowDelete")), onClick --> (_ => change(_.deleteNodeAndEdges(router)))))

  private def replace(router: Router, changed: Router): Unit = {
    change(_.replaceNode(router, changed))
    if (currentGraph.nodesList.contains(changed)) chosen.set(Some(Selection.OfRouter(changed)))
  }

  private def connectionPanel(a: Router, b: Router): HtmlElement = {
    val info = graph.map(_.allEdgesBetween(a, b).headOption.map(_.content))
    val length = a.distTo(b)

    def update(changed: ConnectionInfo => ConnectionInfo): Unit =
      currentGraph.allEdgesBetween(a, b).headOption.foreach(edge => change(_.withConnection(a, b, changed(edge.content))))

    div(cls := "evacuation-flow-selection",
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowConnection"), Seq(a.distTo(b).round.toString))),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowWidth"))), numberInput(info.map(_.fold(1)(_.maxParallelism)), 1, EvacuationFlowInteraction.maxParallelism,
        width => update(_.changeParallelism(width)))),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowDelay"))), numberInput(info.map(_.fold(1)(_.delayInMs)), 1, EvacuationFlowInteraction.maxDelayInMs,
        delay => update(_.changeDelay(delay)))),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowSpeed"))), numberInput(info.map(_.fold(1)(connection => connection.pxSpeedPerSecond(length).round.toInt.max(1))),
        1, EvacuationFlowEditor.maxSpeed, speed => update(_.changeSpeed(length, speed)))),
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowCapacity")).combineWith(info).map((template, connection) =>
        template.filledIn(Seq(connection.fold("–")(c => f"${c.capacityPerSecond}%.2f"))))),
      button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowDelete")), onClick --> (_ => change(_.deleteEdgesBetween(a, b)))))
  }

  private def drawWithSelection(canvas: EvaCanvas[?], value: (EvacuationFlowScenario, Option[Selection])): Unit = {
    val (scenario, selected) = value
    EvacuationFlowCanvas.drawGraph(canvas, scenario.graph)
    canvas.setStrokeColor(RGBColor(255, 140, 0))
    selected.foreach {
      case Selection.OfRouter(router) => canvas.drawCircle(router.pos.x, router.pos.y, 2 * hitDistance, 3)
      case Selection.OfConnection(a, b) => canvas.drawCircle(a.pos.between(b.pos, 0.5).x, a.pos.between(b.pos, 0.5).y, 2 * hitDistance, 3)
    }
  }

  override def getDomElement(): Element = div(cls := "evacuation-editor evacuation-flow-editor",
    onMountCallback(ctx => locked.foreach(isLocked.set)(using ctx.owner)),
    h2(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowEditorTitle"))), p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowEditorHelp"))),
    div(cls := "evacuation-tools", role := "group", aria.label <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowTool")),
      Tool.values.toSeq.map(option => button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks(s"evacuationFlowTool$option")),
        aria.pressed <-- tool.signal.map(current => (current == option).toString), onClick --> (_ => {
          tool.set(option);
          chosen.set(None)
        })))),
    div(cls := "evacuation-flow-workspace",
      div(cls := "evacuation-flow-main", cls("evacuation-flow-main--locked") <-- locked,
        EvacuationFlowCanvas(answer.signal.combineWith(selection), _._1, drawWithSelection, Some(click))),
      div(cls := "evacuation-flow-side",
        child <-- selection.map {
          case Some(Selection.OfRouter(router)) => routerPanel(router)
          case Some(Selection.OfConnection(a, b)) => connectionPanel(a, b)
          case None => p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowNothingSelected")))
        },
        p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowPresets"))),
        div(cls := "evacuation-tools", EvacuationFlowInteraction.presets.map((key, preset) =>
          button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks(key)), onClick --> (_ => {
            chosen.set(None);
            changeScenario(_ => preset)
          })))),
        div(cls := "evacuation-tools",
          button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowReset")), onClick --> (_ => {
            chosen.set(None);
            changeScenario(_ => initial)
          })),
          button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowClear")),
            onClick --> (_ => {
              chosen.set(None);
              change(_ => EvaGraphModel.emptyGraph())
            }))),
        areaPanel, backgroundPanel, textPanel)))

  /** The size of the scenario's area; a size that would leave routers outside is not taken. */
  private def areaPanel: HtmlElement = div(cls := "evacuation-flow-selection",
    p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowArea"))),
    label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowAreaWidth"))), numberInput(answer.signal.map(_.width), EvacuationFlowScenario.minSize,
      EvacuationFlowScenario.maxWidth, width => changeScenario(_.copy(width = width)))),
    label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowAreaHeight"))), numberInput(answer.signal.map(_.height), EvacuationFlowScenario.minSize,
      EvacuationFlowScenario.maxHeight, height => changeScenario(_.copy(height = height)))))

  private def backgroundPanel: HtmlElement = {
    val background = answer.signal.map(_.background)

    def upload(file: dom.File): Unit = {
      val reader = new dom.FileReader()
      reader.onload = _ => {
        val dataUrl = reader.result.toString
        if (!changeScenario(scenario => scenario.copy(background = Some(EvacuationFlowBackground(dataUrl,
          scenario.background.fold(EvacuationFlowBackground.defaultAlpha)(_.alpha))))))
          problem.set(Some("evacuationFlowBackgroundTooLarge"))
        else problem.set(None)
      }
      reader.readAsDataURL(file)
    }

    div(cls := "evacuation-flow-selection",
      p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowBackground"))),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowBackgroundUpload"))), input(typ := "file", accept := "image/*", disabled <-- locked,
        inContext(field => onChange --> (_ => {
          Option(field.ref.files).flatMap(files => Option(files.item(0))).foreach(upload);
          field.ref.value = ""
        })))),
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowBackgroundAlpha"))), input(typ := "range", minAttr := "0", maxAttr := "255",
        disabled <-- locked.combineWith(background).map((isLocked, image) => isLocked || image.isEmpty),
        value <-- background.map(_.fold(EvacuationFlowBackground.defaultAlpha)(_.alpha).toString),
        onInput.mapToValue --> (text => text.toIntOption.foreach(alpha => changeScenario(scenario =>
          scenario.copy(background = scenario.background.map(_.copy(alpha = alpha)))))))),
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowBackgroundDelete")),
        disabled <-- locked.combineWith(background).map((isLocked, image) => isLocked || image.isEmpty),
        onClick --> (_ => changeScenario(_.copy(background = None)))))
  }

  /** The original application's scenario manager: Load reads the text box, Store writes the scenario into it. */
  private def textPanel: HtmlElement = div(cls := "evacuation-flow-selection",
    label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowScenarioText"))), textArea(rows := 4, value <-- scenarioText.signal,
      onInput.mapToValue --> scenarioText.writer)),
    div(cls := "evacuation-tools",
      button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowLoad")), onClick --> (_ =>
        EvacuationFlowInteraction.readGraph(scenarioText.now()) match {
          case Right(loaded) =>
            chosen.set(None)
            problem.set(Option.when(!changeScenario(_.withGraph(loaded)))("evacuationFlowLoadInvalid"))
          case Left(_) => problem.set(Some("evacuationFlowLoadUnreadable"))
        })),
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowStoreJson")),
        onClick --> (_ => scenarioText.set(EvaGraphFlowJsonConverter.encode(currentGraph)))),
      button(typ := "button", text <-- fullInfo.signals.textSignal(DigitalWorkbooks("evacuationFlowStoreBase64")),
        onClick --> (_ => scenarioText.set(EvaFlowGraphBase64Converter.encode(currentGraph))))),
    p(role := "status", text <-- problem.signal.flatMapSwitch(_.fold(Val(""))((key => fullInfo.signals.textSignal(DigitalWorkbooks(key)))))))

  override def dismissOnOutsideClick: Boolean = false
}

object EvacuationFlowEditor {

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
