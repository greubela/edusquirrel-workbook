package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/** A class: instance `attributes` (one per object), its `constructor`, if it declares one (without, its objects are made
  * without values), `methods` (instance and static methods) and `staticAttributes`, one variable each for the whole class
  * (Java `static int count = 3;`, a Python class attribute that no method assigns through `self`). Code reads and assigns
  * a static attribute through the class, as `BeMemberAccess(BeClassReference(owner), attribute)`, also inside the class. A
  * class is package-visible unless declared otherwise (Java's `public class`).
  */
case class BeDefineClass(
    name: BeEntityName,
    attributes: List[BeDefineAttribute] = Nil,
    constructor: Option[BeDefineFunction] = None,
    methods: List[BeDefineFunction] = Nil,
    staticAttributes: List[BeDefineAttribute] = Nil,
    visibility: BeVisibility = BeVisibility.Package
) extends BeDefineStructure {

  def reference: BeReference.OfClass = BeReference.OfClass(name)

  /** Its constructor and methods. */
  def functions: List[BeDefineFunction] = constructor.toList ++ methods

  /** This class with the constructor and methods `functions`; of several constructors, the last. */
  def withFunctions(functions: Seq[BeDefineFunction]): BeDefineClass = {
    val (constructors, others) = functions.toList.partition(_.signature.isConstructor)
    copy(constructor = constructors.lastOption, methods = others)
  }

  /** Its attributes, those of its objects and its own. */
  def allAttributes: List[BeDefineAttribute] = attributes ++ staticAttributes

  /** How an object of this class is made. */
  def construction: BeFunctionSignature =
    constructor.map(_.signature).getOrElse(BeFunctionSignature(BeFunctionKind.Constructor(reference), Nil, None))

  override def definedClasses: List[BeDefineClass] = List(this)

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def hasSideEffects: Boolean = true

  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeDefineClass](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeDefineClass = {
      def attribute(role: BeChildRole, current: BeDefineAttribute) =
        newChildren.get(role).collect { case replacement: BeDefineAttribute => replacement }.getOrElse(current)

      def function(role: BeChildRole, current: BeDefineFunction) =
        newChildren.get(role).collect { case replacement: BeDefineFunction => replacement }.getOrElse(current)

      copy(
        attributes = attributes.zipWithIndex.map((current, index) => attribute(BeChildRole.AttributeInClass(index), current)),
        constructor = constructor.map(function(BeChildRole.ConstructorInClass, _)),
        methods = methods.zipWithIndex.map((current, index) => function(BeChildRole.MethodInClass(index), current)),
        staticAttributes = staticAttributes.zipWithIndex.map((current, index) => attribute(BeChildRole.StaticAttributeInClass(index), current)))
    }

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] =
      (attributes.zipWithIndex.map((attribute, index) => BeChildRole.AttributeInClass(index) -> attribute) ++
        staticAttributes.zipWithIndex.map((attribute, index) => BeChildRole.StaticAttributeInClass(index) -> attribute) ++
        constructor.map(BeChildRole.ConstructorInClass -> _) ++
        methods.zipWithIndex.map((method, index) => BeChildRole.MethodInClass(index) -> method))
        .map((role, child) => BeExpressionReference(BeChildInfo(role, myScope), child))
  }

}
