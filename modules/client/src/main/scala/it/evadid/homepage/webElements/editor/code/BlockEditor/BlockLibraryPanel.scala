package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockLook, BlockRenderingConfig}
import it.evadid.workbook.interactions.programming.state.snap.SnapPalette
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockCategory
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.editing.tree.{BeBlockLibrary, BeFocus, BeProgramStructure}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.ProgrammingStateConverter

/** The template library and the variable blocks, in Snap's look by Snap's categories ([[SnapPalette]]). Entries
  * start a drag in `drag`; Enter or Space on a focused entry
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

  /** In Snap's look, the category whose blocks are offered; the first one when none (or an absent one) is chosen. */
  private val chosen = Var(Option.empty[BlockCategory])

  /** Every entry with the Snap category it is offered in. */
  private def offered(config: BlockRenderingConfig, caption: VariableBlock => String): Seq[(BlockCategory, Element)] =
    library.templates.map(template => SnapPalette.offeredIn(template.statement) -> entry(DragSource.Template(template.statement),
      ProgrammingStateConverter.fragment(template.statement, Python, config.language),
      BlockDrawing.template(template.statement, config),
      Observer(at => BlockDragging.appended(program.now(), template.statement, at).foreach(program.set)))) ++
    VariableBlock.values.toSeq.map(kind => BlockCategory.Variables -> entry(DragSource.Declaring(kind, standIn), caption(kind),
      BlockDrawing.labelled(caption(kind), config),
      Observer(at => BlockDragging.end(program.now(), at).foreach(slot => declare.onNext((kind, Placement.At(slot), Point(0.0, 0.0)))))))

  /** Snap's palette: a button per category with blocks, and the chosen category's blocks. */
  private def categorized(entries: Seq[(BlockCategory, Element)], choice: Option[BlockCategory]): (Option[Element], Seq[Element]) = {
    val groups = SnapPalette.grouped(entries, entry => Some(entry._1))
    val shown = choice.filter(category => groups.exists(_._1 == category)).orElse(groups.headOption.map(_._1))
    val buttons = div(cls := "block-editor__categories", role := "group", aria.label <-- labels.categories,
      groups.map((category, _) => button(typ := "button", cls := "block-editor__category",
        styleAttr := s"--block-category-color: ${SnapPalette.color(category).toHex()}",
        aria.pressed := shown.contains(category).toString, child.text <-- labels.category(category),
        onClick --> (_ => chosen.set(Some(category))))))
    Some(buttons) -> groups.find((category, _) => shown.contains(category)).toList.flatMap(_._2.map(_._2))
  }

  private val palette: Signal[(Option[Element], Seq[Element])] = rendering.combineWith(captions, chosen.signal).map { (config, caption, choice) =>
    val entries = offered(config, caption)
    if config.look == BlockLook.Snap then categorized(entries, choice) else None -> entries.map(_._2)
  }

  override def getDomElement(): Element = div(
    cls := libraryClass,
    h3(cls := "block-editor__heading", child.text <-- labels.library),
    p(cls := "block-editor__hint", child.text <-- labels.libraryHint),
    child.maybe <-- palette.map(_._1),
    div(cls := "block-editor__templates", role := "list", children <-- palette.map(_._2))
  )
}

object BlockLibraryPanel {
  /** What variable blocks are while dragged: an assignment, accepted wherever statements are. */
  private val standIn = BeProgramStructure.assignment(BeDefineVariable(BeEntityName.fromCodeString("variable"), BeDataType.Int))

  /** The library's CSS class; releasing a dragged statement inside it removes the statement. */
  val libraryClass = "block-editor__library"
}
