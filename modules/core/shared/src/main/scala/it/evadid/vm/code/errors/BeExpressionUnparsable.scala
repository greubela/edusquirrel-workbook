package it.evadid.vm.code.errors

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.tree.BeExpressionNode
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/** Source the grammar cannot read, for `reason`. */
case class BeExpressionUnparsable(originalSource: String, reason: UnsupportedReason, parsedFromLanguage: Option[ProgrammingLanguage] = None) extends BeSourcePlaceholder {

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def staticType: BeDataType = BeDataType.Error
  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeExpressionUnparsable](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeExpressionUnparsable = BeExpressionUnparsable.this

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = Seq.empty
  }


}
