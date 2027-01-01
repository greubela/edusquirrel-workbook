package it.evadid.vm.code.usage

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.BeChildRole.FunctionParameter
import it.evadid.vm.types.*

/** A call of the function `signature` names ([[BeFunctionSignature.reference]]), a method's on the object `receiver`. A
  * constructor makes an object, or, called on [[BeSuperInstance]], sets up the superclass's part of the current one.
  */
case class BeFunctionCall(signature: BeFunctionSignature, parameterValueMap: Map[BeDefineVariable, BeExpression], receiver: Option[BeExpression] = None)
  extends BeExpression {
  require(receiver.nonEmpty == signature.kind.isInstanceOf[BeFunctionKind.Method] || callsSuperConstructor,
    "An instance method, and nothing but the superclass's constructor beside it, is called on an object.")

  /** Whether this is the superclass's constructor, called on the current object. */
  def callsSuperConstructor: Boolean = signature.isConstructor && receiver.exists(_.isInstanceOf[BeSuperInstance])

  /** Argument values in parameter order. */
  def arguments: List[BeExpression] = signature.inputs.flatMap(parameterValueMap.get)

  def isOperator: Boolean = signature.kind.isInstanceOf[BeFunctionKind.Operator]

  /** The operator this call applies (`+`, `and`), if it is an operator call. */
  def operatorSymbol: Option[String] = Option.when(isOperator)(signature.universalName)

  /** Whether this call takes a position in a list or text that is written as a negative number
    * ([[BeUseValue.startsNegative]]), which counts from the end.
    */
  def positionFromEnd: Boolean = signature.intrinsic.flatMap {
    case BeIntrinsic.ListGet | BeIntrinsic.ListSet | BeIntrinsic.ListRemoveAt | BeIntrinsic.ListInsert => arguments.headOption
    case BeIntrinsic.TextLetter => arguments.lift(1)
    case _ => None
  }.exists(BeUseValue.startsNegative)

  private lazy val parameterWithValues: List[(BeDefineVariable, Option[BeExpression])] = signature.inputs.map(curInput => (curInput, parameterValueMap.get(curInput)))

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = if callsSuperConstructor then BeDataType.Unit else signature.resultType

    override def staticValue: Option[BeDataValue] = None

    override def hasSideEffects: Boolean = true
  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeFunctionCall](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeFunctionCall = {
      val replacements = newChildren.collect { case (FunctionParameter(nr), expr) => nr -> expr }
      val updatedMap = replacements.foldLeft(parameterValueMap) { case (acc, (nr, expr)) =>
        signature.inputs.lift(nr).map(parameter => acc.updated(parameter, expr)).getOrElse(acc)
      }
      copy(parameterValueMap = updatedMap, receiver = receiver.map(newChildren.getOrElse(BeChildRole.Receiver, _)))
    }

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = receiver.toSeq.map(receiver => BeExpressionReference(BeChildInfo(BeChildRole.Receiver, myScope), receiver)) ++ parameterWithValues.zipWithIndex.collect {
      case ((_, Some(value)), index) => BeExpressionReference(BeChildInfo(FunctionParameter(index), myScope), value)
    }
  }

}

object BeFunctionCall {
  /** `signature` called with `arguments`, in parameter order. */
  def apply(signature: BeFunctionSignature, arguments: Seq[BeExpression]): BeFunctionCall =
    BeFunctionCall(signature, signature.inputs.zip(arguments).toMap)

  /** The method `signature` called on `receiver` with `arguments`, in parameter order. */
  def on(receiver: BeExpression, signature: BeFunctionSignature, arguments: Seq[BeExpression]): BeFunctionCall =
    BeFunctionCall(signature, signature.inputs.zip(arguments).toMap, Some(receiver))
}
