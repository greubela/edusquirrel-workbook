package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.vectorShapes.blocks.BlockRole
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.editing.{BeFocus, BeFreeScripts, BeNodePath, BeProgramEditing, BeSequenceSlot}

/** What a pointer press picked up: a library template, a statement of the program, or a variable block that a
  * dialog completes after the drop (`statement` is only its stand-in for accepting slots).
  */
enum DragSource {
  case Template(statement: BeExpression)
  case Moving(path: BeNodePath, statement: BeExpression)
  case Declaring(kind: VariableBlock, statement: BeExpression)

  def statement: BeExpression
}

/** The library's variable blocks: creating a variable, and setting a known one. */
enum VariableBlock {
  case New, Set
}

/** Where a statement completed after its drop goes: into a slot, or into a new free script. */
enum Placement {
  case At(slot: BeSequenceSlot)
  case Free

  /** Puts `statement` there; free scripts that became empty disappear. */
  def place(program: BeProgram, statement: BeExpression): Either[String, BeProgram] = (this match {
    case At(slot) => BeProgramEditing.insert(program, slot, statement)
    case Free => BeFreeScripts.add(program, statement)
  }).map(BeFreeScripts.tidy)
}

object Placement {
  /** Where a drop decision puts a statement; staying puts it nowhere. */
  def of(decision: DropDecision): Option[Placement] = decision match {
    case DropDecision.Insert(slot) => Some(At(slot))
    case DropDecision.Detach => Some(Free)
    case DropDecision.Stay => None
  }
}

/** What releasing a drag at the pointer does. */
enum DropDecision {
  /** Insert or move the statement into the slot. */
  case Insert(slot: BeSequenceSlot)
  /** Make the statement a free script in the workspace. */
  case Detach
  /** Leave the program as it is: the pointer is still near where the statement came from. */
  case Stay
}

/** A pointer press in client coordinates; it becomes a drag once it moved past the threshold.
  * `clicked` is the value or assignment target pressed, `overProgram` the pointer in the program drawing's
  * coordinates while it is above the workspace, `origin` where a program statement was pressed, and `reach` the
  * detach distance in drawing units.
  */
final case class Press(source: Option[DragSource], clicked: Option[BlockRole], start: Point[Double], current: Point[Double],
                       active: Boolean, overProgram: Option[Point[Double]], origin: Option[Point[Double]], reach: Double) {
  def movedTo(point: Point[Double], inProgram: Option[Point[Double]]): Press =
    copy(current = point, overProgram = inProgram,
      active = active || (source.nonEmpty && point.distanceToSquared(start) > BlockDragging.threshold * BlockDragging.threshold))
}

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
        case sequence: it.evadid.vm.code.controlStructures.BeSequence => sequence.body.size == 1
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
