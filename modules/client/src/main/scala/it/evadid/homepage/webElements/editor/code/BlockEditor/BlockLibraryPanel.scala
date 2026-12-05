package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.blocks.BlockRenderingConfig
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.editing.tree.{BeBlockLibrary, BeFocus, BeProgramStructure}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** The template library and the variable blocks. Entries start a drag in `drag`; Enter or Space on a focused entry
  * appends it to the focused body instead (a variable block through its dialog, `declare`). Program statements
  * dropped on the library are removed (see [[BlockDragController]]).
  */
final class BlockLibraryPanel(program: Var[BeProgram], library: BeBlockLibrary, labels: BlockEditorLabels,
                              rendering: Signal[BlockRenderingConfig], focus: Signal[BeFocus], drag: BlockDragController,
                              declare: Observer[(VariableBlock, Placement, Point[Double])], logger: Logger) extends HtmlAppElement {
  import BlockLibraryPanel.*

  /** The variable blocks' captions. */
  val captions: Signal[VariableBlock => String] = labels.newVariable.combineWith(labels.setVariable)
    .map((created, set) => { case VariableBlock.New => created; case VariableBlock.Set => set })

  /** How a dragged statement looks: as in the library, the block that is inserted. */
  def preview(source: DragSource, config: BlockRenderingConfig, caption: VariableBlock => String): AppElementRendered[Double] = source match {
    case DragSource.Declaring(kind, _) => BlockDrawing.labelled(caption(kind), config)
    case other => BlockDrawing.template(other.statement, config)
  }

  private def entry(source: DragSource, name: String, drawing: AppElementRendered[Double], keyboard: Observer[BeFocus]): Element =
    div(cls := "block-editor__template", role := "listitem", tabIndex := 0, aria.label := name,
      drag.pressTemplate(source),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ").preventDefault.compose(_.sample(focus)) --> keyboard,
      BlockDrawing.image(logger, drawing))

  override def getDomElement(): Element = div(
    cls := libraryClass,
    h3(cls := "block-editor__heading", child.text <-- labels.library),
    p(cls := "block-editor__hint", child.text <-- labels.libraryHint),
    div(cls := "block-editor__templates", role := "list",
      children <-- rendering.combineWith(captions).map { (config, caption) =>
        library.templates.map(template => entry(DragSource.Template(template.statement),
          it.evadid.vm.conversion.ProgrammingStateConverter.fragment(template.statement, it.evadid.core.datastructures.language.AppLanguage.Python, config.language),
          BlockDrawing.template(template.statement, config),
          Observer(at => BlockDragging.appended(program.now(), template.statement, at).foreach(program.set)))) ++
        VariableBlock.values.toSeq.map(kind => entry(DragSource.Declaring(kind, standIn), caption(kind),
          BlockDrawing.labelled(caption(kind), config),
          Observer(at => BlockDragging.end(program.now(), at).foreach(slot => declare.onNext((kind, Placement.At(slot), Point(0.0, 0.0)))))))
      })
  )
}

object BlockLibraryPanel {
  /** What variable blocks are while dragged: an assignment, accepted wherever statements are. */
  private val standIn = BeProgramStructure.assignment(BeDefineVariable(BeEntityName.fromCodeString("variable"), BeDataType.Int))

  /** The library's CSS class; releasing a dragged statement inside it removes the statement. */
  val libraryClass = "block-editor__library"
}
