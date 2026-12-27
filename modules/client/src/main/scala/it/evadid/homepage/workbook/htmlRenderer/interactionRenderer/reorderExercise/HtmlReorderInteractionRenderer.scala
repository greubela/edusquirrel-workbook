package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.reorderExercise

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*

import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import it.evadid.homepage.webElements.basic.PointerDrag
import org.scalajs.dom

object HtmlReorderInteractionRenderer extends LineBasedRenderingFactory[ReorderInteraction] {
  override protected def createRendering(fullInfo: FullInfo, reorder: ReorderInteraction): AtomarLineRendering = {
    // Items that a failed check found misplaced are marked until the answer changes.
    val wrong = fullInfo.reporters.reportersFor(reorder).grading.checks.map(_.wrongParts).distinct
    def content(index: Int): Element = div(cls := "reorder-item-content", WorkbookContentView(fullInfo, reorder.items(index), inline = true),
      reorder.hints.lift(index).map(id => span(cls := "reorder-item-hint", text <-- fullInfo.signals.textSignal(id))))
    def itemCss(index: Int): String = if reorder.items(index).codeLanguage.nonEmpty then "reorder-item--code" else ""
    val state = fullInfo.interactions.boundVar(reorder, MAJOR)
    val count = reorder.items.size
    val drag = PointerDrag[Int]()
    val list = Var(Option.empty[dom.Element])

    /** Where the dragged item would go: the position among the other items under the pointer, as the item it would
      * come before (`None` at the end). */
    val target: Signal[Option[Option[Int]]] = drag.dragged.combineWith(drag.pointer, list.signal).map {
      case (Some(item), Some((_, y)), Some(container)) =>
        val others = container.querySelectorAll(".reorder-item").toSeq.filterNot(_.getAttribute("data-item") == item.toString)
        val position = PointerDrag.insertionIndex(others, y)
        Some(others.lift(position).flatMap(_.getAttribute("data-item").toIntOption))
      case _ => None
    }.distinct

    val view = div(cls := "workbook-interaction reorder-interaction",
      drag.documentBindings { (item, event) =>
        list.now().foreach { container =>
          val others = container.querySelectorAll(".reorder-item").toSeq.filterNot(_.getAttribute("data-item") == item.toString)
          val position = PointerDrag.insertionIndex(others, event.clientY)
          val from = state.now().sanitized(count).indexOf(item)
          state.update(_.moved(item, if position >= from then position + 1 else position, count))
        }
      },
      div(cls := "reorder-list",
        onMountUnmountCallback(context => list.set(Some(context.thisNode.ref)), _ => list.set(None)),
        cls("reorder-list--insert-end") <-- target.map(_.contains(None)),
        children <-- state.signal.map(_.sanitized(count)).split(identity) { (index, _, _) =>
          div(
            cls := s"reorder-item ${itemCss(index)}",
            dataAttr("item") := index.toString,
            cls("reorder-item--insert-before") <-- target.map(_.contains(Some(index))),
            cls("answer-part--wrong") <-- wrong.map(_.contains(index)),
            drag.source(index),
            content(index))
        }))
    AtomarLineRendering.basicLine(fullInfo, reorder, view)
  }
}
