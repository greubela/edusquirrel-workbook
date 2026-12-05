package it.evadid.vm.conversion.printing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeUseValueReference

/** A class of static members only as module code: its static fields become program variables and its static methods
  * functions, named by `name(owner, member)`. Snap keeps such classes as `Owner.member` variables and blocks
  * ([[it.evadid.vm.conversion.snapexpression.SnapStaticMembers]]); unit tests call the entry class's methods by their
  * plain names, its `main` being the entry function ([[asModule]]).
  */
private[conversion] object StaticClassModule {
  def isStaticOnly(owner: BeDefineClass): Boolean =
    owner.attributes.isEmpty && owner.methods.forall(_.functionTypeInfo.funcType == BeDefineFunction.StaticMethod)

  private def key(owner: BeEntityName, member: BeEntityName): (String, String) =
    owner.universalInterpretation() -> member.universalInterpretation()

  /** A method's key: its owner, name and number of parameters, which tells overloads apart. */
  private def methodKey(owner: BeEntityName, method: BeDefineFunction): ((String, String), Int) =
    key(owner, method.functionTypeInfo.displayName) -> method.inputs.size

  /** A call's arguments, keyed by the inputs of the definition it now calls, matched by position. */
  def positional(called: BeDefineFunction, target: BeDefineFunction, arguments: Map[BeDefineVariable, BeExpression],
      rewrite: BeExpression => BeExpression): Map[BeDefineVariable, BeExpression] =
    target.inputs.zip(called.inputs).flatMap((input, original) => arguments.get(original).map(input -> rewrite(_))).toMap

  /** `program` with its top-level classes that `flatten` selects (each of static members only) as module code: in
    * their place their methods, then their static fields in order, as Java initializes fields with all static methods
    * in scope.
    */
  def flattened(program: BeStartProgram, flatten: BeDefineClass => Boolean, name: (BeEntityName, BeEntityName) => BeEntityName)
      : BeStartProgram = program.startSequence match {
    case Some(sequence) =>
      // A class without members, or one the program constructs or types a variable with, stays a class.
      def usedAsClass(owner: BeDefineClass) = program.subtree.exists {
        case BeFunctionCall(BeCallTarget.Constructor(definition), _) =>
          definition.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == owner.name.universalInterpretation())
        case variable: BeDefineVariable => variable.variableType == it.evadid.vm.types.BeDataType.ClassType(owner.name)
        case _ => false
      }
      val owners = sequence.body.collect {
        case owner: BeDefineClass if isStaticOnly(owner) && (owner.methods.nonEmpty || owner.staticAttributes.nonEmpty) &&
          !usedAsClass(owner) && flatten(owner) => owner
      }
      if owners.isEmpty then program else {
        val variables = owners.flatMap(owner => owner.staticAttributes.map(attribute =>
          key(owner.name, attribute.name) -> attribute.copy(name = name(owner.name, attribute.name), initValue = None))).toMap
        val functions = owners.flatMap(owner => owner.methods.map(method =>
          methodKey(owner.name, method) -> method.copy(functionTypeInfo = method.functionTypeInfo.copy(
            isMethodInClass = None, isNamed = Some(name(owner.name, method.functionTypeInfo.displayName)),
            funcType = BeDefineFunction.Function)))).toMap
        def ownerKey(definition: BeDefineFunction) = definition.functionTypeInfo.isMethodInClass.map(owner => methodKey(owner.name, definition))
        def rewrite(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
          case BeMemberAccess(BeClassReference(owner), member) if variables.contains(key(owner, member.name)) =>
            val variable = variables(key(owner, member.name))
            BeUseValue(BeUseValueReference(variable), Some(variable))
          case BeAssignMember(BeClassReference(owner), member, value) if variables.contains(key(owner, member.name)) =>
            BeAssignVariable(variables(key(owner, member.name)), rewrite(value))
          case BeFunctionCall(BeCallTarget.StaticMethod(definition), arguments) if ownerKey(definition).exists(functions.contains) =>
            val target = functions(ownerKey(definition).get)
            BeFunctionCall(BeCallTarget.Function(target), positional(definition, target, arguments, rewrite))
        }
        def function(definition: BeDefineFunction) = definition.copy(body = rewrite(definition.body).asInstanceOf[BeSequence])
        val body = sequence.body.flatMap {
          case owner: BeDefineClass if owners.contains(owner) =>
            owner.methods.map(method => function(functions(methodKey(owner.name, method)))) ++
              owner.staticAttributes.map(attribute => variables(key(owner.name, attribute.name)).copy(initValue = attribute.initValue.map(rewrite)))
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
