package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockView, ControlFlowDisplay, SlotDisplay}
import it.evadid.homepage.webElements.HtmlAppElement

/** The drawing options of the block editor: whether every drop slot is shown as a placeholder, or only the
  * destination while dragging, and how control flow is shown.
  */
final class BlockViewToolbar(view: Var[BlockView], labels: BlockEditorLabels) extends HtmlAppElement {
  override def getDomElement(): Element = div(
    cls := "block-editor__toolbar",
    label(cls := "block-editor__option",
      input(typ := "checkbox", checked <-- view.signal.map(_.slots == SlotDisplay.Always),
        onInput.mapToChecked --> (always => view.update(_.copy(slots = if always then SlotDisplay.Always else SlotDisplay.OnDrop)))),
      span(child.text <-- labels.placeholders)),
    label(cls := "block-editor__option",
      span(child.text <-- labels.controlFlow),
      select(
        ControlFlowDisplay.values.toSeq.map(display => option(value := display.toString, child.text <-- labels.controlFlowOption(display))),
        value <-- view.signal.map(_.controlFlow.toString),
        onChange.mapToValue --> (selected => view.update(_.copy(controlFlow = ControlFlowDisplay.valueOf(selected))))))
  )
}
