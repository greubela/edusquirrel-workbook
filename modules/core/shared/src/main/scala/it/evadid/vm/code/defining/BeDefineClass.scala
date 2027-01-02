package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/** A class, which inherits the members of its `superclass`, if it has one: instance `attributes` (one per object), its `constructor`, if it declares one (without, its objects are made as
  * its superclass's are, [[it.evadid.vm.conversion.ClassHierarchy.construction]]), `methods` (instance and static methods) and `staticAttributes`, one variable each for the whole class
  * (Java `static int count = 3;`, a Python class attribute that no method assigns through `self`). Code reads and assigns
  * a static attribute through the class, as `BeMemberAccess(BeClassReference(owner), attribute)`, also inside the class. A
  * class is package-visible unless declared otherwise (Java's `public class`).
  */
case class BeDefineClass(
    name: BeEntityName,
    superclass: Option[BeReference.OfClass] = None,
    attributes: List[BeDefineAttribute] = Nil,
    constructor: Option[BeFunctionWithBody] = None,
    methods: List[BeNamedFunction] = Nil,
    staticAttributes: List[BeDefineAttribute] = Nil,
    visibility: BeVisibility = BeVisibility.Package
) extends BeDefineStructure {

  def reference: BeReference.OfClass = BeReference.OfClass(name)

  /** Its constructor and methods. */
  def functions: List[BeNamedFunction] = constructor.toList ++ methods

  /** This class with the constructor and methods `functions`; of several constructors, the last. */
  def withFunctions(functions: Seq[BeNamedFunction]): BeDefineClass = {
    val (others, constructors) = functions.toList.partitionMap {
      case constructor: BeFunctionWithBody if constructor.signature.isConstructor => Right(constructor)
      case method => Left(method)
    }
    copy(constructor = constructors.lastOption, methods = others)
  }

  /** Its attributes, those of its objects and its own. */
  def allAttributes: List[BeDefineAttribute] = attributes ++ staticAttributes

  override def definedClasses: List[BeDefineClass] = List(this)

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def hasSideEffects: Boolean = true

  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeDefineClass](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeDefineClass = {
      def attribute(role: BeChildRole, current: BeDefineAttribute) =
        newChildren.get(role).collect { case replacement: BeDefineAttribute => replacement }.getOrElse(current)

      def method(role: BeChildRole, current: BeNamedFunction) =
        newChildren.get(role).collect { case replacement: BeNamedFunction => replacement }.getOrElse(current)

      copy(
        attributes = attributes.zipWithIndex.map((current, index) => attribute(BeChildRole.AttributeInClass(index), current)),
        constructor = constructor.map(current =>
          newChildren.get(BeChildRole.ConstructorInClass).collect { case replacement: BeFunctionWithBody => replacement }.getOrElse(current)),
        methods = methods.zipWithIndex.map((current, index) => method(BeChildRole.MethodInClass(index), current)),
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
