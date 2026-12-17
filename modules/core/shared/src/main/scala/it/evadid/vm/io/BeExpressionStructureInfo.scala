package it.evadid.vm.io

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.types.{BeChildRole, BeScope}

/** Pure IO-facing expression representation. Rendering is intentionally handled by client-side factories. */
trait BeExpressionStructureInfo[T <: BeExpression](expression: T) {

  def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): T

  final def getChildrenAsReference(myScope: BeScope): Seq[BeExpressionReference] =
    getChildrenAndExtension(myScope).collect { case reference: BeExpressionReference => reference }

  def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode]

  final def getChildren(withExtensions: Boolean, myScope: BeScope): Seq[BeExpressionNode] = {
    if (withExtensions) getChildrenAndExtension(myScope)
    else getChildrenAsReference(myScope)
  }

}
