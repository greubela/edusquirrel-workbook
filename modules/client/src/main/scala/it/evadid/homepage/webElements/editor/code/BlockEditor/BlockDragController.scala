package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockHighlight, BlockRole}
import it.evadid.vm.BeProgram
import org.scalajs.dom

/** The pointer press on library templates and program blocks, in one transient [[Press]].
  *
  * A press that moved past the threshold drags its source: releasing it over the library removes a program
  * statement; in the workspace, [[BlockDragging.decide]] inserts it into the nearest accepting slot within
  * `reach` pixels, or, farther from every slot and from where it was pressed, makes it a free script. A press
  * that did not move and started on a value or an assignment's variable emits its role and bounds on `clicked`.
  * Every drop replaces the program in `program`, except that a variable block emits where it goes on `declare`,
  * with the drop point in drawing coordinates, for its dialog to complete it.
  */
final class BlockDragController(program: Var[BeProgram], roles: Signal[Seq[(BlockRole, Bounds[Double])]], workspace: BlockWorkspace,
                                clicked: Observer[(BlockRole, Bounds[Double])],
                                declare: Observer[(VariableBlock, Placement, Point[Double])],
                                reach: Double = BlockDragging.defaultReach) {
  private val press = Var(Option.empty[Press])

  /** What is being dragged, once the press became a drag. */
  val dragged: Signal[Option[DragSource]] = press.signal.map(_.filter(_.active).flatMap(_.source)).distinct
  /** The pointer in client coordinates while pressed. */
  val pointer: Signal[Option[Point[Double]]] = press.signal.map(_.map(_.current))

  private val accepted = program.signal.combineWith(dragged).map((current, source) => source.fold(Set.empty)(BlockDragging.accepted(current, _)))
  /** What releasing now does; nothing while the pointer is outside the workspace. */
  private val decision: Signal[Option[DropDecision]] = roles.combineWith(accepted, press.signal).map { (placed, slots, current) =>
    current.filter(_.active).flatMap(drag => drag.overProgram.map(BlockDragging.decide(placed, slots, _, drag.origin, drag.reach)))
  }.distinct

  /** Drawing colours while dragging. */
  val highlight: Signal[BlockHighlight] = dragged.combineWith(accepted, decision).map((source, slots, decided) =>
    BlockHighlight(source.nonEmpty, slots, decided.collect { case DropDecision.Insert(slot) => slot },
      source.collect { case DragSource.Moving(path, _) => path }, decided.contains(DropDecision.Detach))).distinct

  /** Starts dragging a library block. */
  def pressTemplate(source: DragSource): Modifier[HtmlElement] =
    onPointerDown.filter(_.button == 0) --> (event => start(event, Some(source), None, None))

  /** Starts a press on the program drawing: on the innermost statement and value under the pointer. */
  def pressProgram: Modifier[HtmlElement] =
    onPointerDown.compose(_.filter(_.button == 0).map(event => event -> workspace.programPoint(event)).withCurrentValueOf(roles, program.signal)) --> {
      (event, point, placed, current) => point.foreach { position =>
        val (source, value) = BlockDragging.pressAt(current, placed, position)
        start(event, source, value, Some(position).filter(_ => source.nonEmpty))
      }
    }

  /** Follows the press anywhere in the document; Escape or a cancelled pointer abandons it. */
  def documentBindings: Seq[Modifier[HtmlElement]] = Seq(
    documentEvents(_.onPointerMove) --> { event =>
      if press.now().nonEmpty then press.update(_.map(_.movedTo(BlockWorkspace.client(event), workspace.programPoint(event))))
    },
    documentEvents(_.onPointerUp).withCurrentValueOf(decision, program.signal, roles) --> { (event, decided, current, placed) =>
      finish(event, decided, current, placed)
    },
    documentEvents(_.onPointerCancel) --> (_ => press.set(None)),
    documentEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => press.set(None))
  )

  private def start(event: dom.PointerEvent, source: Option[DragSource], value: Option[BlockRole], origin: Option[Point[Double]]): Unit = {
    event.preventDefault()
    val pointer = BlockWorkspace.client(event)
    press.set(Some(Press(source, value, pointer, pointer, false, origin, origin, workspace.drawingLength(reach))))
  }

  private def finish(event: dom.PointerEvent, decided: Option[DropDecision], current: BeProgram,
                     placed: Seq[(BlockRole, Bounds[Double])]): Unit = {
    press.now().foreach { finished =>
      if finished.active then finished.source.foreach {
        case DragSource.Declaring(kind, _) => if !overLibrary(event) then for {
          placement <- decided.flatMap(Placement.of)
          point <- finished.overProgram
        } declare.onNext((kind, placement, point))
        case source =>
          val result = if overLibrary(event) then BlockDragging.discard(current, source)
            else decided.fold(Right(current))(BlockDragging.apply(current, source, _))
          result.toOption.filter(_ != current).foreach(program.set)
      } else finished.clicked.foreach { role =>
        placed.collectFirst { case (`role`, bounds) => role -> bounds }.foreach(clicked.onNext)
      }
    }
    press.set(None)
  }

  private def overLibrary(event: dom.PointerEvent): Boolean = event.target match {
    case element: dom.Element => Option(element.closest(s".${BlockLibraryPanel.libraryClass}")).nonEmpty
    case _ => false
  }
}
