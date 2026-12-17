package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineFunction.*
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import it.evadid.vm.types.BeChildRole.BodySequence
import it.evadid.vm.types.BeScope.InSequenceScope
import upickle.default.*
import upickle.implicits.key


case class BeDefineFunction(
    inputs: List[BeDefineVariable],
    outputs: Option[BeDefineVariable],
    body: BeSequence,
    functionTypeInfo: BeFunctionTypeInfo,
    intrinsic: Option[BeIntrinsic] = None,

    /** Meaningful for methods and constructors; other functions are public. */
    visibility: BeVisibility = BeVisibility.Public
) extends BeDefineStructure derives upickle.default.ReadWriter {


  /** The function's name as the shared tree spells it, an operator's symbol (`+`, `and`). */
  def universalName: String = functionTypeInfo.displayName.universalInterpretation()

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def hasSideEffects: Boolean = true
  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeDefineFunction](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeDefineFunction = {
      val newBody = newChildren.collectFirst {
        case (BeChildRole.BodySequence(0), seq: BeSequence) => seq
      }.getOrElse(body)
      copy(body = newBody)
    }

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] =
      List(BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(0), InSequenceScope(body, myScope)), body))
  }




}

object BeDefineFunction {

  import BeExpression.given

  case class BeFunctionTypeInfo(isMethodInClass: Option[BeDefineClass], isNamed: Option[BeEntityName], funcType: BeFunctionType) derives ReadWriter {

    def displayName: BeEntityName = isNamed.getOrElse(BeEntityName.fromUniversalNameInParts("λ"))

    def displayNamePosition: Int = funcType match {
      case Operator(pos) => pos
      case _ => 0
    }

  }

  sealed trait BeFunctionType derives ReadWriter

  @key("Lambda")
  case object Lambda extends BeFunctionType

  @key("Method")
  case object Method extends BeFunctionType

  @key("StaticMethod")
  case object StaticMethod extends BeFunctionType

  @key("Constructor")
  case object Constructor extends BeFunctionType

  @key("Function")
  case object Function extends BeFunctionType

  @key("Operator")
  case class Operator(nameBeforeChildNr: Int) extends BeFunctionType derives upickle.default.ReadWriter

  def methodFunctionInfo(methodInClass: BeDefineClass, name: BeEntityName): BeFunctionTypeInfo = {
    BeFunctionTypeInfo(Some(methodInClass), Some(name), Method)
  }

  def lambdaFunctionInfo(): BeFunctionTypeInfo = {
    BeFunctionTypeInfo(None, None, Lambda)
  }

  def functionInfo(name: BeEntityName): BeFunctionTypeInfo = {
    BeFunctionTypeInfo(None, Some(name), Function)
  }

  def operatorInfo(symbol: String, position: Int): BeFunctionTypeInfo = {
    BeFunctionTypeInfo(None, Some(BeEntityName.fromLiteral(symbol)), Operator(position))
  }

}
