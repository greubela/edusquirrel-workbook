package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import it.evadid.vm.types.BeScope.InSequenceScope
import upickle.implicits.key

/** The definition of something that can be called. */
sealed trait BeDefineFunction extends BeDefineStructure {
  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def hasSideEffects: Boolean = true
  }
}

/** A function, method or constructor, which calls find by its name: its `signature` is what they see of it. */
sealed trait BeNamedFunction extends BeDefineFunction {
  def signature: BeFunctionSignature

  /** This function with `signature` instead of its own. */
  def withSignature(signature: BeFunctionSignature): BeNamedFunction
}

/** A function with the code it runs. */
@key("BeDefineFunction")
final case class BeFunctionWithBody(signature: BeFunctionSignature, body: BeSequence) extends BeNamedFunction {
  override def withSignature(signature: BeFunctionSignature): BeFunctionWithBody = copy(signature = signature)

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeFunctionWithBody](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeFunctionWithBody =
      copy(body = newChildren.get(BeChildRole.BodySequence(0)).collect { case sequence: BeSequence => sequence }.getOrElse(body))

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] =
      List(BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(0), InSequenceScope(body, myScope)), body))
  }
}

/** A function without code of its own: an abstract method, whose code the subclasses give, or a function of a library,
  * whose code the environment provides.
  */
@key("BeFunctionWithoutBody")
final case class BeFunctionWithoutBody(signature: BeFunctionSignature) extends BeNamedFunction {
  override def withSignature(signature: BeFunctionSignature): BeFunctionWithoutBody = copy(signature = signature)

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeFunctionWithoutBody](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeFunctionWithoutBody = BeFunctionWithoutBody.this

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = Nil
  }
}
