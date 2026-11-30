package it.evadid.vm.code.controlStructures

import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.controlflow.ControlFlowType.{ControlFlowUp, RepeatBranch, RepeatUnion}
import it.evadid.vm.io.BeSegmentedCodeElement.BeControlFlowLine
import it.evadid.vm.io.{BeExpressionStructureInfo, BeSegmentedCodeElement}
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import it.evadid.vm.types.BeScope.InSequenceScope
import upickle.ReadWriter

import upickle.default.*

/** A loop over the items of a list, in order: `variable` holds each item for one pass of `body` (Java's
  * `for (T item : list)`, Python's `for item in list`, Snap's `for each item in list`). The list is read once,
  * before the first pass.
  */
case class BeForEach(variable: BeDefineVariable, list: BeExpression, body: BeSequence) extends BeControlStructure derives ReadWriter {

  override def allPossibleBodies: Seq[BeExpression] = List(body)

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {}

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo(this) {

    override def getChildrenAndExtension(myScope: BeScope): List[BeExpressionNode] =
      List(
        BeExpressionReference(BeChildInfo(BeChildRole.ExpressionInSequence(0), myScope), list),
        BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(0), InSequenceScope(body, myScope)), body)
      )

    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeForEach =
      copy(list = newChildren.getOrElse(BeChildRole.ExpressionInSequence(0), list),
        body = newChildren.collectFirst { case (BeChildRole.BodySequence(0), seq: BeSequence) => seq }.getOrElse(body))

    override def toJavaStyleLines(myInfo: BeChildInfo): Seq[BeSegmentedCodeElement] =
      List(
        BeControlFlowLine(RepeatBranch),
        getChildrenAsReference(myInfo.myScope).last.toSegment(Some(ControlFlowUp)),
        BeControlFlowLine(RepeatUnion)
      )
  }
}
