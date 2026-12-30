package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.flowChain

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{PointerDrag, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.flowChain.{FlowChainAnswer, FlowChainInteraction, FlowChainPart, StationPosition}
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

/** A chain of boxes joined by arrows that wraps like text: the task's fixed boxes, and in each gap its stations (a text
  * field each, with a remove button) followed by a button adding one. A station is dragged by its frame to any place
  * in any gap.
  */
case object FlowChainRenderer extends LineBasedRenderingFactory[FlowChainInteraction] {

  override protected def createRendering(fullInfo: FullInfo, e: FlowChainInteraction): AtomarLineRendering = {
    val state = fullInfo.interactions.boundVar(e, UpdateImportance.MAJOR)
    val drag = PointerDrag[StationPosition]()

    // An edit the chain refuses leaves the answer as it was.
    def edit(change: FlowChainAnswer => Either[?, FlowChainAnswer]): Unit = state.update(current => change(current).getOrElse(current))
    def label(key: String, values: Seq[String] = Nil): Signal[String] = fullInfo.signals.textSignal(DigitalWorkbooks(key), values)

    /** Where the station dragged from `from` would land at the client point: the gap under it and the insertion
      * point among that gap's other stations, as `move` takes it. */
    def landing(from: StationPosition, x: Double, y: Double): Option[StationPosition] =
      PointerDrag.under(x, y, ".flow-chain__gap").flatMap(gapElement => gapElement.getAttribute("data-gap").toIntOption.map { gap =>
        val others = gapElement.querySelectorAll(".flow-chain__station").toSeq
          .filterNot(station => gap == from.gap && station.getAttribute("data-index").toIntOption.contains(from.index))
        StationPosition(gap, PointerDrag.insertionIndexInRows(others, x, y))
      })

    /** The box the insertion mark stands before while dragging: the station at that place counted with the dragged one,
      * or the add button (the gap's size). */
    val markedBox: Signal[Option[StationPosition]] = drag.dragged.combineWith(drag.pointer).map {
      case (Some(from), Some((x, y))) => landing(from, x, y).map(to =>
        if to.gap == from.gap && to.index >= from.index then to.copy(index = to.index + 1) else to)
      case _ => None
    }.distinct
    def marked(box: StationPosition): Mod[HtmlElement] = cls("flow-chain__box--insert-before") <-- markedBox.map(_.contains(box))

    /** A box with the arrow leading to it; the chain's first box has none. */
    def link(box: HtmlElement, first: Signal[Boolean]): HtmlElement =
      div(cls := "flow-chain__link", child.maybe <-- first.map(Option.unless(_)(span(cls := "flow-chain__arrow", aria.hidden := true))), box)

    def station(at: StationPosition, text: Signal[String]): HtmlElement =
      div(cls := "flow-chain__box flow-chain__station", dataAttr("index") := at.index.toString, marked(at), drag.source(at),
        input(typ := "text", L.placeholder := "?", aria.label <-- label("flowChainStation", Seq((at.index + 1).toString)),
          controlled(value <-- text, onInput.mapToValue --> (written => edit(e.rename(_, at, written))))),
        button(typ := "button", cls := "flow-chain__remove", aria.label <-- label("flowChainRemove"), UiIcon.Close.element,
          onClick --> (_ => edit(e.remove(_, at)))))

    def gap(gap: Int, first: Boolean): HtmlElement = {
      val stations = state.signal.map(_.gaps.lift(gap).fold(Seq.empty[String])(_.stations))
      val count = stations.map(_.size).distinct
      div(cls := "flow-chain__gap", dataAttr("gap") := gap.toString,
        children <-- stations.map(_.zipWithIndex).split(_._2) { (index, _, entry) =>
          link(station(StationPosition(gap, index), entry.map(_._1)), Val(first && index == 0))
        },
        link(button(typ := "button", cls := "flow-chain__box flow-chain__add",
          cls("flow-chain__box--insert-before") <-- count.combineWith(markedBox).map((size, box) => box.contains(StationPosition(gap, size))),
          text <-- label("flowChainAdd"),
          onClick --> (_ => edit(e.append(_, gap)))),
          count.map(size => first && size == 0)))
    }

    val view = div(cls := "workbook-interaction flow-chain",
      drag.documentBindings((from, event) => landing(from, event.clientX, event.clientY).foreach(to => edit(e.move(_, from, to)))),
      e.partsWithGap.zipWithIndex.map {
        case ((FlowChainPart.Fixed(content), _), position) =>
          link(div(cls := "flow-chain__box flow-chain__fixed", WorkbookContentView(fullInfo, content, inline = true)), Val(position == 0))
        case ((_, Some(index)), position) => gap(index, position == 0)
        case ((FlowChainPart.Gap, None), _) => emptyNode // never: every gap has its number
      })
    AtomarLineRendering.basicLine(fullInfo, e, view)
  }
}
