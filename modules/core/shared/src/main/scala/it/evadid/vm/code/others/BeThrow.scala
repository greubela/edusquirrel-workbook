package it.evadid.vm.code.others

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeScope}

/** Throws `error`, a value of one of the [[it.evadid.vm.naming.ErrorKind]]s: what runs ends there, up to the
  * [[it.evadid.vm.code.controlStructures.BeTry]] around it that catches it, else the whole run.
  */
case class BeThrow(error: BeExpression) extends BeExpression {

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeThrow](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeThrow =
      copy(error = newChildren.getOrElse(BeChildRole.ReturnValue(0), error))

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] =
      List(BeExpressionReference(BeChildInfo(BeChildRole.ReturnValue(0), myScope), error))
  }
}
