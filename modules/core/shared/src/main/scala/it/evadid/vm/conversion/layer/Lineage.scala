package it.evadid.vm.conversion.layer

import it.evadid.vm.code.defining.{BeReference, BeVisibility}

import scala.annotation.tailrec

object Lineage {
  /** `start` and the classes it inherits from by `bases`, nearest first, each `name` once (also in a cycle). */
  def of[C](start: C, name: C => String, bases: C => Seq[C]): Vector[C] = {
    @tailrec def walk(pending: List[C], seen: Vector[C]): Vector[C] = pending match {
      case Nil => seen
      case next :: rest if seen.exists(name(_) == name(next)) => walk(rest, seen)
      case next :: rest => walk(rest ++ bases(next), seen :+ next)
    }

    walk(List(start), Vector.empty)
  }

  /** Whether a class hands a member of `visibility` on to the classes deriving from it. */
  def handsOn(visibility: BeVisibility): Boolean = visibility != BeVisibility.Private

  /** Whether code in the class `inside`, or outside every class, may use a member of `visibility` the class `owner` declares. */
  def mayUse(visibility: BeVisibility, owner: BeReference.OfClass, inside: Option[BeReference.OfClass]): Boolean =
    visibility != BeVisibility.Private || inside.contains(owner)

  /** What the first class of `lineage` has of the members `of` each class: its own and those the others hand on, nearest
    * first.
    */
  def members[C, M](lineage: Vector[C], of: C => Seq[M], visibility: M => BeVisibility): Vector[M] =
    lineage.take(1).flatMap(of) ++ inherited(lineage, of, visibility)

  /** The [[members]] the first class of `lineage` has from the others. */
  def inherited[C, M](lineage: Vector[C], of: C => Seq[M], visibility: M => BeVisibility): Vector[M] =
    lineage.drop(1).flatMap(of).filter(member => handsOn(visibility(member)))
}
