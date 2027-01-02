package it.evadid.vm.conversion

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeAttributeSignature, BeDefineClass, BeFunctionKind, BeFunctionSignature, BeFunctionWithBody, BeFunctionWithoutBody, BeReference}
import it.evadid.vm.code.usage.{BeFunctionCall, BeSuperInstance, BeUseValue}
import it.evadid.vm.conversion.layer.Lineage
import it.evadid.vm.types.{BeDataType, BeUseValueReference}

/** The classes of a program, which `definition` finds by their references, as they inherit from each other. A class names
  * its superclass and holds no copy of it, so what its objects have is found here.
  */
private[conversion] final class ClassHierarchy(definition: BeReference.OfClass => Option[BeDefineClass]) {
  /** `owner` and the classes it inherits from, nearest first. */
  def lineage(owner: BeDefineClass): Vector[BeDefineClass] =
    Lineage.of(owner, _.name.universalInterpretation(), _.superclass.flatMap(definition).toSeq)

  /** The attributes an object of `owner` has in `owner`'s code: its own and the inherited ones ([[Lineage.members]]). */
  def attributes(owner: BeDefineClass): Vector[BeAttributeSignature] =
    Lineage.members(lineage(owner), _.attributes.map(_.signature), _.visibility)

  /** The methods `owner` has, as [[attributes]]: of an overridden one, `owner`'s comes first. */
  def methods(owner: BeDefineClass): Vector[BeFunctionSignature] =
    Lineage.members(lineage(owner), _.methods.map(_.signature), _.visibility)

  /** The methods of `owner`'s objects without code, its own and the inherited ones it does not override; a class with one is
    * abstract, so no object of it can be made. A library's methods have their code in the environment.
    */
  def openMethods(owner: BeDefineClass): Vector[BeFunctionSignature] =
    Lineage.effective(lineage(owner), _.methods, _.signature.visibility, method => methodKey(method.signature)).collect {
      case BeFunctionWithoutBody(signature) if signature.intrinsic.isEmpty => signature
    }

  /** The static attributes `owner` has, as [[attributes]]. */
  def staticAttributes(owner: BeDefineClass): Vector[BeAttributeSignature] =
    Lineage.members(lineage(owner), _.staticAttributes.map(_.signature), _.visibility)

  /** Whether `method` of `owner` overrides one it would inherit. */
  def overrides(owner: BeDefineClass, method: BeFunctionSignature): Boolean = method.kind.isInstanceOf[BeFunctionKind.Method] &&
    Lineage.overridden(lineage(owner), _.methods.map(_.signature), _.visibility, methodKey)(method).nonEmpty

  private def methodKey(method: BeFunctionSignature) = (method.universalName, method.inputs.size)

  /** The class whose methods of `method`'s name those of its class belong to, as they override them: the farthest superclass
    * that hands one on, else its own; none for a function.
    */
  def family(method: BeFunctionSignature): Option[BeReference.OfClass] = method.owner.map(owner => definition(owner).flatMap(defined =>
      Lineage.inherited(lineage(defined), _.methods.map(_.signature), _.visibility).filter(_.universalName == method.universalName).lastOption.flatMap(_.owner))
    .getOrElse(owner))

  /** The constructor that sets up an object of `owner`: its own, else the one its superclass's objects are set up by. */
  def construction(owner: BeDefineClass): BeFunctionSignature =
    lineage(owner).flatMap(_.constructor).headOption.fold(BeFunctionSignature(BeFunctionKind.Constructor(owner.reference), Nil))(_.signature)

  /** `owner`'s constructor; without one, the constructor its objects are set up by ([[construction]]), written out: it
    * passes its parameters on to the superclass's.
    */
  def constructor(owner: BeDefineClass): BeFunctionWithBody = owner.constructor.getOrElse {
    val signature = construction(owner).copy(kind = BeFunctionKind.Constructor(owner.reference))
    val passedOn = owner.superclass.flatMap(definition).map(superclass => BeFunctionCall.on(BeSuperInstance(superclass.reference), construction(superclass),
      signature.inputs.map(input => BeUseValue(BeUseValueReference(input), Some(input)))))
    signature.defined(BeSequence.optionalBody(passedOn.toList))
  }

  /** Whether an object of the class `value` is one of the class `expected`. */
  def isSubclass(value: BeReference.OfClass, expected: BeReference.OfClass): Boolean =
    value == expected || definition(value).exists(lineage(_).exists(_.reference == expected))

  /** The nearest class all of `types` are, if they are classes. */
  def commonClass(types: Seq[BeDataType]): Option[BeDataType] = Lineage.nearestCommon(types.distinct.map {
    case BeDataType.ClassType(name) => definition(BeReference.OfClass(name)).fold(Vector.empty)(lineage(_).map(_.reference))
    case _ => Vector.empty
  }).map(common => BeDataType.ClassType(common.name))

  /** Whether a variable of type `expected` takes a value of type `value`, as far as the types tell: also an object of a
    * subclass.
    */
  def fits(value: BeDataType, expected: BeDataType): Boolean = (value, expected) match {
    case (BeDataType.ClassType(actual), BeDataType.ClassType(wanted)) => isSubclass(BeReference.OfClass(actual), BeReference.OfClass(wanted))
    case _ => expected.canTakeValuesFrom(value).possibleWithoutSyntaxErrors
  }
}

private[conversion] object ClassHierarchy {
  /** The classes `program` defines. */
  def of(program: BeExpression): ClassHierarchy = {
    val classes = program.subtree.collect { case owner: BeDefineClass => owner.reference -> owner }.toMap
    ClassHierarchy(classes.get)
  }
}
