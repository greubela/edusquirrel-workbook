package it.evadid.vm.code.errors

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.tree.BeExpressionNode
import it.evadid.vm.controlflow.ControlFlowType.ControlFlowDown
import it.evadid.vm.io.{BeExpressionStructureInfo, BeSegmentedCodeElement}
import it.evadid.vm.naming.{BeEntityName, CodeRepresentationConfig}
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*
/** Recognised source without a shared form; `reason` says why, when the front end knows. */
case class BeExpressionUnsupported(originalSource: String, parsedFromLanguage: Option[ProgrammingLanguage] = None, reason: String = "",
    definition: Option[BeSourceDefinition] = None) extends BeSourcePlaceholder{

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation() {

    override def staticType: BeDataType = BeDataType.Error

    override def syntaxErrors: Seq[BeInfo] =
      List(BeInfo(LanguageMap.universalMap(s"Unsupported structure: $originalSource"), BeInfo.SyntaxError.UnsupportedBlock))

  }

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeExpressionUnsupported](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeExpressionUnsupported = BeExpressionUnsupported.this
    override def toJavaStyleLines(myInfo: BeChildInfo): Seq[BeSegmentedCodeElement] = asExpressionLine(ControlFlowDown, myInfo)
    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = Seq.empty
  }


}

object BeExpressionUnsupported {
  /** The source of a class without a shared form, by the class's name. */
  object OfClass {
    def unapply(source: BeExpressionUnsupported): Option[BeEntityName] =
      source.definition.filter(_.kind == BeSourceDefinitionKind.Class).map(_.name)
  }
}
