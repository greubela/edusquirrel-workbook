package it.evadid.vm.conversion

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach}
import it.evadid.vm.code.defining.{BeAttributeSignature, BeDefineVariable, BeReference}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable}

/** Which variables and attributes of `program` get another value after their first, for a language that says so where it
  * declares them (Scala's `val` and `var`).
  */
private[conversion] final class Reassignments(program: BeExpression) {
  private val attributes: Map[BeReference.OfAttribute, Int] =
    program.subtree.collect { case BeAssignMember(_, attribute, _) => attribute.reference }.toVector.groupMapReduce(identity)(_ => 1)(_ + _)

  /** How often the program's code assigns `attribute`, its value at the declaration not counted. */
  def of(attribute: BeAttributeSignature): Int = attributes.getOrElse(attribute.reference, 0)
}

private[conversion] object Reassignments {
  /** Whether `statements`, those a variable is in scope for after its declaration, assign the variable `name`. */
  def assign(statements: Seq[BeExpression], name: String, spelled: BeDefineVariable => String): Boolean = statements.exists(_.subtree.exists {
    case BeAssignVariable(target, _) => spelled(target) == name
    case loop: BeFor => spelled(loop.variable) == name
    case loop: BeForEach => spelled(loop.variable) == name
    case _ => false
  })
}
