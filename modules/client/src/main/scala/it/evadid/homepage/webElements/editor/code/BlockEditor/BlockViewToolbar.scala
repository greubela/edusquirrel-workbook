package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockLook, BlockView, ControlFlowDisplay, SlotDisplay}
import it.evadid.homepage.webElements.HtmlAppElement

/** The drawing options of the block editor: Snap's or Eva's look, and in Eva's look whether every drop slot is shown
  * as a placeholder, or only the destination while dragging, and how control flow is shown.
  */
final class BlockViewToolbar(view: Var[BlockView], look: Var[BlockLook], labels: BlockEditorLabels) extends HtmlAppElement {
  private val eva = look.signal.map(_ == BlockLook.Eva)

  override def getDomElement(): Element = div(
    cls := "block-editor__toolbar",
    label(cls := "block-editor__option",
      span(child.text <-- labels.look),
      select(
        BlockLook.values.toSeq.map(choice => option(value := choice.toString, child.text <-- labels.lookOption(choice))),
        value <-- look.signal.map(_.toString),
        onChange.mapToValue --> (selected => look.set(BlockLook.valueOf(selected))))),
    child.maybe <-- eva.map(Option.when(_)(label(cls := "block-editor__option",
      input(typ := "checkbox", checked <-- view.signal.map(_.slots == SlotDisplay.Always),
        onInput.mapToChecked --> (always => view.update(_.copy(slots = if always then SlotDisplay.Always else SlotDisplay.OnDrop)))),
      span(child.text <-- labels.placeholders)))),
    child.maybe <-- eva.map(Option.when(_)(label(cls := "block-editor__option",
      span(child.text <-- labels.controlFlow),
      select(
        ControlFlowDisplay.values.toSeq.map(display => option(value := display.toString, child.text <-- labels.controlFlowOption(display))),
        value <-- view.signal.map(_.controlFlow.toString),
        onChange.mapToValue --> (selected => view.update(_.copy(controlFlow = ControlFlowDisplay.valueOf(selected))))))))
  )
}
