package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.vectorShapes.blocks.BlockRole
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.editing.tree.{BeFocus, BeFreeScripts, BeNodePath, BeProgramEditing, BeSequenceSlot}

/** Hit testing and drop decisions; pure functions of the program and its laid-out roles. */
object BlockDragging {
  val threshold = 4.0

  private def contains(bounds: Bounds[Double], point: Point[Double]) =
    point.x >= bounds.startX && point.x <= bounds.endX && point.y >= bounds.startY && point.y <= bounds.endY

  /** Roles are listed outer first, so the last containing role is the innermost. */
  private def innermost[T](roles: Seq[(BlockRole, Bounds[Double])], point: Point[Double])(pick: PartialFunction[BlockRole, T]): Option[T] =
    roles.filter((_, bounds) => contains(bounds, point)).map(_._1).collect(pick).lastOption

  /** The statement and the clickable value or assignment target under a press in the program drawing. */
  def pressAt(program: BeProgram, roles: Seq[(BlockRole, Bounds[Double])], point: Point[Double]): (Option[DragSource], Option[BlockRole]) = {
    val statement = innermost(roles, point) { case BlockRole.Statement(path) => path }
      .flatMap(path => BeProgramEditing.find(program, path).map(DragSource.Moving(path, _)))
    (statement, innermost(roles, point) { case role @ (BlockRole.Value(_) | BlockRole.Target(_)) => role })
  }

  /** Slots that would take the dragged statement; a statement cannot move into itself. */
  def accepted(program: BeProgram, source: DragSource): Set[BeSequenceSlot] =
    BeProgramEditing.slots(program).filter { slot =>
      BeProgramEditing.accepts(program, slot, source.statement) && (source match {
        case DragSource.Moving(path, _) => !path.contains(slot.sequence)
        case DragSource.Template(_) | DragSource.Declaring(_, _) => true
      })
    }.toSet

  /** The detach distance in pixels: farther from every accepted slot and from its origin, a statement becomes a free script. */
  val defaultReach = 100.0

  private def distance(bounds: Bounds[Double], point: Point[Double]): Double = {
    val dx = math.max(math.max(bounds.startX - point.x, point.x - bounds.endX), 0.0)
    val dy = math.max(math.max(bounds.startY - point.y, point.y - bounds.endY), 0.0)
    math.hypot(dx, dy)
  }

  /** The accepted slot closest to the pointer, with its distance. */
  def nearest(roles: Seq[(BlockRole, Bounds[Double])], accepted: Set[BeSequenceSlot], point: Point[Double]): Option[(BeSequenceSlot, Double)] =
    roles.collect { case (BlockRole.Slot(slot), bounds) if accepted(slot) => slot -> distance(bounds, point) }.minByOption(_._2)

  /** The nearest accepted slot within `reach`; else nothing near the `origin` of a moved statement, else detaching. */
  def decide(roles: Seq[(BlockRole, Bounds[Double])], accepted: Set[BeSequenceSlot], point: Point[Double],
             origin: Option[Point[Double]], reach: Double): DropDecision =
    nearest(roles, accepted, point).filter(_._2 <= reach).map(found => DropDecision.Insert(found._1))
      .getOrElse(if origin.exists(_.distanceToSquared(point) <= reach * reach) then DropDecision.Stay else DropDecision.Detach)

  /** Applies a decision; free scripts that became empty disappear. A variable block changes nothing here: its
    * dialog places it ([[Placement]]).
    */
  def apply(program: BeProgram, source: DragSource, decision: DropDecision): Either[String, BeProgram] = (decision match {
    case DropDecision.Insert(slot) => drop(program, source, slot)
    case DropDecision.Stay => Right(program)
    case DropDecision.Detach => source match {
      case DragSource.Template(statement) => BeFreeScripts.add(program, statement)
      case DragSource.Moving(path, _) if isWholeFreeScript(program, path) => Right(program)
      case DragSource.Moving(path, _) => BeFreeScripts.detach(program, path)
      case DragSource.Declaring(_, _) => Right(program)
    }
  }).map(BeFreeScripts.tidy)

  /** The only statement of a free script already lies freely. */
  private def isWholeFreeScript(program: BeProgram, path: BeNodePath): Boolean =
    path.parent.flatMap(_.parent).exists(BeFreeScripts.isFreeScript(program, _)) &&
      path.parent.flatMap(BeProgramEditing.find(program, _)).exists {
        case sequence: BeSequence => sequence.body.size == 1
        case _ => false
      }

  def drop(program: BeProgram, source: DragSource, slot: BeSequenceSlot): Either[String, BeProgram] = source match {
    case DragSource.Template(statement) => BeProgramEditing.insert(program, slot, statement)
    case DragSource.Moving(path, _) => BeProgramEditing.move(program, path, slot)
    case DragSource.Declaring(_, _) => Right(program)
  }

  /** Dropping a program statement on the library removes it. */
  def discard(program: BeProgram, source: DragSource): Either[String, BeProgram] = (source match {
    case DragSource.Moving(path, _) => BeProgramEditing.remove(program, path)
    case DragSource.Template(_) | DragSource.Declaring(_, _) => Right(program)
  }).map(BeFreeScripts.tidy)

  /** The last slot of the focused body, where the keyboard alternative to dragging appends. */
  def end(program: BeProgram, focus: BeFocus): Option[BeSequenceSlot] =
    BeProgramEditing.slots(program).filter(_.sequence == focus.body).lastOption

  /** Keyboard alternative to dragging: the template appended to the end of the focused body, if it fits there. */
  def appended(program: BeProgram, template: BeExpression, focus: BeFocus): Option[BeProgram] =
    end(program, focus).flatMap(slot => BeProgramEditing.insert(program, slot, template).toOption)
}
