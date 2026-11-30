package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, EvaLanguage, HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppElementRendered
import it.evadid.core.datastructures.geometry.Bounds
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockElements, BlockRenderingConfig, BlockRole, BlockView}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.uml.{ClassDiagramSource, EvaClassDiagramControls, UmlStructurePanel}
import it.evadid.homepage.webElements.editor.code.uml.BeStructure
import it.evadid.util.logging.Logger
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.{BeBlockLibrary, BeFocus, BeProgramStructure}
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Drag-and-drop block editor bound directly to a program; every edit replaces the program in `program`.
  * It edits one body at a time, `main` or the function or method chosen in its class diagram (Eva's class diagram
  * tab), with the program's free scripts beside it. Statements dropped farther than `detachReach` pixels from
  * every slot and from where they were pressed lie freely in the workspace (see [[it.evadid.vm.editing.BeFreeScripts]]).
  *
  * It composes the parts with one concern each: [[BlockViewToolbar]] (drawing options), [[BlockLibraryPanel]]
  * (templates and variable blocks), [[BlockDragController]] (pointer presses, drags and drops, decided by
  * [[BlockDragging]]), [[BlockValueEditor]] (the value popup), [[BlockVariableDialog]] (creating and choosing
  * variables), [[BeStructure]] in a [[UmlStructurePanel]] (class diagram and focus) and [[BlockWorkspace]]
  * (coordinates of the drawing).
  */
final class BlockProgramEditor(program: Var[BeProgram], library: BeBlockLibrary, labels: BlockEditorLabels,
                               language: Signal[HumanLanguage] = Val(English), initialView: BlockView = BlockView(),
                               detachReach: Double = BlockDragging.defaultReach, diagramAnnotation: Option[ClassDiagramSource] = None)
  extends HtmlAppElement with EvaClassDiagramControls {

  private val logger = Logger.withNameAndPrefixes(Some("BlockProgramEditor"))
  private val view = Var(initialView)
  private val workspace = BlockWorkspace()
  private val chosen = Var[BeFocus](BeFocus.Main)
  /** The chosen body while it exists; `main` once edits elsewhere removed it. */
  private val focus: Signal[BeFocus] = program.signal.combineWith(chosen.signal)
    .map((current, at) => if BeProgramStructure.exists(current, at) then at else BeFocus.Main).distinct

  private val rendering = language.distinct.map(human => BlockRenderingConfig(language = human))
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
  /** A function the class diagram just added, until the program holds it. */
  private val added = Var(Option.empty[UmlEntityKey])
  private val addedFocus: EventStream[BeFocus] = added.signal.combineWith(program.signal).changes.collectOpt((key, current) =>
    key.flatMap(BeUmlDiagram.focus(current, _)))
  private val structure = BeStructure(program, added.someWriter, labels.structure)
  /** The class diagram annotation's last diagram where the exercise annotates one, else derived here. */
  private val diagram = diagramAnnotation.fold(program.signal.map(BeUmlDiagram(_)))(source =>
    source.shown.combineWith(program.signal).map((shown, current) => shown.getOrElse(BeUmlDiagram(current))))
  private val diagramPanel = UmlStructurePanel(diagram,
    program.signal.combineWith(focus).map(BeUmlDiagram.key),
    Observer[UmlEntityKey](key => BeUmlDiagram.focus(program.now(), key).foreach(chosen.set)),
    structure, labels.structure.diagram, labels.structure.navigation, labels.structure.diagramHint,
    stale = diagramAnnotation.fold(Val(false))(_.stale))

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

  /** The edited body's name: `main`, a function, or `Class.method`. */
  private val focusName: Signal[String] = program.signal.combineWith(focus).map((current, at) =>
    BeUmlDiagram.key(current, at).map(key => key.member.fold(key.className)(member =>
      if key.className == BeUmlDiagram.programBox then member.name else s"${key.className}.${member.name}")).getOrElse(BeUmlDiagram.mainName))

  private def programPanel: Element = div(
    cls := "block-editor__program",
    h3(cls := "block-editor__heading", child.text <-- labels.program.combineWith(focusName).map((title, name) => s"$title: $name")),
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

  override def classDiagram: Element = diagramPanel.element
  override def diagramRequests: EventStream[Unit] = EventStream.empty

  override def getDomElement(): Element = div(
    cls := "block-editor",
    drag.documentBindings,
    BlockViewToolbar(view, labels).getDomElement(),
    div(cls := "block-editor__panels", libraryPanel.getDomElement(), programPanel),
    ghost,
    structure.dialog,
    addedFocus --> { focus => added.set(None); chosen.set(focus) }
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
        case ProgrammingStateBeExpression(start: BeStartProgram, _) => BeProgram(EntryFunction.lowered(start))
        case ProgrammingStateBeExpression(expression, _) => BeProgram(expression)
      }((current, edited) => ProgrammingStateBeExpression.of((current, edited.fullProgram) match {
        case (ProgrammingStateBeExpression(original: BeStartProgram, _), start: BeStartProgram) => EntryFunction.raised(original, start)
        case (_, other) => other
      }, current.availableDependencies))
      BlockProgramEditor(program, library, binding.context.labels.blocks, binding.context.environment.humanLanguage,
        diagramAnnotation = binding.context.environment.classDiagram)
    }
  }
}
