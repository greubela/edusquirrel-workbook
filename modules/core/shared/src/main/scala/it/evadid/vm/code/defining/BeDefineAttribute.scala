package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
import upickle.default.ReadWriter

/** What reading or assigning an attribute sees of it; its [[BeDefineAttribute]] adds the initial value. */
final case class BeAttributeSignature(
    owner: BeReference.OfClass,
    name: BeEntityName,
    attributeType: BeDataType,
    visibility: BeVisibility = BeVisibility.Public
) derives ReadWriter {
  def reference: BeReference.OfAttribute = BeReference.OfAttribute(owner, name)
}

/** An attribute of a class: one variable per object, or one for the class ([[BeDefineClass.staticAttributes]]). */
case class BeDefineAttribute(signature: BeAttributeSignature, initValue: Option[BeExpression] = None) extends BeDefineStructure {

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {
    override def hasSideEffects: Boolean = true
  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeDefineAttribute](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeDefineAttribute =
      copy(initValue = newChildren.get(BeChildRole.ValueInAssignment).orElse(initValue))

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] =
      initValue.map(value => BeExpressionReference(BeChildInfo(BeChildRole.ValueInAssignment, myScope), value)).toSeq
  }
}
