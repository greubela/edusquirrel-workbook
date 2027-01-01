package it.evadid.vm.code.errors

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.tree.BeExpressionNode
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/** Recognised source without a shared form, for `reason`. */
case class BeExpressionUnsupported(originalSource: String, parsedFromLanguage: Option[ProgrammingLanguage] = None,
    reason: UnsupportedReason = UnsupportedReason.NoSharedExpression,
    definition: Option[BeSourceDefinition] = None) extends BeSourcePlaceholder {

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def staticType: BeDataType = BeDataType.Error

  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeExpressionUnsupported](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeExpressionUnsupported = BeExpressionUnsupported.this

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = Seq.empty
  }


}

object BeExpressionUnsupported {
  /** The source of a class without a shared form, by the class's name. */
  object OfClass {
    def unapply(source: BeExpressionUnsupported): Option[BeEntityName] =
      source.definition.filter(_.kind == BeSourceDefinitionKind.Class).map(_.name)
  }

  /** The source of a function without a shared form, by the function's name. */
  object OfFunction {
    def unapply(source: BeExpressionUnsupported): Option[BeEntityName] =
      source.definition.filter(_.kind == BeSourceDefinitionKind.Function).map(_.name)
  }
}
