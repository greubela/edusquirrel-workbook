package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.evacuation.EvacuationFlowInteraction

/** evacuationFlow's scenario editor on the answer: a tool decides what a click on the drawing area does, and the side panel edits or
  * deletes the selected router or connection. Each change is a valid scenario ([[EvacuationFlowInteraction.isValid]]). */
case class EvacuationFlowEditor(fullInfo: FullInfo, answer: Var[EvaGraphModel], initial: EvaGraphModel, locked: Signal[Boolean])
    extends HtmlAppElement {

  import EvacuationFlowEditor.*

  private val tool = Var(Tool.AddRouter)
  private val chosen = Var(Option.empty[Selection])
  /** The chosen router or connection while the scenario still holds it. */
  private val selection: Signal[Option[Selection]] = answer.signal.combineWith(chosen.signal).map((graph, current) => current.filter(_.isIn(graph))).distinct
  private val isLocked = Var(false)

  private def textFor(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(s"digitalWorkbooks/$key"))

  private def change(update: EvaGraphModel => EvaGraphModel): Unit = if (!isLocked.now()) {
    val changed = update(answer.now())
    if (EvacuationFlowInteraction.isValid(changed)) answer.set(changed)
  }

  private def chosenRouter: Option[Router] = chosen.now().collect { case Selection.OfRouter(router) if answer.now().nodesList.contains(router) => router }

  private def click(pos: Point[Double]): Unit = if (!isLocked.now()) {
    val graph = answer.now()
    val hit = graph.closestRouter(pos).filter(_._2 <= hitDistance).map(_._1)
    tool.now() match {
      case Tool.Select => chosen.set(hit.map(Selection.OfRouter(_))
        .orElse(graph.connectionNear(pos, hitDistance / 2).map(edge => Selection.OfConnection(edge.start, edge.dest))))
      case Tool.AddRouter =>
        val router = hit.getOrElse(Router(Point(Math.round(pos.x).toDouble, Math.round(pos.y).toDouble)))
        change(_.addNode(router))
        chosen.set(Option.when(answer.now().nodesList.contains(router))(Selection.OfRouter(router)))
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
    p(text <-- textFor("evacuationFlowRouter").map(_.replace("{x}", router.pos.x.round.toString).replace("{y}", router.pos.y.round.toString))),
    label(span(text <-- textFor("evacuationFlowPeople")), numberInput(Val(router.initCapacity), 0, EvacuationFlowInteraction.maxPeoplePerRouter,
      people => replace(router, router.changeInit(people)))),
    label(cls := "evacuation-flow-checkbox", input(typ := "checkbox", disabled <-- locked, checked := router.isExit,
      onChange.mapToChecked --> (exit => replace(router, router.setExit(exit)))), span(text <-- textFor("evacuationFlowExit"))),
    button(typ := "button", disabled <-- locked, text <-- textFor("evacuationFlowDelete"), onClick --> (_ => change(_.deleteNodeAndEdges(router)))))

  private def replace(router: Router, changed: Router): Unit = {
    change(_.replaceNode(router, changed))
    if (answer.now().nodesList.contains(changed)) chosen.set(Some(Selection.OfRouter(changed)))
  }

  private def connectionPanel(a: Router, b: Router): HtmlElement = {
    val info = answer.signal.map(_.allEdgesBetween(a, b).headOption.map(_.content))
    def update(changed: ConnectionInfo => ConnectionInfo): Unit =
      answer.now().allEdgesBetween(a, b).headOption.foreach(edge => change(_.withConnection(a, b, changed(edge.content))))
    div(cls := "evacuation-flow-selection",
      p(text <-- textFor("evacuationFlowConnection").map(_.replace("{length}", a.distTo(b).round.toString))),
      label(span(text <-- textFor("evacuationFlowWidth")), numberInput(info.map(_.fold(1)(_.maxParallelism)), 1, EvacuationFlowInteraction.maxParallelism,
        width => update(_.changeParallelism(width)))),
      label(span(text <-- textFor("evacuationFlowDelay")), numberInput(info.map(_.fold(1)(_.delayInMs)), 1, EvacuationFlowInteraction.maxDelayInMs,
        delay => update(_.changeDelay(delay)))),
      button(typ := "button", disabled <-- locked, text <-- textFor("evacuationFlowDelete"), onClick --> (_ => change(_.deleteEdgesBetween(a, b)))))
  }

  private def drawWithSelection(canvas: EvaCanvas[?], value: (EvaGraphModel, Option[Selection])): Unit = {
    val (graph, selected) = value
    EvacuationFlowCanvas.drawGraph(canvas, graph)
    canvas.setStrokeColor(RGBColor(255, 140, 0))
    selected.foreach {
      case Selection.OfRouter(router) => canvas.drawCircle(router.pos.x, router.pos.y, 2 * hitDistance, 3)
      case Selection.OfConnection(a, b) => canvas.drawCircle(a.pos.between(b.pos, 0.5).x, a.pos.between(b.pos, 0.5).y, 2 * hitDistance, 3)
    }
  }

  override def getDomElement(): Element = div(cls := "evacuation-editor evacuation-flow-editor",
    onMountCallback(ctx => locked.foreach(isLocked.set)(using ctx.owner)),
    h2(text <-- textFor("evacuationFlowEditorTitle")), p(text <-- textFor("evacuationFlowEditorHelp")),
    div(cls := "evacuation-tools", role := "group", aria.label <-- textFor("evacuationFlowTool"),
      Tool.values.toSeq.map(option => button(typ := "button", disabled <-- locked, text <-- textFor(s"evacuationFlowTool$option"),
        aria.pressed <-- tool.signal.map(current => (current == option).toString), onClick --> (_ => { tool.set(option); chosen.set(None) })))),
    div(cls := "evacuation-flow-workspace",
      div(cls := "evacuation-flow-main", cls("evacuation-flow-main--locked") <-- locked,
        EvacuationFlowCanvas(answer.signal.combineWith(selection), drawWithSelection, Some(click))),
      div(cls := "evacuation-flow-side",
        child <-- selection.map {
          case Some(Selection.OfRouter(router)) => routerPanel(router)
          case Some(Selection.OfConnection(a, b)) => connectionPanel(a, b)
          case None => p(text <-- textFor("evacuationFlowNothingSelected"))
        },
        p(text <-- textFor("evacuationFlowPresets")),
        div(cls := "evacuation-tools", EvacuationFlowInteraction.presets.map((key, graph) =>
          button(typ := "button", disabled <-- locked, text <-- textFor(key), onClick --> (_ => { chosen.set(None); change(_ => graph) })))),
        div(cls := "evacuation-tools",
          button(typ := "button", disabled <-- locked, text <-- textFor("evacuationFlowReset"), onClick --> (_ => { chosen.set(None); change(_ => initial) })),
          button(typ := "button", disabled <-- locked, text <-- textFor("evacuationFlowClear"),
            onClick --> (_ => { chosen.set(None); change(_ => EvaGraphModel.emptyGraph()) }))))))

  override def dismissOnOutsideClick: Boolean = false
}

object EvacuationFlowEditor {

  /** How close to a router, in canvas pixels, a click selects it. */
  private val hitDistance = 12.0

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
