package it.evadid.vm.conversion.scalacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeAttributeSignature, BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.types.BeUseValueReference

/** A constructor of the shared tree as Scala writes it: the values its superclass gets, the parameters it only takes
  * over as attributes (`class Hund(var name: String)`), each with that attribute, and the statements left for the class's
  * body.
  */
private[scalacode] final case class ScalaConstructor(superclass: Seq[BeExpression], taken: Map[BeDefineVariable, BeAttributeSignature],
    rest: Seq[BeExpression])

private[scalacode] object ScalaConstructor {
  /** `constructor` of `owner`; `spelled` gives a parameter's and an attribute's name as Scala writes it. */
  def of(owner: BeDefineClass, constructor: BeDefineFunction, names: ScalaNames): ScalaConstructor = {
    val statements = constructor.body.body.filterNot {
      case empty: BeSequence => empty.body.isEmpty
      case _ => false
    }
    val calls = statements.collect { case call: BeFunctionCall if call.callsSuperConstructor => call }
    val own = statements.filterNot(calls.contains)

    /** The parameter `statement`, at `index`, only takes over: nothing before it uses the attribute, nothing after it sets it. */
    def takenOver(statement: BeExpression, index: Int): Option[(BeDefineVariable, BeAttributeSignature)] = statement match {
      case BeAssignMember(BeCurrentInstance(_), attribute, BeUseValue(BeUseValueReference(value), _)) =>
        constructor.signature.inputs.find(input => input.name == value.name && names.variable(input) == names.entity(attribute.name) &&
          input.variableType == attribute.attributeType && owner.attributes.exists(own => own.signature.reference == attribute.reference && own.initValue.isEmpty) &&
          !own.take(index).exists(uses(_, attribute)) && !own.drop(index + 1).exists(sets(_, attribute)) &&
          !own.exists(_.subtree.exists {
            case BeAssignVariable(target, _) => target.name == input.name
            case _ => false
          })).map(_ -> attribute)
      case _ => None
    }

    val taken = own.zipWithIndex.map((statement, index) => statement -> takenOver(statement, index))
    ScalaConstructor(calls.headOption.toSeq.flatMap(_.arguments), taken.flatMap(_._2).toMap, taken.collect { case (statement, None) => statement })
  }

  /** Whether `node` reads or sets `attribute`. */
  def uses(node: BeExpression, attribute: BeAttributeSignature): Boolean = sets(node, attribute) || node.subtree.exists {
    case BeMemberAccess(_, read) => read.reference == attribute.reference
    case _ => false
  }

  private def sets(node: BeExpression, attribute: BeAttributeSignature): Boolean = node.subtree.exists {
    case BeAssignMember(_, set, _) => set.reference == attribute.reference
    case _ => false
  }
}
