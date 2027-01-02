package it.evadid.vm.code.usage

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeAttributeSignature, BeFunctionSignature, BeReference}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/** Object expressions have no language-specific receiver spelling or source payload. */
trait BeObjectExpression extends BeExpression {
  protected def roleChildren: Seq[(BeChildRole, BeExpression)]

  protected def replace(children: Map[BeChildRole, BeExpression]): BeObjectExpression

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeObjectExpression](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeObjectExpression = replace(newChildren)

    override def getChildrenAndExtension(scope: BeScope): Seq[BeExpressionNode] = roleChildren.map { (role, expression) =>
      BeExpressionReference(BeChildInfo(role, scope), expression)
    }
  }
}

/** The object whose method or constructor runs (`this`, `self`), of the class `owner`. */
case class BeCurrentInstance(owner: BeReference.OfClass) extends BeObjectExpression {
  protected def roleChildren = Seq.empty

  protected def replace(children: Map[BeChildRole, BeExpression]) = this

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = BeDataType.ClassType(owner.name)

    override def hasSideEffects: Boolean = false
  }
}

/** The object whose method or constructor runs, seen as an object of its class's `superclass`: the receiver of a method or
  * constructor of the superclass, which runs also where the object's own class defines another (`super`).
  */
case class BeSuperInstance(superclass: BeReference.OfClass) extends BeObjectExpression {
  protected def roleChildren = Seq.empty

  protected def replace(children: Map[BeChildRole, BeExpression]) = this

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = BeDataType.ClassType(superclass.name)

    override def hasSideEffects: Boolean = false
  }
}

/** The object of the class `owner` that the [[BeObjectCreation]] around it has just made: the receiver of the constructor's
  * call in it, and of nothing else.
  */
case class BeNewInstance(owner: BeReference.OfClass) extends BeObjectExpression {
  protected def roleChildren = Seq.empty

  protected def replace(children: Map[BeChildRole, BeExpression]) = this

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = BeDataType.ClassType(owner.name)

    override def hasSideEffects: Boolean = false
  }
}

/** Makes an object, sets it up by `constructorCall`, which runs on it ([[BeNewInstance]]), and gives it. Its class is the
  * new instance's; the constructor may be an inherited one.
  */
case class BeObjectCreation(constructorCall: BeFunctionCall) extends BeObjectExpression {
  /** The class of the object made. */
  val owner: BeReference.OfClass = constructorCall.receiver match {
    case Some(BeNewInstance(owner)) => owner
    case _ => throw IllegalArgumentException("An object is set up by a constructor called on the new instance.")
  }

  protected def roleChildren = Seq(BeChildRole.ConstructorCall -> constructorCall)

  protected def replace(children: Map[BeChildRole, BeExpression]) =
    BeObjectCreation(children.get(BeChildRole.ConstructorCall).collect { case call: BeFunctionCall => call }.getOrElse(constructorCall))

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = BeDataType.ClassType(owner.name)

    override def hasSideEffects: Boolean = true
  }
}

object BeObjectCreation {
  /** A new object of `owner`, set up by `constructor` called with `arguments`, in parameter order. */
  def of(owner: BeReference.OfClass, constructor: BeFunctionSignature, arguments: Seq[BeExpression]): BeObjectCreation =
    BeObjectCreation(BeFunctionCall.on(BeNewInstance(owner), constructor, arguments))
}

/** The class `owner` itself, as the receiver of its static attributes (`Main.count`). */
case class BeClassReference(owner: BeReference.OfClass) extends BeObjectExpression {
  protected def roleChildren = Seq.empty

  protected def replace(children: Map[BeChildRole, BeExpression]) = this

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = BeDataType.ClassType(owner.name)

    override def hasSideEffects: Boolean = false
  }
}

case class BeMemberAccess(receiver: BeExpression, attribute: BeAttributeSignature) extends BeObjectExpression {
  protected def roleChildren = Seq(BeChildRole.Receiver -> receiver)

  protected def replace(children: Map[BeChildRole, BeExpression]) = copy(receiver = children.getOrElse(BeChildRole.Receiver, receiver))

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = attribute.attributeType

    override def hasSideEffects: Boolean = receiver.staticInformationSubtree.hasSideEffects
  }
}

case class BeAssignMember(receiver: BeExpression, attribute: BeAttributeSignature, value: BeExpression) extends BeObjectExpression {
  protected def roleChildren = Seq(BeChildRole.Receiver -> receiver, BeChildRole.ValueInAssignment -> value)

  protected def replace(children: Map[BeChildRole, BeExpression]) = copy(
    receiver = children.getOrElse(BeChildRole.Receiver, receiver), value = children.getOrElse(BeChildRole.ValueInAssignment, value))

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def hasSideEffects: Boolean = true
  }
}
