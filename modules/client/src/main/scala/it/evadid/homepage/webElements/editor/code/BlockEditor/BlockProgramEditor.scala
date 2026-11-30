package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockElements, BlockRenderingConfig, BlockView}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.BeBlockLibrary
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Drag-and-drop block editor bound directly to a program; every edit replaces the program in `program`.
  *
  * It composes the parts with one concern each: [[BlockViewToolbar]] (drawing options), [[BlockLibraryPanel]]
  * (templates), [[BlockDragController]] (pointer presses, drags and drops, decided by [[BlockDragging]]),
  * [[BlockValueEditor]] (the value popup) and [[BlockWorkspace]] (coordinates of the drawing).
  */
final class BlockProgramEditor(program: Var[BeProgram], library: BeBlockLibrary, labels: BlockEditorLabels,
                               language: Signal[HumanLanguage] = Val(English), initialView: BlockView = BlockView())
  extends HtmlAppElement {

  private val logger = Logger.withNameAndPrefixes(Some("BlockProgramEditor"))
  private val view = Var(initialView)
  private val workspace = BlockWorkspace()

  private val rendering = language.distinct.map(human => BlockRenderingConfig(language = human))
  private val layout: Signal[AppElementRendered[Double]] = program.signal.combineWith(view.signal, rendering)
    .map((current, display, config) => BlockDrawing.program(current, display, config))
  private val roles = layout.map(BlockElements.roles)

  private val values = BlockValueEditor(program, labels, workspace)
  private val drag = BlockDragController(program, roles, workspace, values.open)
  private val libraryPanel = BlockLibraryPanel(program, library, labels, rendering, drag, logger)

  /** The idle layout, or the slots recoloured while dragging; the layout itself does not depend on the colours. */
  private val drawing = layout.combineWith(program.signal, view.signal, rendering, drag.highlight).map { (idle, current, display, config, colours) =>
    if !colours.dragging then idle else BlockDrawing.program(current, display, config, colours)
  }

  /** The dragged statement following the pointer. */
  private def ghost: Modifier[HtmlElement] = child.maybe <-- drag.dragged.combineWith(rendering).map { (source, config) =>
    source.map(dragging => div(
      cls := "block-editor__ghost", aria.hidden := true,
      styleAttr <-- drag.pointer.map(_.fold("display: none")(pointer => s"left: ${pointer.x + 8}px; top: ${pointer.y + 8}px")),
      BlockDrawing.image(logger, libraryPanel.preview(dragging, config))))
  }

  private def programPanel: Element = div(
    cls := "block-editor__program",
    h3(cls := "block-editor__heading", child.text <-- labels.program),
    div(
      cls := "block-editor__workspace",
      cls("is-dragging") <-- drag.dragged.map(_.nonEmpty),
      workspace.bind,
      drag.pressProgram,
      child <-- drawing.map(BlockDrawing.programImage(logger, _)),
      values.popup
    )
  )

  override def getDomElement(): Element = div(
    cls := "block-editor",
    drag.documentBindings,
    BlockViewToolbar(view, labels).getDomElement(),
    div(cls := "block-editor__panels", libraryPanel.getDomElement(), programPanel),
    ghost
  )
}

object BlockProgramEditor {
  /** The Eva tab editing the expression representation; other representations are converted by Eva first. */
  def forEvaTab(library: BeBlockLibrary = BeBlockLibrary.turtle): EvaEditorTab = new EvaEditorTab {
    override val language: ProgrammingLanguage = EvaLanguage
    override def caption(binding: EvaEditorTab.Binding): Signal[String] = binding.context.labels.blocks.tab
    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      // Blocks show the entry function's body as startup, as Snap's green flag does, and keep it the entry function.
      val program = ProgrammingStateView(binding.answer, inactive = BeProgram.empty) {
        case ProgrammingStateBeExpression(start: BeStartProgram, _) => BeProgram(EntryFunction.lowered(start))
        case ProgrammingStateBeExpression(expression, _) => BeProgram(expression)
      }((current, edited) => ProgrammingStateBeExpression.of((current, edited.fullProgram) match {
        case (ProgrammingStateBeExpression(original: BeStartProgram, _), start: BeStartProgram) => EntryFunction.raised(original, start)
        case (_, other) => other
      }, current.availableDependencies))
      BlockProgramEditor(program, library, binding.context.labels.blocks, binding.context.environment.humanLanguage)
    }
  }
}
