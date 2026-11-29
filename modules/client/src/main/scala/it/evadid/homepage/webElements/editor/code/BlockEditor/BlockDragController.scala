package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockHighlight, BlockRole}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.editing.{BeNodePath, BeSequenceSlot}
import org.scalajs.dom

/** The pointer press on library templates and program blocks, in one transient [[Press]].
  *
  * A press that moved past the threshold drags its source: releasing it over the library removes a program
  * statement, elsewhere it drops into the nearest accepting slot. A press that did not move and started on a
  * value emits that value and its bounds on `clickedValue`. Every drop replaces the program in `program`.
  */
final class BlockDragController(program: Var[BeProgram], roles: Signal[Seq[(BlockRole, Bounds[Double])]], workspace: BlockWorkspace,
                                clickedValue: Observer[(BeNodePath, Bounds[Double])]) {
  private val press = Var(Option.empty[Press])

  /** What is being dragged, once the press became a drag. */
  val dragged: Signal[Option[DragSource]] = press.signal.map(_.filter(_.active).flatMap(_.source)).distinct
  /** The pointer in client coordinates while pressed. */
  val pointer: Signal[Option[Point[Double]]] = press.signal.map(_.map(_.current))

  private val accepted = program.signal.combineWith(dragged).map((current, source) => source.fold(Set.empty)(BlockDragging.accepted(current, _)))
  private val target: Signal[Option[BeSequenceSlot]] = roles.combineWith(accepted, press.signal).map { (placed, slots, current) =>
    current.filter(_.active).flatMap(_.overProgram).flatMap(BlockDragging.nearest(placed, slots, _))
  }.distinct

  /** Slot colours while dragging. */
  val highlight: Signal[BlockHighlight] = dragged.combineWith(accepted, target).map((source, slots, destination) =>
    BlockHighlight(source.nonEmpty, slots, destination)).distinct

  /** Starts dragging a library template. */
  def pressTemplate(template: BeExpression): Modifier[HtmlElement] =
    onPointerDown.filter(_.button == 0) --> (event => start(event, Some(DragSource.Template(template)), None, None))

  /** Starts a press on the program drawing: on the innermost statement and value under the pointer. */
  def pressProgram: Modifier[HtmlElement] =
    onPointerDown.compose(_.filter(_.button == 0).map(event => event -> workspace.programPoint(event)).withCurrentValueOf(roles, program.signal)) --> {
      (event, point, placed, current) => point.foreach { position =>
        val (source, value) = BlockDragging.pressAt(current, placed, position)
        start(event, source, value, Some(position))
      }
    }

  /** Follows the press anywhere in the document; Escape or a cancelled pointer abandons it. */
  def documentBindings: Seq[Modifier[HtmlElement]] = Seq(
    documentEvents(_.onPointerMove) --> { event =>
      if press.now().nonEmpty then press.update(_.map(_.movedTo(BlockWorkspace.client(event), workspace.programPoint(event))))
    },
    documentEvents(_.onPointerUp).withCurrentValueOf(target, program.signal, roles) --> { (event, destination, current, placed) =>
      finish(event, destination, current, placed)
    },
    documentEvents(_.onPointerCancel) --> (_ => press.set(None)),
    documentEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => press.set(None))
  )

  private def start(event: dom.PointerEvent, source: Option[DragSource], value: Option[BeNodePath], inProgram: Option[Point[Double]]): Unit = {
    event.preventDefault()
    val pointer = BlockWorkspace.client(event)
    press.set(Some(Press(source, value, pointer, pointer, false, inProgram)))
  }

  private def finish(event: dom.PointerEvent, destination: Option[BeSequenceSlot], current: BeProgram,
                     placed: Seq[(BlockRole, Bounds[Double])]): Unit = {
    press.now().foreach { finished =>
      if finished.active then finished.source.foreach { source =>
        val result = if overLibrary(event) then BlockDragging.discard(current, source)
          else destination.map(BlockDragging.drop(current, source, _)).getOrElse(Right(current))
        result.toOption.filter(_ != current).foreach(program.set)
      } else finished.value.foreach { path =>
        placed.collectFirst { case (BlockRole.Value(`path`), bounds) => path -> bounds }.foreach(clickedValue.onNext)
      }
    }
    press.set(None)
  }

  private def overLibrary(event: dom.PointerEvent): Boolean = event.target match {
    case element: dom.Element => Option(element.closest(s".${BlockLibraryPanel.libraryClass}")).nonEmpty
    case _ => false
  }
}
