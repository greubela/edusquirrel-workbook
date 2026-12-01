package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.blocks.BlockRenderingConfig
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.editing.BeBlockLibrary

/** The template library. Templates start a drag in `drag`; Enter or Space on a focused template appends it to
  * the main program instead. Program statements dropped on the library are removed (see [[BlockDragController]]).
  */
final class BlockLibraryPanel(program: Var[BeProgram], library: BeBlockLibrary, labels: BlockEditorLabels,
                              rendering: Signal[BlockRenderingConfig], drag: BlockDragController, logger: Logger) extends HtmlAppElement {

  /** How a dragged statement looks; templates keep their library label. */
  def preview(source: DragSource, config: BlockRenderingConfig): AppElementRendered[Double] = {
    val label = source match {
      case DragSource.Template(statement) => library.templates.find(_.statement == statement).flatMap(_.label)
      case DragSource.Moving(_, _) => None
    }
    BlockDrawing.template(source.statement, label, config)
  }

  private def append(template: BeExpression): Unit = BlockDragging.appended(program.now(), template).foreach(program.set)

  override def getDomElement(): Element = div(
    cls := BlockLibraryPanel.libraryClass,
    h3(cls := "block-editor__heading", child.text <-- labels.library),
    p(cls := "block-editor__hint", child.text <-- labels.libraryHint),
    div(cls := "block-editor__templates", role := "list",
      children <-- rendering.map(config => library.templates.map { template =>
        div(cls := "block-editor__template", role := "listitem", tabIndex := 0,
          aria.label := it.evadid.vm.pipeline.pythoncode.BeToPython.fragment(template.statement, config.language),
          drag.pressTemplate(template.statement),
          onKeyDown.filter(event => event.key == "Enter" || event.key == " ") --> { event =>
            event.preventDefault()
            append(template.statement)
          },
          BlockDrawing.image(logger, BlockDrawing.template(template.statement, template.label, config)))
      }))
  )
}

object BlockLibraryPanel {
  /** The library's CSS class; releasing a dragged statement inside it removes the statement. */
  val libraryClass = "block-editor__library"
}
