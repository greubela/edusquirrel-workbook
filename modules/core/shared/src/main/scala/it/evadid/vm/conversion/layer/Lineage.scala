package it.evadid.vm.conversion.layer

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
}
