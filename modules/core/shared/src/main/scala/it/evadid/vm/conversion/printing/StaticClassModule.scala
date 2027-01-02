package it.evadid.vm.conversion.printing

import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeFunctionWithBody, BeVisibility}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeUseValueReference}

/** A class of static members only as module code: its static fields become program variables and its static methods
  * functions, named by `name(owner, member)`. Snap keeps such classes as `Owner.member` variables and blocks
  * ([[it.evadid.vm.conversion.snapcode.SnapStaticMembers]]); unit tests call the entry class's methods by their
  * plain names, its `main` being the entry function ([[asModule]]).
  */
private[conversion] object StaticClassModule {
  def isStaticOnly(owner: BeDefineClass): Boolean =
    owner.superclass.isEmpty && owner.attributes.isEmpty && owner.constructor.isEmpty && owner.methods.forall(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod])

  /** A call's arguments, keyed by the inputs of the definition it now calls, matched by position. */
  def positional(called: BeFunctionSignature, target: BeFunctionSignature, arguments: Map[BeDefineVariable, BeExpression],
      rewrite: BeExpression => BeExpression): Map[BeDefineVariable, BeExpression] =
    target.inputs.zip(called.inputs).flatMap((input, original) => arguments.get(original).map(input -> rewrite(_))).toMap

  /** `program` with its top-level classes that `flatten` selects (each of static members only) as module code: in
    * their place their methods, then their static fields in order, as Java initializes fields with all static methods
    * in scope.
    */
  def flattened(program: BeStartProgram, flatten: BeDefineClass => Boolean, name: (BeEntityName, BeEntityName) => BeEntityName)
  : BeStartProgram = program.startSequence match {
    case Some(sequence) =>
      // A class without members, or one the program constructs, derives from or types a variable with, stays a class.
      def usedAsClass(owner: BeDefineClass) = program.subtree.exists {
        case call: BeFunctionCall => call.signature.kind == BeFunctionKind.Constructor(owner.reference)
        case other: BeDefineClass => other.superclass.contains(owner.reference)
        case attribute: BeDefineAttribute => attribute.signature.attributeType.classes(owner.name)
        case variable: BeDefineVariable => variable.variableType.classes(owner.name)
        case _ => false
      }

      val owners = sequence.body.collect {
        case owner: BeDefineClass if isStaticOnly(owner) && (owner.methods.nonEmpty || owner.staticAttributes.nonEmpty) &&
          !usedAsClass(owner) && flatten(owner) => owner
      }
      if owners.isEmpty then program else {
        val variables = owners.flatMap(owner => owner.staticAttributes.map(attribute =>
          attribute.signature.reference -> BeDefineVariable(name(owner.name, attribute.signature.name), attribute.signature.attributeType))).toMap
        val functions = owners.flatMap(owner => owner.methods.map(method =>
          method.signature.reference -> method.signature.copy(kind = BeFunctionKind.Function(name(owner.name, method.signature.name)),
            visibility = BeVisibility.Public))).toMap

        def rewrite(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
          case BeMemberAccess(_: BeClassReference, attribute) if variables.contains(attribute.reference) =>
            val variable = variables(attribute.reference)
            BeUseValue(BeUseValueReference(variable), Some(variable))
          case BeAssignMember(_: BeClassReference, attribute, value) if variables.contains(attribute.reference) =>
            BeAssignVariable(variables(attribute.reference), rewrite(value))
          case BeFunctionCall(called, arguments, _) if functions.contains(called.reference) =>
            val target = functions(called.reference)
            BeFunctionCall(target, positional(called, target, arguments, rewrite))
        }

        val body = sequence.body.flatMap {
          case owner: BeDefineClass if owners.contains(owner) =>
            owner.methods.collect { case method: BeFunctionWithBody => functions(method.signature.reference).defined(rewrite(method.body).asInstanceOf[BeSequence]) } ++
              owner.staticAttributes.map(attribute => variables(attribute.signature.reference).copy(initValue = attribute.initValue.map(rewrite)))
          case other => Seq(rewrite(other))
        }
        BeStartProgram(Some(sequence.copy(body = body)))
      }
    case None => program
  }

  /** `program` with its entry class ([[EntryFunction.entryClass]]), if of static members only, as module code under
    * their plain names: its `main` is the entry function, as Python's `def main()` + `main()`.
    */
  def asModule(program: BeStartProgram): BeStartProgram = EntryFunction.entryClass(program).filter(isStaticOnly) match {
    case Some(entry) => flattened(program, _ == entry, (_, member) => member)
    case None => program
  }
}
