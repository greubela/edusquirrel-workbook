package it.evadid.homepage.webElements.editor.code.block

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.code.others.BeStartProgram

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.geometry.Bounds
import it.evadid.vm.blocks.{BlockElements, BlockLook, BlockRenderingConfig, BlockRole, BlockView}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.CssColors
import it.evadid.homepage.webElements.editor.code.eva.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorTab
import it.evadid.core.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.tree.{BeBlockLibrary, BeFocus, BeProgramStructure}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Drag-and-drop block editor bound directly to a program; every edit replaces the program in `program`.
  * It edits one body at a time, `main` or the function or method chosen above the workspace, with the program's free
  * scripts beside it. Statements dropped farther than `detachReach` pixels from
  * every slot and from where they were pressed lie freely in the workspace (see [[it.evadid.vm.editing.tree.BeFreeScripts]]).
  *
  * It composes the parts with one concern each: [[BlockViewToolbar]] (drawing options), [[BlockLibraryPanel]]
  * (templates and variable blocks), [[BlockDragController]] (pointer presses, drags and drops, decided by
  * [[BlockDragging]]), [[BlockValueEditor]] (the value popup), [[BlockVariableDialog]] (creating and choosing
  * variables) and [[BlockWorkspace]] (coordinates of the drawing). Classes and functions are added through the class
  * diagrams of the parsed languages.
  */
final class BlockProgramEditor(program: Var[BeProgram], library: BeBlockLibrary, labels: BlockEditorLabels,
    language: Signal[HumanLanguage] = Val(English), initialView: BlockView = BlockView(),
    initialLook: BlockLook = BlockLook.Eva, detachReach: Double = BlockDragging.defaultReach)
  extends HtmlAppElement {

  private val logger = Logger.withNameAndPrefixes(Some("BlockProgramEditor"))
  private val view = Var(initialView)
  private val look = Var(initialLook)
  private val workspace = BlockWorkspace()
  private val chosen = Var[BeFocus](BeFocus.Main)
  /** The chosen body while it exists; `main` once edits elsewhere removed it. */
  private val focus: Signal[BeFocus] = program.signal.combineWith(chosen.signal)
    .map((current, at) => if BeProgramStructure.exists(current, at) then at else BeFocus.Main).distinct

  private val rendering = language.distinct.combineWith(labels.keywords.distinct, look.signal)
    .map((human, keywords, shown) => BlockRenderingConfig(CssColors.blockPalette, language = human, keywords = keywords, look = shown))
  private val layout: Signal[AppElementRendered[Double]] = program.signal.combineWith(view.signal, rendering, focus)
    .map((current, display, config, at) => BlockDrawing.program(current, display, config, focus = at))
  private val roles = layout.map(BlockElements.roles)

  private val values = BlockValueEditor(program, labels, workspace)
  private val variables = BlockVariableDialog(program, focus, labels, workspace)
  private val clicked: Observer[(BlockRole, Bounds[Double])] = Observer {
    case (BlockRole.Value(path), bounds) => values.open.onNext(path -> bounds)
    case (BlockRole.Target(path), bounds) => variables.retarget.onNext(path -> bounds)
    case _ => ()
  }
  private val drag = BlockDragController(program, roles, workspace, clicked, variables.declare, detachReach)
  private val libraryPanel = BlockLibraryPanel(program, library, labels, rendering, focus, drag, variables.declare, logger)
  /** The idle layout, or the slots recoloured while dragging; the layout itself does not depend on the colours. */
  private val drawing = layout.combineWith(program.signal, view.signal, rendering, drag.highlight, focus).map {
    (idle, current, display, config, colours, at) =>
      if !colours.dragging then idle else BlockDrawing.program(current, display, config, colours, at)
  }

  /** The dragged statement following the pointer. */
  private def ghost: Modifier[HtmlElement] = child.maybe <-- drag.dragged.combineWith(rendering, libraryPanel.captions).map { (source, config, caption) =>
    source.map(dragging => div(
      cls := "block-editor__ghost", aria.hidden := true,
      styleAttr <-- drag.pointer.map(_.fold("display: none")(pointer => s"left: ${pointer.x + 8}px; top: ${pointer.y + 8}px")),
      BlockDrawing.image(logger, libraryPanel.preview(dragging, config, caption))))
  }

  /** The bodies to edit: `main` (shown as the main program in the page's language), then the functions and methods,
    * as `f` or `Class.m`.
    */
  private val bodies: Signal[Seq[(String, BeFocus)]] = program.signal.map(current => ("main" -> BeFocus.Main) +:
    BeProgramStructure.definitions(current).map(definition =>
      definition.owner.fold(definition.name)(owner => s"${owner.name.spelling()}.${definition.name}") -> BeFocus.Function(definition.path)))

  private def bodyChooser: Element = select(cls := "block-editor__focus",
    aria.label <-- labels.program,
    children <-- bodies.map(_.map {
      case (name, BeFocus.Main) => option(value := name, child.text <-- labels.mainProgram)
      case (name, _) => option(value := name, name)
    }),
    // After the options, so that the chosen one exists.
    value <-- bodies.combineWith(focus).map((all, at) => all.find(_._2 == at).fold("main")(_._1)),
    onChange.mapToValue.compose(_.withCurrentValueOf(bodies)) --> { (name, all) => all.find(_._1 == name).foreach((_, body) => chosen.set(body)) })

  private def programPanel: Element = div(
    cls := "block-editor__program",
    div(cls := "block-editor__heading", h3(child.text <-- labels.program), bodyChooser),
    div(
      cls := "block-editor__workspace",
      cls("is-dragging") <-- drag.dragged.map(_.nonEmpty),
      workspace.bind,
      drag.pressProgram,
      child <-- drawing.map(BlockDrawing.programImage(logger, _)),
      values.popup,
      variables.popup
    )
  )

  override def getDomElement(): Element = div(
    cls := "block-editor",
    drag.documentBindings,
    BlockViewToolbar(view, look, labels).getDomElement(),
    div(cls := "block-editor__panels", libraryPanel.getDomElement(), programPanel),
    ghost
  )
}

object BlockProgramEditor {
  /** The Eva tab editing the expression representation; other representations are converted by Eva first. */
  def forEvaTab(library: BeBlockLibrary = BeBlockLibrary.standard): EvaEditorTab = new EvaEditorTab {
    override val language: ProgrammingLanguage = EvaLanguage

    override def caption(binding: EvaEditorTab.Binding): Signal[String] = binding.context.labels.blocks.tab

    override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
      // Blocks show the entry function's body as startup, as Snap's green flag does, and keep it the entry function.
      val program = ProgrammingStateView(binding.answer, inactive = BeProgram.empty) {
        case ProgrammingStateBeExpression(start: BeStartProgram, _) => BeProgram(ProgrammingStateConverter.withoutEntryFunction(start))
        case ProgrammingStateBeExpression(expression, _) => BeProgram(expression)
      }((current, edited) => ProgrammingStateBeExpression.of((current, edited.fullProgram) match {
        case (ProgrammingStateBeExpression(original: BeStartProgram, _), start: BeStartProgram) => ProgrammingStateConverter.withEntryFunction(original, start)
        case (_, other) => other
      }, current.availableDependencies))
      BlockProgramEditor(program, library, binding.context.labels.blocks, binding.context.environment.humanLanguage)
    }
  }
}
