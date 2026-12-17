package it.evadid.vm.code.controlStructures

import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import it.evadid.vm.types.BeChildRole.ConditionInControlStructure
import it.evadid.vm.types.BeScope.InSequenceScope

case class BeIfElse(
    condition: BeSequence,
    thenBody: BeSequence,
    elseBody: BeSequence
) extends BeControlStructure {

  def allPossibleBodies: Seq[BeExpression] = List(thenBody, elseBody)

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {

    override def syntaxErrors: Seq[BeInfo] = BeInfo.typeMismatchInfo("if/else condition", BeDataType.Boolean, condition.staticInformationExpression.staticType).toList

  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeIfElse](this) {

    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeIfElse = {
      val newCondition = newChildren.collectFirst {
        case (ConditionInControlStructure, seq: BeSequence) => seq
      }.getOrElse(condition)
      val newThenBody = newChildren.collectFirst {
        case (BeChildRole.BodySequence(0), seq: BeSequence) => seq
      }.getOrElse(thenBody)
      val newElseBody = newChildren.collectFirst {
        case (BeChildRole.BodySequence(1), seq: BeSequence) => seq
      }.getOrElse(elseBody)
      copy(condition = newCondition, thenBody = newThenBody, elseBody = newElseBody)
    }


    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = List(
      BeExpressionReference(BeChildInfo(ConditionInControlStructure, InSequenceScope(condition, myScope)), condition),
      BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(0), InSequenceScope(thenBody, myScope)), thenBody),
      BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(1), InSequenceScope(elseBody, myScope)), elseBody),
    )

  }
}
