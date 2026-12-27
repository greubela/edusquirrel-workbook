package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.reorderExercise

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*

import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.reorderExercise.{ReorderInteraction, ReorderItems}
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import org.scalajs.dom

object HtmlReorderInteractionRenderer extends LineBasedRenderingFactory[ReorderInteraction] {
  override protected def createRendering(fullInfo: FullInfo, reorder: ReorderInteraction): AtomarLineRendering = {
    // Items that a failed check found misplaced are marked until the answer changes.
    val wrong = fullInfo.reporters.reportersFor(reorder).grading.checks.map(_.wrongParts).distinct
    val (content, itemCss): (Int => Element, String) = reorder.items match {
      case ReorderItems.CodeLines(lines, _) =>
        (index => div(cls := "reorder-item-content", pre(code(lines(index))),
          reorder.hints.lift(index).map(id => span(cls := "reorder-item-hint", text <-- fullInfo.signals.textSignal(id)))),
          "reorder-item--code")
      case ReorderItems.Texts(ids) => (index => span(text <-- fullInfo.signals.textSignal(ids(index))), "")
    }
    val state = fullInfo.interactions.boundVar(reorder, MAJOR)
    val count = reorder.items.size
    val dragging = Var(Option.empty[Int])
    val hover = Var(Option.empty[Int])

    def dropIndex(container: dom.html.Div, mouseY: Double): Int = {
      val items = container.querySelectorAll(".reorder-item")
      (0 until items.length).find { index =>
        val rect = items.item(index).asInstanceOf[dom.html.Div].getBoundingClientRect()
        mouseY < rect.top + rect.height / 2
      }.getOrElse(items.length)
    }

    val view = div(cls := "workbook-interaction reorder-interaction",
      div(cls := "reorder-list",
        onDragOver.preventDefault --> { event =>
          hover.set(Some(dropIndex(event.currentTarget.asInstanceOf[dom.html.Div], event.clientY)))
        },
        onDrop.preventDefault --> { event =>
          dragging.now().foreach { index =>
            val target = dropIndex(event.currentTarget.asInstanceOf[dom.html.Div], event.clientY)
            state.update(_.moved(index, target, count))
          }
          dragging.set(None)
          hover.set(None)
        },
        // Items keep their DOM nodes while the order or drop position changes: the browser delivers the drop to the
        // node under the pointer at the last dragover, so re-creating nodes on each dragover would lose the drop.
        children <-- state.signal.combineWith(hover.signal.distinct).map { (answer, target) =>
          val items: Seq[Option[Int]] = answer.sanitized(count).map(Some(_))
          target.fold(items)(index => items.take(index) ++ Seq(None) ++ items.drop(index))
        }.split(identity) { (entry, _, _) =>
          entry.fold(div(cls := "drop-placeholder")) { index =>
            div(
              cls := s"reorder-item $itemCss",
              cls("reorder-item--dragging") <-- dragging.signal.map(_.contains(index)),
              cls("answer-part--wrong") <-- wrong.map(_.contains(index)),
              draggable := true,
              onDragStart --> (_ => dragging.set(Some(index))),
              onDragEnd --> (_ => {
                dragging.set(None);
                hover.set(None)
              }),
              content(index))
          }
        }))
    AtomarLineRendering.basicLine(fullInfo, reorder, view)
  }
}
